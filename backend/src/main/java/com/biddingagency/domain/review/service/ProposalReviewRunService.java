package com.biddingagency.domain.review.service;

import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import com.biddingagency.domain.review.entity.ProposalReviewRun;
import com.biddingagency.domain.review.entity.ReviewIssueKind;
import com.biddingagency.domain.review.entity.ReviewPhase;
import com.biddingagency.domain.review.entity.ReviewRunFailure;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewRunStatus;
import com.biddingagency.domain.review.entity.ReviewStatus;
import com.biddingagency.domain.review.entity.ReviewVerdict;
import com.biddingagency.domain.review.entity.ReviewVerdictSource;
import com.biddingagency.domain.review.entity.ReviewerSide;
import com.biddingagency.domain.review.repository.ProposalReviewFindingRepository;
import com.biddingagency.domain.review.repository.ProposalReviewIssueRepository;
import com.biddingagency.domain.review.repository.ProposalReviewJudgmentRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRepository;
import com.biddingagency.domain.review.repository.ProposalReviewRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 리뷰 회차의 실행 줄과 단계, 서버 대조 (CR-212, BIZ-147, BIZ-165).
 * 실행을 부르고 기다리는 것은 {@link ProposalReviewRunner} 가 맡고, 여기는 한 걸음마다 하나의 트랜잭션으로 상태만 바꾼다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProposalReviewRunService {

    public static final String RESTART_REASON = "서버가 다시 시작되어 리뷰가 멈췄습니다";
    public static final String NOT_SAVED_REASON = "결과를 저장하지 않았습니다";

    private final ProposalReviewRepository reviewRepository;
    private final ProposalReviewRunRepository runRepository;
    private final ProposalReviewIssueRepository issueRepository;
    private final ProposalReviewFindingRepository findingRepository;
    private final ProposalReviewJudgmentRepository judgmentRepository;
    private final Clock clock;

    /**
     * 실행 줄을 만들고 회차 단계를 그 실행의 단계로 둔다. 시작 때 만든 첫 실행 줄과 이어 하기가 되돌린 줄은 그대로 돌려준다.
     * 이어 한 회차에서 완료된 실행은 완료된 줄을 돌려주고 실행 순서가 건너뛴다(CR-220).
     * 회차가 리뷰 중이 아니면 이어 부를 실행이 없다.
     */
    @Transactional
    public ProposalReviewRun openRun(UUID reviewId, ReviewRunRole role, int roundNo) {
        ProposalReview review = review(reviewId);
        if (!review.isRunning()) {
            throw new IllegalStateException("리뷰 회차가 리뷰 중이 아닙니다: " + reviewId);
        }
        ProposalReviewRun existing = runRepository.findByReviewIdAndRoleAndRoundNo(reviewId, role, roundNo).orElse(null);
        if (existing != null) {
            if (existing.isFailed()) {
                throw new IllegalStateException("실패한 실행입니다: " + role + " " + roundNo);
            }
            return existing;
        }
        review.enter(ReviewPhase.of(role, roundNo));
        ProposalReviewRun run = runRepository.save(ProposalReviewRun.builder()
                .reviewId(reviewId)
                .role(role)
                .roundNo(roundNo)
                .seqNo(runRepository.countByReviewId(reviewId) + 1)
                .status(ReviewRunStatus.RUNNING)
                .startedAt(now())
                .build());
        log.info("[CR-212] 리뷰 실행 시작: review={}, run={}, {} {}차, 순서={}", reviewId, run.getId(), role, roundNo, run.getSeqNo());
        return run;
    }

    @Transactional
    public void recordWorkflowRun(UUID runId, String workflowRunId) {
        runRepository.findById(runId).ifPresent(run -> run.recordWorkflowRun(workflowRunId));
    }

    /** BIZ-147: 워크플로우가 완료됐는데 저장을 한 번도 하지 않았으면 실패다. 실행이 완료면 true */
    @Transactional
    public boolean finishRun(UUID runId) {
        ProposalReviewRun run = runRepository.findById(runId)
                .orElseThrow(() -> new IllegalStateException("리뷰 실행이 없습니다: " + runId));
        if (!run.isRunning()) {
            return false;
        }
        if (run.getSavedAt() == null) {
            fail(run, ReviewRunFailure.NOT_SAVED, null, NOT_SAVED_REASON);
            return false;
        }
        run.markDone(now());
        log.info("[CR-212] 리뷰 실행 완료: review={}, run={}, {}", run.getReviewId(), runId, run.label());
        return true;
    }

    /** BIZ-147: 실행 하나가 실패하면 회차가 실패하고 사유에 그 역할이 남는다 */
    @Transactional
    public void failRun(UUID runId, ReviewRunFailure code, String reason) {
        failRun(runId, code, reason, null);
    }

    /** CR-220: 구독 한도 실패면 Aimbase 가 준 풀리는 시각을 서버 시간대로 남긴다 */
    @Transactional
    public void failRun(UUID runId, ReviewRunFailure code, String reason, Instant resetsAt) {
        LocalDateTime resets = code == ReviewRunFailure.USAGE_LIMIT && resetsAt != null
                ? LocalDateTime.ofInstant(resetsAt, clock.getZone()) : null;
        runRepository.findById(runId).filter(ProposalReviewRun::isRunning)
                .ifPresent(run -> fail(run, code, reason, resets, reason));
    }

    /**
     * BIZ-165: 두 검토관의 리뷰 지적을 판정할 지적으로 묶는다. 두 검토관 일치는 심사 없이 문제 맞음이다.
     *
     * @return 심사할 판정할 지적 수
     */
    @Transactional
    public int match(UUID reviewId) {
        ProposalReview review = review(reviewId);
        List<ProposalReviewIssue> matched = issueRepository.findByReviewIdOrderByOrderNoAsc(reviewId);
        if (!matched.isEmpty()) {
            // CR-220: 대조 뒤에 실패한 회차를 이어 하면 있는 판정할 지적으로 심사를 잇는다
            return (int) matched.stream().filter(i -> i.getKind() != ReviewIssueKind.AGREED).count();
        }
        review.enter(ReviewPhase.MATCHING);
        List<ProposalReviewFinding> findings = findingRepository.findByReviewIdOrderByOrderNoAsc(reviewId);
        int orderNo = 0;
        int judged = 0;
        for (ReviewMatcher.Group group : ReviewMatcher.match(findings)) {
            ProposalReviewIssue.ProposalReviewIssueBuilder issue = ProposalReviewIssue.builder()
                    .reviewId(reviewId)
                    .orderNo(++orderNo)
                    .kind(group.kind());
            if (group.kind() == ReviewIssueKind.AGREED) {
                issue.verdict(ReviewVerdict.VALID)
                        .verdictSource(ReviewVerdictSource.MATCH)
                        .findingType(group.first().getFindingType())
                        .critical(group.first().isCritical());
            } else {
                judged++;
            }
            UUID issueId = issueRepository.save(issue.build()).getId();
            group.findings().forEach(f -> f.assignTo(issueId));
        }
        log.info("[CR-212] 리뷰 대조: review={}, findings={}, issues={}, judged={}", reviewId, findings.size(), orderNo, judged);
        return judged;
    }

    @Transactional
    public void finishReview(UUID reviewId) {
        reviewRepository.findById(reviewId).filter(ProposalReview::isRunning).ifPresent(review -> {
            review.markDone(now());
            log.info("[CR-212] 전체 리뷰 완료: review={}, phase={}, findings={}", reviewId, review.getPhase(), review.getFindingCount());
        });
    }

    /** 실행 밖(대조, 판정 정리)에서 난 오류. 실행 중인 줄이 있으면 같이 실패로 둔다 */
    @Transactional
    public void failReview(UUID reviewId, String reason) {
        reviewRepository.findById(reviewId).filter(ProposalReview::isRunning).ifPresent(review -> {
            runRepository.findByReviewIdOrderBySeqNoAsc(reviewId).stream().filter(ProposalReviewRun::isRunning)
                    .forEach(run -> run.markFailed(ReviewRunFailure.WORKFLOW_ERROR, reason, now()));
            review.markFailed(reason, now());
            log.warn("[CR-212] 전체 리뷰 실패: review={}, reason={}", reviewId, reason);
        });
    }

    /** BIZ-147: 서버가 뜰 때 리뷰 중인 회차와 실행 줄은 이어 갈 작업이 없으므로 실패로 둔다 */
    @Transactional
    public int failInterrupted() {
        LocalDateTime now = now();
        runRepository.findByStatus(ReviewRunStatus.RUNNING).forEach(run -> run.markFailed(null, RESTART_REASON, now));
        List<ProposalReview> running = reviewRepository.findByStatus(ReviewStatus.RUNNING);
        running.forEach(r -> r.markFailed(RESTART_REASON, now));
        return running.size();
    }

    /**
     * BIZ-147 CR-220: 실패한 회차를 같은 회차로 되돌린다. 실패한 실행은 그 실행이 저장한 것을 지우고 같은 줄을 실행 중으로 되돌린다.
     * 완료된 실행은 건드리지 않는다. 조건은 부르는 쪽이 본다.
     *
     * @return 되돌린 실행이 쓰던 Aimbase 실행 ID. 실행 순서가 다시 부르기 전에 중지를 요청한다
     */
    @Transactional
    public List<String> reopen(UUID reviewId, UUID adminId) {
        ProposalReview review = review(reviewId);
        if (!review.isFailed()) {
            throw new IllegalStateException("리뷰 회차가 실패가 아닙니다: " + reviewId);
        }
        LocalDateTime now = now();
        List<ProposalReviewRun> failed = runRepository.findByReviewIdOrderBySeqNoAsc(reviewId).stream()
                .filter(ProposalReviewRun::isFailed)
                .sorted(Comparator.comparingInt(ProposalReviewRun::getSeqNo))
                .toList();
        List<String> stale = new ArrayList<>();
        for (ProposalReviewRun run : failed) {
            forget(review, run);
            if (run.getWorkflowRunId() != null) {
                stale.add(run.getWorkflowRunId());
            }
            run.reopen(now);
        }
        ReviewPhase phase = failed.isEmpty() ? null : ReviewPhase.of(failed.get(0).getRole(), failed.get(0).getRoundNo());
        review.resume(adminId, phase, now);
        log.info("[CR-220] 리뷰 이어 하기: review={}, reopened={}, phase={}", reviewId,
                failed.stream().map(ProposalReviewRun::label).toList(), review.getPhase());
        return stale;
    }

    /** 다시 부를 실행이 저장했던 것을 지운다. 검토관은 그 검토관 지적, 심사위원은 그 실행의 판정, 판정관은 판정관 판정과 선택 */
    private void forget(ProposalReview review, ProposalReviewRun run) {
        UUID reviewId = review.getId();
        if (run.getRole().isReviewer()) {
            ReviewerSide side = run.getRole().reviewer();
            List<ProposalReviewFinding> mine = findingRepository.findByReviewIdOrderByOrderNoAsc(reviewId).stream()
                    .filter(f -> f.getReviewer() == side).toList();
            findingRepository.deleteAll(mine);
            review.forgetFindings(mine.size(), side == ReviewerSide.CLAUDE);
            return;
        }
        List<ProposalReviewIssue> issues = issueRepository.findByReviewIdOrderByOrderNoAsc(reviewId);
        if (issues.isEmpty()) {
            return;
        }
        if (run.getRole() == ReviewRunRole.ARBITER) {
            List<ProposalReviewIssue> arbitrated = issues.stream()
                    .filter(i -> i.getVerdictSource() == ReviewVerdictSource.ARBITER).toList();
            Set<UUID> ids = arbitrated.stream().map(ProposalReviewIssue::getId).collect(Collectors.toSet());
            arbitrated.forEach(ProposalReviewIssue::clearArbitration);
            findingRepository.findByReviewIdOrderByOrderNoAsc(reviewId).stream()
                    .filter(f -> f.getIssueId() != null && ids.contains(f.getIssueId()))
                    .forEach(f -> f.select(false));
            return;
        }
        judgmentRepository.deleteAll(judgmentRepository.findByIssueIdIn(issues.stream().map(ProposalReviewIssue::getId).toList())
                .stream().filter(j -> run.getId().equals(j.getRunId())).toList());
    }

    private void fail(ProposalReviewRun run, ReviewRunFailure code, String runReason, String reviewReason) {
        fail(run, code, runReason, null, reviewReason);
    }

    private void fail(ProposalReviewRun run, ReviewRunFailure code, String runReason, LocalDateTime resetsAt,
                      String reviewReason) {
        LocalDateTime now = now();
        run.markFailed(code, runReason, resetsAt, now);
        reviewRepository.findById(run.getReviewId()).filter(ProposalReview::isRunning)
                .ifPresent(review -> review.markFailed(run.label() + ": " + reviewReason, now));
        log.warn("[CR-212] 리뷰 실행 실패: review={}, run={}, {}, code={}, reason={}",
                run.getReviewId(), run.getId(), run.label(), code, runReason);
    }

    private ProposalReview review(UUID reviewId) {
        return reviewRepository.findById(reviewId)
                .orElseThrow(() -> new IllegalArgumentException("리뷰 회차가 없습니다: " + reviewId));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
