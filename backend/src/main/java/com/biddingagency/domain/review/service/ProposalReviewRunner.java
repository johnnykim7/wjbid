package com.biddingagency.domain.review.service;

import com.biddingagency.domain.review.entity.ProposalReviewRun;
import com.biddingagency.domain.review.entity.ReviewRunFailure;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewerSide;
import com.biddingagency.integration.llmplatform.LLMPlatformClient;
import com.biddingagency.integration.llmplatform.LLMPlatformException;
import com.biddingagency.integration.llmplatform.WorkflowErrorKind;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 전체 리뷰 회차 실행 순서 (CR-212, BIZ-147, BIZ-165).
 * 실행은 하나씩 순서대로 부르고 앞 실행이 완료된 뒤에 다음을 부른다. 하나라도 실패하면 회차가 실패하고 뒤 실행은 부르지 않는다.
 * 맡을 판정할 지적이 없는 차수는 부르지 않으므로 실행 줄도 없다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProposalReviewRunner {

    private final ProposalReviewRunService runService;
    private final ProposalReviewJudgeService judgeService;
    private final LLMPlatformClient llmPlatformClient;

    /** 회차와 첫 실행 줄은 요청 트랜잭션이 저장한 뒤에 불린다 */
    @Async("llmTaskExecutor")
    public void runAsync(UUID bidRequestId, UUID reviewId) {
        run(bidRequestId, reviewId);
    }

    /** BIZ-147 CR-220: 이어 한 회차. 되돌린 실행이 쓰던 Aimbase 실행의 중지를 요청한 뒤 같은 순서로 부르고 완료된 실행은 건너뛴다 */
    @Async("llmTaskExecutor")
    public void resumeAsync(UUID bidRequestId, UUID reviewId, List<String> staleWorkflowRunIds) {
        resume(bidRequestId, reviewId, staleWorkflowRunIds);
    }

    public void resume(UUID bidRequestId, UUID reviewId, List<String> staleWorkflowRunIds) {
        for (String workflowRunId : staleWorkflowRunIds) {
            try {
                llmPlatformClient.cancelWorkflowRun(workflowRunId);
            } catch (Exception e) {
                // 시한이나 서버 재시작으로 멈춘 옛 실행이 끝났거나 Aimbase 가 받지 않아도 이어 하기는 진행한다
                log.warn("[CR-220] 옛 리뷰 실행 중지 요청 실패: review={}, workflowRun={}, reason={}", reviewId, workflowRunId, e.getMessage());
            }
        }
        run(bidRequestId, reviewId);
    }

    public void run(UUID bidRequestId, UUID reviewId) {
        try {
            if (!call(bidRequestId, reviewId, ReviewRunRole.REVIEWER_CLAUDE, 1)
                    || !call(bidRequestId, reviewId, ReviewRunRole.REVIEWER_GPT, 1)) {
                return;
            }
            if (runService.match(reviewId) == 0) {
                runService.finishReview(reviewId);
                return;
            }
            if (!round(bidRequestId, reviewId, 1)) {
                return;
            }
            if (judgeService.assignedCount(reviewId, ReviewRunRole.JUDGE_C1, 2) > 0) {
                if (!round(bidRequestId, reviewId, 2)) {
                    return;
                }
                judgeService.closeUnchanged(reviewId);
                if (judgeService.assignedCount(reviewId, ReviewRunRole.JUDGE_C1, 3) > 0 && !round(bidRequestId, reviewId, 3)) {
                    return;
                }
            }
            if (judgeService.assignedCount(reviewId, ReviewRunRole.ARBITER, 1) > 0) {
                if (!call(bidRequestId, reviewId, ReviewRunRole.ARBITER, 1)) {
                    return;
                }
                judgeService.closeNotJudged(reviewId);
            }
            runService.finishReview(reviewId);
        } catch (Exception e) {
            log.error("[CR-212] 전체 리뷰 진행 오류: bidRequestId={}, review={}", bidRequestId, reviewId, e);
            runService.failReview(reviewId, "리뷰 진행 오류: " + e.getMessage());
        }
    }

    /** 1차 심사, 토론, 다시 판정은 C1, G1, C2, G2 순이다 */
    private boolean round(UUID bidRequestId, UUID reviewId, int roundNo) {
        for (ReviewRunRole judge : ReviewRunRole.JUDGES) {
            if (!call(bidRequestId, reviewId, judge, roundNo)) {
                return false;
            }
        }
        return true;
    }

    private boolean call(UUID bidRequestId, UUID reviewId, ReviewRunRole role, int roundNo) {
        ProposalReviewRun run = runService.openRun(reviewId, role, roundNo);
        if (run.isDone()) {
            return true;
        }
        UUID runId = run.getId();
        try {
            invoke(role, input(bidRequestId, reviewId, role, roundNo), workflowRunId -> runService.recordWorkflowRun(runId, workflowRunId));
        } catch (LLMPlatformException e) {
            log.warn("[CR-212] 리뷰 워크플로우 실패: review={}, {}, kind={}, resetsAt={}", reviewId, run.label(),
                    e.getErrorKind(), e.getResetsAt(), e);
            runService.failRun(runId, failure(e), e.getMessage(), e.getResetsAt());
            return false;
        }
        return runService.finishRun(runId);
    }

    /** BIZ-147: 실패 종류는 Aimbase 가 실행 오류에 적은 종류로만 가른다. 오류 글을 읽어 짐작하지 않는다 */
    static ReviewRunFailure failure(LLMPlatformException e) {
        WorkflowErrorKind kind = e.getErrorKind();
        if (kind == null) {
            return ReviewRunFailure.WORKFLOW_ERROR;
        }
        return switch (kind) {
            case USAGE_LIMIT -> ReviewRunFailure.USAGE_LIMIT;
            case TIMEOUT -> ReviewRunFailure.TIMEOUT;
        };
    }

    static Map<String, Object> input(UUID bidRequestId, UUID reviewId, ReviewRunRole role, int roundNo) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("reviewId", reviewId.toString());
        if (role.isReviewer()) {
            input.put("bidRequestId", bidRequestId.toString());
            input.put("reviewer", role.reviewer().name());
        } else if (role.isJudge()) {
            input.put("judge", role.judge().name());
            input.put("roundNo", roundNo);
        }
        return input;
    }

    private void invoke(ReviewRunRole role, Map<String, Object> input, Consumer<String> onRunStarted) {
        if (role == ReviewRunRole.REVIEWER_CLAUDE) {
            llmPlatformClient.runProposalReview(input, onRunStarted);
        } else if (role == ReviewRunRole.REVIEWER_GPT) {
            llmPlatformClient.runProposalReviewGpt(input, onRunStarted);
        } else if (role == ReviewRunRole.ARBITER) {
            llmPlatformClient.runProposalReviewArbiter(input, onRunStarted);
        } else if (role.judge().side() == ReviewerSide.CLAUDE) {
            llmPlatformClient.runProposalReviewJudge(input, onRunStarted);
        } else {
            llmPlatformClient.runProposalReviewJudgeGpt(input, onRunStarted);
        }
    }
}
