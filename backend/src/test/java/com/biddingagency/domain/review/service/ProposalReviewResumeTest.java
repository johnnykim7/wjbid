package com.biddingagency.domain.review.service;

import com.biddingagency.domain.analysis.dto.BidAnalysisDto.Person;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.review.ProposalReviewException;
import com.biddingagency.domain.review.dto.ProposalReviewDto.Overview;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import com.biddingagency.domain.review.entity.ProposalReviewRun;
import com.biddingagency.domain.review.entity.ReviewJudge;
import com.biddingagency.domain.review.entity.ReviewPhase;
import com.biddingagency.domain.review.entity.ReviewRunFailure;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewRunStatus;
import com.biddingagency.domain.review.entity.ReviewStatus;
import com.biddingagency.domain.review.entity.ReviewVerdict;
import com.biddingagency.domain.review.entity.ReviewVerdictSource;
import com.biddingagency.domain.review.entity.ReviewerSide;
import com.biddingagency.integration.llmplatform.LLMPlatformException;
import com.biddingagency.integration.llmplatform.WorkflowErrorKind;
import com.biddingagency.integration.llmplatform.dto.WorkflowRunResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import static com.biddingagency.domain.review.service.ReviewFixture.arbitration;
import static com.biddingagency.domain.review.service.ReviewFixture.debate;
import static com.biddingagency.domain.review.service.ReviewFixture.finding;
import static com.biddingagency.domain.review.service.ReviewFixture.judgment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

/**
 * TC-RESUME-001 ~ 019: 전체 리뷰 실패한 단계부터 이어 하기 (CR-220, BIZ-147).
 * Aimbase 워크플로우는 흉내 내고, 흉내 낸 워크플로우가 실제 저장 도구를 불러 실행 줄과 지적, 판정을 남긴다.
 */
class ProposalReviewResumeTest {

    private final ReviewFixture f = new ReviewFixture();

    private ProposalSection section;
    private List<Map<String, Object>> claude = List.of();
    private List<Map<String, Object>> gpt = List.of();
    private BiFunction<ReviewJudge, ProposalReviewIssue, String> verdict = (judge, issue) -> "VALID";
    private BiFunction<ReviewJudge, ProposalReviewIssue, Boolean> willChange = (judge, issue) -> false;
    /** 부르자마자 실패 */
    private final Map<String, LLMPlatformException> failures = new HashMap<>();
    /** 저장한 뒤 실패 */
    private final Map<String, LLMPlatformException> failuresAfterSave = new HashMap<>();
    private final List<String> calls = new ArrayList<>();

    @BeforeEach
    void setUp() {
        section = f.section("Technical Approach");
        given(f.llm.runProposalReview(any(), any())).willAnswer(inv -> reviewer(inv, ReviewerSide.CLAUDE));
        given(f.llm.runProposalReviewGpt(any(), any())).willAnswer(inv -> reviewer(inv, ReviewerSide.GPT));
        given(f.llm.runProposalReviewJudge(any(), any())).willAnswer(this::judge);
        given(f.llm.runProposalReviewJudgeGpt(any(), any())).willAnswer(this::judge);
        given(f.llm.runProposalReviewArbiter(any(), any())).willAnswer(this::arbiter);
    }

    // 흉내 낸 워크플로우

    private Object reviewer(InvocationOnMock inv, ReviewerSide side) {
        ReviewRunRole role = ReviewRunRole.of(side);
        UUID reviewId = enter(inv, role, 1);
        f.service.saveFindings(reviewId, side, side == ReviewerSide.CLAUDE ? claude : gpt);
        afterSave(role, 1);
        return null;
    }

    private Object judge(InvocationOnMock inv) {
        Map<String, Object> input = inv.getArgument(0);
        ReviewJudge judge = ReviewJudge.valueOf((String) input.get("judge"));
        int roundNo = (Integer) input.get("roundNo");
        ReviewRunRole role = ReviewRunRole.of(judge);
        UUID reviewId = enter(inv, role, roundNo);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProposalReviewIssue issue : issuesFor(reviewId, role, roundNo)) {
            if (roundNo == 2) {
                out.add(debate(issue, willChange.apply(judge, issue)));
            } else {
                out.add(judgment(issue, verdict.apply(judge, issue), quotes(issue)));
            }
        }
        f.judgeService.saveJudgments(reviewId, judge, roundNo, out);
        afterSave(role, roundNo);
        return null;
    }

    private Object arbiter(InvocationOnMock inv) {
        UUID reviewId = enter(inv, ReviewRunRole.ARBITER, 1);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProposalReviewIssue issue : issuesFor(reviewId, ReviewRunRole.ARBITER, 1)) {
            out.add(arbitration(issue, "VALID", "PROOF", false, List.of(f.findingsOf(issue).get(0).getId())));
        }
        f.judgeService.saveArbitration(reviewId, out);
        afterSave(ReviewRunRole.ARBITER, 1);
        return null;
    }

    private UUID enter(InvocationOnMock inv, ReviewRunRole role, int roundNo) {
        Map<String, Object> input = inv.getArgument(0);
        String key = key(role, roundNo);
        calls.add(key);
        Consumer<String> onRunStarted = inv.getArgument(1);
        onRunStarted.accept("wf-" + key);
        LLMPlatformException failure = failures.get(key);
        if (failure != null) {
            throw failure;
        }
        return UUID.fromString((String) input.get("reviewId"));
    }

    private void afterSave(ReviewRunRole role, int roundNo) {
        LLMPlatformException failure = failuresAfterSave.get(key(role, roundNo));
        if (failure != null) {
            throw failure;
        }
    }

    @SuppressWarnings("unchecked")
    private List<ProposalReviewIssue> issuesFor(UUID reviewId, ReviewRunRole role, int roundNo) {
        List<Map<String, Object>> rows = (List<Map<String, Object>>) f.judgeService.judgeIssues(reviewId, role, roundNo).get("issues");
        return rows.stream().map(r -> UUID.fromString((String) r.get("issueId")))
                .map(id -> f.issues.stream().filter(i -> i.getId().equals(id)).findFirst().orElseThrow()).toList();
    }

    private List<Map<String, Object>> quotes(ProposalReviewIssue issue) {
        return List.of(f.findingsOf(issue).get(0).getLocationsJson().get(0));
    }

    private static String key(ReviewRunRole role, int roundNo) {
        return role.name() + "/" + roundNo;
    }

    // 시나리오

    private ProposalReview run() {
        ProposalReview review = f.started();
        f.runner.run(f.bid.getId(), review.getId());
        return review;
    }

    /** 같은 블록을 두 검토관이 다른 유형으로 짚어 심사로 가는 지적 */
    private void disputed(List<Map<String, Object>> c, List<Map<String, Object>> g, String text) {
        ProposalBlock b = f.block(section, text);
        c.add(finding("PROOF", false, section, b, text.substring(0, 10)));
        g.add(finding("CONSISTENCY", true, section, b, text.substring(0, 10)));
    }

    /** 세 차수와 판정관까지 15번 도는 회차의 지적 하나 */
    private void fullRounds() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        claude = c;
        gpt = g;
        verdict = (judge, issue) -> judge == ReviewJudge.C2 || judge == ReviewJudge.G2 ? "NOT_VALID" : "VALID";
        willChange = (judge, issue) -> judge == ReviewJudge.G2;
    }

    private static LLMPlatformException usageLimit() {
        return new LLMPlatformException("cli_account_limited:resets_at=:type=usage_limit:", WorkflowErrorKind.USAGE_LIMIT);
    }

    /** 이어 하기 요청과, 커밋 뒤 실행 순서가 받는 옛 실행 ID */
    @SuppressWarnings("unchecked")
    private List<String> resume() {
        f.service.resume(f.bid.getId(), f.adminId);
        org.mockito.ArgumentCaptor<List<String>> stale = org.mockito.ArgumentCaptor.forClass(List.class);
        then(f.runnerCalled).should().resumeAsync(eq(f.bid.getId()), any(), stale.capture());
        return stale.getValue();
    }

    private ProposalReviewException conflict(Runnable call) {
        ProposalReviewException e = catchThrowableOfType(call::run, ProposalReviewException.class);
        assertThat(List.<Object>of(e.getStatus().value(), e.getCode())).containsExactly(409, "REVIEW_NOT_RESUMABLE");
        return e;
    }

    private String resumeBlocker() {
        return conflict(() -> f.service.resume(f.bid.getId(), f.adminId)).getResumeBlocker();
    }

    private List<Object> snapshot(ProposalReviewRun r) {
        return Arrays.asList(r.getSeqNo(), r.getStatus(), r.getStartedAt(), r.getWorkflowRunId());
    }

    @Test
    @DisplayName("IT-10-206 5 TC-RESUME-001 이어하기_완료된실행_다시부르지않음")
    void 이어하기_완료된실행_다시부르지않음() {
        fullRounds();
        failures.put("JUDGE_G2/3", usageLimit());
        ProposalReview review = run();
        assertThat(f.runs.stream().filter(ProposalReviewRun::isDone).count()).isEqualTo(13);
        Map<UUID, List<Object>> before = new HashMap<>();
        f.runs.stream().filter(ProposalReviewRun::isDone).forEach(r -> before.put(r.getId(), snapshot(r)));
        failures.clear();
        calls.clear();

        List<String> stale = resume();
        f.runner.resume(f.bid.getId(), review.getId(), stale);

        assertThat(calls).containsExactly("JUDGE_G2/3", "ARBITER/1");
        before.forEach((id, snap) -> assertThat(snapshot(f.runs.stream().filter(r -> r.getId().equals(id)).findFirst().orElseThrow()))
                .isEqualTo(snap));
        assertThat(f.runs).hasSize(15);
        assertThat(f.run(review, ReviewRunRole.JUDGE_G2, 3).getSeqNo()).isEqualTo(14);
        assertThat(f.runs).extracting(ProposalReviewRun::getStatus).containsOnly(ReviewRunStatus.DONE);
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.DONE);
    }

    @Test
    @DisplayName("TC-RESUME-002 이어하기_실패한심사위원_그실행판정지우고다시부름")
    void 이어하기_실패한심사위원_그실행판정지우고다시부름() {
        fullRounds();
        failuresAfterSave.put("JUDGE_G1/1", usageLimit());
        ProposalReview review = run();
        ProposalReviewRun g1 = f.run(review, ReviewRunRole.JUDGE_G1, 1);
        assertThat(f.judgments).extracting(j -> j.getJudge() + "/" + j.getRoundNo()).containsExactly("C1/1", "G1/1");
        ReflectionTestUtils.setField(g1, "resetsAt", LocalDateTime.of(2026, 12, 1, 9, 0));

        resume();

        assertThat(f.judgments).extracting(j -> j.getJudge() + "/" + j.getRoundNo()).containsExactly("C1/1");
        assertThat(Arrays.asList(g1.getStatus(), g1.getStartedAt(), g1.getFinishedAt(), g1.getSavedAt(), g1.getFailureCode(),
                g1.getFailureReason(), g1.getWorkflowRunId(), g1.getResetsAt()))
                .containsExactly(ReviewRunStatus.RUNNING, ReviewFixture.NOW, null, null, null, null, null, null);
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.RUNNING);
    }

    @Test
    @DisplayName("IT-10-212 1 TC-RESUME-003 이어하기_실패한검토관_그검토관지적지움")
    void 이어하기_실패한검토관_그검토관지적지움() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        disputed(c, g, "Our manager reports weekly to the COR.");
        disputed(c, g, "Staff are trained on base security rules.");
        claude = c;
        gpt = g.subList(0, 2);
        failuresAfterSave.put("REVIEWER_GPT/1", usageLimit());
        ProposalReview review = run();
        assertThat(review.getFindingCount()).isEqualTo(5);

        resume();

        assertThat(f.findings).extracting(ProposalReviewFinding::getReviewer).containsOnly(ReviewerSide.CLAUDE).hasSize(3);
        assertThat(review.getFindingCount()).isEqualTo(3);
        assertThat(review.getFindingsSavedAt()).isNotNull();
    }

    @Test
    @DisplayName("IT-10-209 4 TC-RESUME-004 이어하기_대조뒤실패_대조다시안함")
    void 이어하기_대조뒤실패_대조다시안함() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        ProposalBlock agreed = f.block(section, "Our team holds every required license.");
        c.add(finding("PROOF", false, section, agreed, "Our team h"));
        g.add(finding("PROOF", false, section, agreed, "Our team h"));
        c.add(finding("PROOF", false, section, f.block(section, "We deliver within 30 days."), "We deliver"));
        c.add(finding("PROOF", false, section, f.block(section, "Our manager reports weekly."), "Our manage"));
        c.add(finding("PROOF", false, section, f.block(section, "Staff are trained on rules."), "Staff are "));
        ProposalReview review = f.started();
        assertThat(f.reviewed(review, c, g)).isEqualTo(3);
        f.runService.failReview(review.getId(), "리뷰 진행 오류: 대조 뒤 정리 실패");
        List<UUID> issueIds = f.issuesOf(review).stream().map(ProposalReviewIssue::getId).toList();

        List<String> stale = resume();
        f.runner.resume(f.bid.getId(), review.getId(), stale);

        assertThat(stale).isEmpty();
        assertThat(f.issuesOf(review)).extracting(ProposalReviewIssue::getId).containsExactlyElementsOf(issueIds);
        assertThat(calls).first().isEqualTo("JUDGE_C1/1");
        assertThat(calls).doesNotContain("REVIEWER_CLAUDE/1", "REVIEWER_GPT/1");
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.DONE);
    }

    @Test
    @DisplayName("IT-10-211 3 TC-RESUME-005 이어하기_옛실행중지요청")
    void 이어하기_옛실행중지요청() {
        fullRounds();
        failures.put("JUDGE_C1/1", new LLMPlatformException("실행 시한을 넘겼습니다", WorkflowErrorKind.TIMEOUT));
        ProposalReview review = run();
        failures.clear();

        List<String> stale = resume();
        f.runner.resume(f.bid.getId(), review.getId(), stale);

        assertThat(stale).containsExactly("wf-JUDGE_C1/1");
        InOrder order = inOrder(f.llm);
        order.verify(f.llm, times(1)).cancelWorkflowRun("wf-JUDGE_C1/1");
        order.verify(f.llm).runProposalReviewJudge(any(), any());
    }

    @Test
    @DisplayName("IT-10-211 4 TC-RESUME-006 이어하기_중지요청실패_그래도이어함")
    void 이어하기_중지요청실패_그래도이어함() {
        fullRounds();
        failures.put("JUDGE_C1/1", new LLMPlatformException("실행 시한을 넘겼습니다", WorkflowErrorKind.TIMEOUT));
        ProposalReview review = run();
        failures.clear();
        willThrow(new LLMPlatformException("Aimbase 연결 실패")).given(f.llm).cancelWorkflowRun(any());

        List<String> stale = resume();
        f.runner.resume(f.bid.getId(), review.getId(), stale);

        assertThat(review.getStatus()).isEqualTo(ReviewStatus.DONE);
    }

    @Test
    @DisplayName("IT-10-212 3 TC-RESUME-007 이어하기_판정관실패_판정관판정과선택지움")
    void 이어하기_판정관실패_판정관판정과선택지움() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        disputed(c, g, "Our manager reports weekly to the COR.");
        claude = c;
        gpt = g;
        // 지적 1 은 넷이 같아 판정관으로, 지적 2 는 넷이 갈리고 토론에서 아무도 바꾸지 않아 판단 필요로 닫힌다
        verdict = (judge, issue) -> issue.getOrderNo() == 1 || judge == ReviewJudge.C1 || judge == ReviewJudge.G1 ? "VALID" : "NOT_VALID";
        willChange = (judge, issue) -> false;
        failuresAfterSave.put("ARBITER/1", usageLimit());
        ProposalReview review = run();
        ProposalReviewIssue arbitrated = f.issuesOf(review).get(0);
        ProposalReviewIssue unchanged = f.issuesOf(review).get(1);
        assertThat(List.of(arbitrated.getVerdictSource(), unchanged.getVerdictSource()))
                .containsExactly(ReviewVerdictSource.ARBITER, ReviewVerdictSource.NO_CHANGE);
        assertThat(f.findingsOf(arbitrated)).extracting(ProposalReviewFinding::isSelected).contains(true);

        resume();

        assertThat(Arrays.asList(arbitrated.getVerdict(), arbitrated.getVerdictSource(), arbitrated.getFindingType(),
                arbitrated.getCritical(), arbitrated.getArbiterReason(), arbitrated.getCriteriaJson()))
                .containsOnlyNulls();
        assertThat(f.findingsOf(arbitrated)).extracting(ProposalReviewFinding::isSelected).containsOnly(false);
        assertThat(List.of(unchanged.getVerdict(), unchanged.getVerdictSource()))
                .containsExactly(ReviewVerdict.NEEDS_DECISION, ReviewVerdictSource.NO_CHANGE);
    }

    @Test
    @DisplayName("IT-10-208 1 TC-RESUME-008 이어하기_완료회차_거부")
    void 이어하기_완료회차_거부() {
        ProposalReview review = run();
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.DONE);

        assertThat(resumeBlocker()).isEqualTo("RESUME_NOT_FAILED");
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.DONE);
        then(f.runnerCalled).should(never()).resumeAsync(any(), any(), anyList());
    }

    @Test
    @DisplayName("IT-10-208 1 TC-RESUME-009 이어하기_리뷰중회차_거부")
    void 이어하기_리뷰중회차_거부() {
        f.started();

        assertThat(resumeBlocker()).isEqualTo("RESUME_NOT_FAILED");
    }

    @Test
    @DisplayName("IT-10-208 1 TC-RESUME-010 이어하기_예전회차_거부")
    void 이어하기_예전회차_거부() {
        ProposalReview review = f.started();
        review.enter(null);
        f.runService.failReview(review.getId(), "리뷰 진행 오류");

        assertThat(resumeBlocker()).isEqualTo("RESUME_LEGACY");
    }

    @Test
    @DisplayName("IT-10-209 1 TC-RESUME-011 이어하기_회차없음_거부")
    void 이어하기_회차없음_거부() {
        assertThat(resumeBlocker()).isEqualTo("RESUME_NO_REVIEW");
        assertThat(f.service.overview(f.bid.getId())).extracting(Overview::resumable, Overview::notResumableReason)
                .containsExactly(false, "RESUME_NO_REVIEW");
    }

    @Test
    @DisplayName("IT-10-208 1 TC-RESUME-012 이어하기_본문이나절구성바뀜_거부")
    void 이어하기_본문이나절구성바뀜_거부() {
        f.block(section, "We deliver within 30 days of award.");
        failures.put("REVIEWER_GPT/1", usageLimit());
        run();

        f.rewriteBlock(section, 0, "We deliver within 45 days of award.");
        assertThat(resumeBlocker()).isEqualTo("RESUME_BODY_CHANGED");

        f.rewriteBlock(section, 0, "We deliver within 30 days of award.");
        f.section("Management Plan");
        assertThat(resumeBlocker()).isEqualTo("RESUME_BODY_CHANGED");
    }

    @Test
    @DisplayName("IT-10-211 2 TC-RESUME-013 이어하기_서버재시작으로실패_이어함")
    void 이어하기_서버재시작으로실패_이어함() {
        ProposalReview review = f.started();
        f.runService.failInterrupted();
        ProposalReviewRun first = f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1);
        assertThat(first.getFailureCode()).isNull();

        resume();

        assertThat(List.of(review.getStatus(), first.getStatus())).containsExactly(ReviewStatus.RUNNING, ReviewRunStatus.RUNNING);
    }

    @Test
    @DisplayName("IT-10-214 1 TC-RESUME-014 한도실패_풀리는시각있음_서울시각으로남김")
    void 한도실패_풀리는시각있음_서울시각으로남김() {
        failures.put("REVIEWER_CLAUDE/1", new LLMPlatformException("cli_account_limited:resets_at=:type=usage_limit:",
                WorkflowErrorKind.USAGE_LIMIT, Instant.parse("2026-12-03T12:43:00Z")));

        ProposalReview review = run();

        ProposalReviewRun first = f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1);
        assertThat(List.of(first.getFailureCode(), first.getResetsAt()))
                .containsExactly(ReviewRunFailure.USAGE_LIMIT, LocalDateTime.of(2026, 12, 3, 21, 43));
    }

    @Test
    @DisplayName("IT-10-214 2 IT-10-209 3 TC-RESUME-015 한도실패_풀리는시각없거나잘못됨_비움")
    void 한도실패_풀리는시각없거나잘못됨_비움() {
        assertThat(resetsAtOf(Map.of("kind", "USAGE_LIMIT", "resetsAt", "2026-12-04T13:56:00+09:00")))
                .isEqualTo(Instant.parse("2026-12-04T04:56:00Z"));
        assertThat(resetsAtOf(Map.of("kind", "USAGE_LIMIT"))).isNull();
        assertThat(resetsAtOf(Map.of("kind", "USAGE_LIMIT", "resetsAt", "12:43 PM"))).isNull();
        assertThat(resetsAtOf("cli_account_limited:resets_at=:type=usage_limit:")).isNull();

        failures.put("REVIEWER_CLAUDE/1", new LLMPlatformException("실행 시한을 넘겼습니다",
                WorkflowErrorKind.TIMEOUT, Instant.parse("2026-12-03T12:43:00Z")));
        ProposalReview review = run();

        ProposalReviewRun first = f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1);
        assertThat(Arrays.asList(first.getFailureCode(), first.getResetsAt())).containsExactly(ReviewRunFailure.TIMEOUT, null);
    }

    private static Instant resetsAtOf(Object error) {
        WorkflowRunResponse response = new WorkflowRunResponse();
        response.setError(error);
        return response.errorResetsAt();
    }

    @Test
    @DisplayName("TC-RESUME-016 조회_이어하기칸")
    void 조회_이어하기칸() {
        given(f.analysisService.person(f.adminId)).willReturn(new Person(f.adminId, "관리자"));
        failures.put("REVIEWER_CLAUDE/1", new LLMPlatformException("한도", WorkflowErrorKind.USAGE_LIMIT,
                Instant.parse("2026-12-03T12:43:00Z")));
        run();

        Overview failed = f.service.overview(f.bid.getId());
        assertThat(failed).extracting(Overview::resumable, Overview::notResumableReason).containsExactly(true, null);
        assertThat(failed.review().runs()).extracting(r -> r.resetsAt()).containsExactly(LocalDateTime.of(2026, 12, 3, 21, 43));
        assertThat(failed.review().resumedAt()).isNull();

        Overview resumed = f.service.resume(f.bid.getId(), f.adminId);
        assertThat(resumed).extracting(Overview::resumable, Overview::notResumableReason).containsExactly(false, "RESUME_NOT_FAILED");
        assertThat(List.of(resumed.review().resumedBy().name(), resumed.review().resumedAt()))
                .containsExactly("관리자", ReviewFixture.NOW);
        assertThat(resumed.review().runs()).extracting(r -> r.resetsAt()).containsOnlyNulls();
    }

    @Test
    @DisplayName("IT-10-208 1 TC-RESUME-017 이어하기_시작조건안맞음_거부")
    void 이어하기_시작조건안맞음_거부() {
        failures.put("REVIEWER_CLAUDE/1", usageLimit());
        run();
        ReflectionTestUtils.setField(f.bid, "state", BidRequestState.GENERATING);

        assertThat(resumeBlocker()).isEqualTo("REVIEW_NOT_IN_REVIEW");
    }

    @Test
    @DisplayName("TC-RESUME-018 이어하기_회차되돌림")
    void 이어하기_회차되돌림() {
        fullRounds();
        failures.put("JUDGE_G2/2", usageLimit());
        ProposalReview review = run();
        assertThat(review.getFailureReason()).startsWith("심사위원 G2 (토론)");
        review.enter(ReviewPhase.MATCHING);

        resume();

        assertThat(Arrays.asList(review.getStatus(), review.getFailureReason(), review.getFinishedAt(),
                review.getResumedBy(), review.getResumedAt(), review.getPhase()))
                .containsExactly(ReviewStatus.RUNNING, null, null, f.adminId, ReviewFixture.NOW, ReviewPhase.DEBATING);
        then(f.runnerCalled).should(times(1)).resumeAsync(eq(f.bid.getId()), eq(review.getId()), anyList());
    }

    @Test
    @DisplayName("IT-10-210 TC-RESUME-019 이어하기_두번요청_두번째거부")
    void 이어하기_두번요청_두번째거부() {
        failures.put("REVIEWER_GPT/1", usageLimit());
        run();

        f.service.resume(f.bid.getId(), f.adminId);
        assertThat(resumeBlocker()).isEqualTo("RESUME_NOT_FAILED");

        then(f.runnerCalled).should(times(1)).resumeAsync(any(), any(), anyList());
        assertThat(f.runs).extracting(ProposalReviewRun::getRole, ProposalReviewRun::getStatus)
                .containsExactly(tuple(ReviewRunRole.REVIEWER_CLAUDE, ReviewRunStatus.DONE),
                        tuple(ReviewRunRole.REVIEWER_GPT, ReviewRunStatus.RUNNING));
    }
}
