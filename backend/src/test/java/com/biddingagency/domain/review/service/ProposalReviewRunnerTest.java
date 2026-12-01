package com.biddingagency.domain.review.service;

import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import com.biddingagency.domain.review.entity.ProposalReviewRun;
import com.biddingagency.domain.review.entity.ReviewFindingType;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static com.biddingagency.domain.review.service.ReviewFixture.arbitration;
import static com.biddingagency.domain.review.service.ReviewFixture.debate;
import static com.biddingagency.domain.review.service.ReviewFixture.finding;
import static com.biddingagency.domain.review.service.ReviewFixture.judgment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

/**
 * TC-DOC-649 ~ 659, 691: 전체 리뷰 실행 순서와 실패 (CR-212, BIZ-147, BIZ-165).
 * Aimbase 워크플로우는 흉내 내고, 흉내 낸 워크플로우가 실제 도구 저장을 불러 실행 줄과 판정을 남긴다.
 */
class ProposalReviewRunnerTest {

    private final ReviewFixture f = new ReviewFixture();

    private ProposalSection section;
    private List<Map<String, Object>> claude = List.of();
    private List<Map<String, Object>> gpt = List.of();
    /** 1차 심사와 다시 판정의 판정. null 이면 그 지적은 저장하지 않는다 */
    private BiFunction<ReviewJudge, ProposalReviewIssue, String> verdict = (judge, issue) -> "VALID";
    private BiFunction<ReviewJudge, ProposalReviewIssue, Boolean> willChange = (judge, issue) -> false;
    private final Set<String> silent = new HashSet<>();
    private final Map<String, LLMPlatformException> failures = new HashMap<>();

    private final List<String> calls = new ArrayList<>();
    private final Map<String, List<UUID>> assigned = new HashMap<>();
    private boolean overlapped;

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
        UUID reviewId = enter(inv, ReviewRunRole.of(side), 1);
        if (!silent.contains(key(ReviewRunRole.of(side), 1))) {
            f.service.saveFindings(reviewId, side, side == ReviewerSide.CLAUDE ? claude : gpt);
        }
        return null;
    }

    private Object judge(InvocationOnMock inv) {
        Map<String, Object> input = inv.getArgument(0);
        ReviewJudge judge = ReviewJudge.valueOf((String) input.get("judge"));
        int roundNo = (Integer) input.get("roundNo");
        ReviewRunRole role = ReviewRunRole.of(judge);
        UUID reviewId = enter(inv, role, roundNo);
        List<ProposalReviewIssue> issues = issuesFor(reviewId, role, roundNo);
        if (silent.contains(key(role, roundNo))) {
            return null;
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProposalReviewIssue issue : issues) {
            if (roundNo == 2) {
                out.add(debate(issue, willChange.apply(judge, issue)));
                continue;
            }
            String v = verdict.apply(judge, issue);
            if (v != null) {
                out.add(judgment(issue, v, quotes(issue)));
            }
        }
        f.judgeService.saveJudgments(reviewId, judge, roundNo, out);
        return null;
    }

    private Object arbiter(InvocationOnMock inv) {
        UUID reviewId = enter(inv, ReviewRunRole.ARBITER, 1);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProposalReviewIssue issue : issuesFor(reviewId, ReviewRunRole.ARBITER, 1)) {
            out.add(arbitration(issue, "VALID", "PROOF", false, List.of(f.findingsOf(issue).get(0).getId())));
        }
        f.judgeService.saveArbitration(reviewId, out);
        return null;
    }

    /** 부른 순서를 남기고, 그 순간 실행 중인 줄이 부른 실행 하나뿐인지 본다 */
    private UUID enter(InvocationOnMock inv, ReviewRunRole role, int roundNo) {
        Map<String, Object> input = inv.getArgument(0);
        String key = key(role, roundNo);
        calls.add(key);
        overlapped |= f.runs.stream().filter(ProposalReviewRun::isRunning).count() != 1;
        Consumer<String> onRunStarted = inv.getArgument(1);
        onRunStarted.accept("wf-" + calls.size());
        LLMPlatformException failure = failures.get(key);
        if (failure != null) {
            throw failure;
        }
        return UUID.fromString((String) input.get("reviewId"));
    }

    @SuppressWarnings("unchecked")
    private List<ProposalReviewIssue> issuesFor(UUID reviewId, ReviewRunRole role, int roundNo) {
        List<Map<String, Object>> rows = (List<Map<String, Object>>) f.judgeService.judgeIssues(reviewId, role, roundNo).get("issues");
        List<UUID> ids = rows.stream().map(r -> UUID.fromString((String) r.get("issueId"))).toList();
        assigned.put(key(role, roundNo), ids);
        return ids.stream().map(id -> f.issues.stream().filter(i -> i.getId().equals(id)).findFirst().orElseThrow()).toList();
    }

    private List<Map<String, Object>> quotes(ProposalReviewIssue issue) {
        return List.of(f.findingsOf(issue).get(0).getLocationsJson().get(0));
    }

    private static String key(ReviewRunRole role, int roundNo) {
        return role.name() + "/" + roundNo;
    }

    // 시나리오

    private ProposalBlock block(String text) {
        return f.block(section, text);
    }

    private ProposalReview run() {
        ProposalReview review = f.started();
        f.runner.run(f.bid.getId(), review.getId());
        return review;
    }

    private List<ReviewRunRole> rolesOf(ProposalReview review) {
        return f.runs.stream().filter(r -> r.getReviewId().equals(review.getId())).map(ProposalReviewRun::getRole).toList();
    }

    private ProposalReviewIssue issueAt(ProposalReview review, int orderNo) {
        return f.issuesOf(review).stream().filter(i -> i.getOrderNo() == orderNo).findFirst().orElseThrow();
    }

    /** 같은 블록에 Claude 와 GPT 가 다른 유형으로 짚은 지적. 판단이 다름이라 심사로 간다 */
    private void disputed(List<Map<String, Object>> claudeInto, List<Map<String, Object>> gptInto, String text) {
        ProposalBlock b = block(text);
        claudeInto.add(finding("PROOF", false, section, b, text.substring(0, 10)));
        gptInto.add(finding("CONSISTENCY", true, section, b, text.substring(0, 10)));
    }

    private static boolean firstRoundSplit(ReviewJudge judge) {
        return judge == ReviewJudge.C2 || judge == ReviewJudge.G2;
    }

    @Test
    @DisplayName("TC-DOC-649 리뷰시작_검토관실행부름")
    void 리뷰시작_검토관실행부름() {
        ProposalReview review = f.started();

        assertThat(review.getPhase()).isEqualTo(ReviewPhase.REVIEWING);
        assertThat(f.runs).extracting(ProposalReviewRun::getRole, ProposalReviewRun::getStatus, ProposalReviewRun::getSeqNo)
                .containsExactly(tuple(ReviewRunRole.REVIEWER_CLAUDE, ReviewRunStatus.RUNNING, 1));
        then(f.runnerCalled).should(times(1)).runAsync(f.bid.getId(), review.getId());

        f.runner.run(f.bid.getId(), review.getId());

        then(f.llm).should(times(1)).runProposalReview(argThat(in -> "CLAUDE".equals(in.get("reviewer"))), any());
        assertThat(f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1).getWorkflowRunId()).isEqualTo("wf-1");
    }

    @Test
    @DisplayName("TC-DOC-650 실행순서_다시판정까지")
    void 실행순서_다시판정까지() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        claude = c;
        gpt = g;
        verdict = (judge, issue) -> firstRoundSplit(judge) ? "NOT_VALID" : "VALID";
        willChange = (judge, issue) -> judge == ReviewJudge.G2;

        ProposalReview review = run();

        List<String> expected = new ArrayList<>(List.of("REVIEWER_CLAUDE/1", "REVIEWER_GPT/1"));
        for (int roundNo = 1; roundNo <= 3; roundNo++) {
            for (ReviewRunRole judge : ReviewRunRole.JUDGES) {
                expected.add(key(judge, roundNo));
            }
        }
        expected.add("ARBITER/1");
        assertThat(calls).containsExactlyElementsOf(expected);
        assertThat(f.runs).extracting(ProposalReviewRun::getSeqNo)
                .containsExactlyElementsOf(IntStream.rangeClosed(1, 15).boxed().toList());
        assertThat(f.runs).extracting(ProposalReviewRun::getStatus).containsOnly(ReviewRunStatus.DONE);
        assertThat(overlapped).isFalse();
        assertThat(List.of(review.getStatus(), review.getPhase())).containsExactly(ReviewStatus.DONE, ReviewPhase.ARBITRATING);
    }

    @Test
    @DisplayName("IT-10-173 1 TC-DOC-651 실행순서_모두두검토관일치")
    void 실행순서_모두두검토관일치() {
        ProposalBlock b = block("We deliver within 30 days of award.");
        claude = List.of(finding("PROOF", false, section, b, "We deliver"));
        gpt = List.of(finding("PROOF", false, section, b, "30 days"));

        ProposalReview review = run();

        assertThat(rolesOf(review)).containsExactly(ReviewRunRole.REVIEWER_CLAUDE, ReviewRunRole.REVIEWER_GPT);
        assertThat(List.of(review.getPhase(), review.getStatus())).containsExactly(ReviewPhase.MATCHING, ReviewStatus.DONE);
    }

    @Test
    @DisplayName("IT-10-173 2 TC-DOC-652 실행순서_1차모두같음")
    void 실행순서_1차모두같음() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        disputed(c, g, "Our manager reports weekly to the COR.");
        claude = c;
        gpt = g;

        ProposalReview review = run();

        assertThat(f.runs).hasSize(7);
        assertThat(f.runs).extracting(ProposalReviewRun::getRoundNo).containsOnly(1);
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.DONE);
    }

    @Test
    @DisplayName("IT-10-173 3 TC-DOC-653 실행순서_토론아무도안바꿈")
    void 실행순서_토론아무도안바꿈() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        disputed(c, g, "Our manager reports weekly to the COR.");
        claude = c;
        gpt = g;
        verdict = (judge, issue) -> issue.getOrderNo() == 2 && firstRoundSplit(judge) ? "NOT_VALID" : "VALID";

        ProposalReview review = run();

        ProposalReviewIssue x = issueAt(review, 1);
        ProposalReviewIssue y = issueAt(review, 2);
        assertThat(f.runs).hasSize(11);
        assertThat(f.runs).extracting(ProposalReviewRun::getRoundNo).doesNotContain(3);
        assertThat(y).extracting(ProposalReviewIssue::getVerdict, ProposalReviewIssue::getVerdictSource,
                        ProposalReviewIssue::getFindingType, ProposalReviewIssue::getCritical)
                .containsExactly(ReviewVerdict.NEEDS_DECISION, ReviewVerdictSource.NO_CHANGE, ReviewFindingType.PROOF, true);
        assertThat(assigned.get("ARBITER/1")).containsExactly(x.getId());
        assertThat(x.getVerdictSource()).isEqualTo(ReviewVerdictSource.ARBITER);
    }

    @Test
    @DisplayName("TC-DOC-692 실행순서_판정관맡을것없음_판정관안부름")
    void 실행순서_판정관맡을것없음_판정관안부름() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        claude = c;
        gpt = g;
        verdict = (judge, issue) -> firstRoundSplit(judge) ? "NOT_VALID" : "VALID";

        ProposalReview review = run();

        ProposalReviewIssue x = issueAt(review, 1);
        assertThat(f.runs).hasSize(10);
        assertThat(rolesOf(review)).doesNotContain(ReviewRunRole.ARBITER);
        then(f.llm).should(never()).runProposalReviewArbiter(any(), any());
        assertThat(List.of(x.getVerdict(), x.getVerdictSource()))
                .containsExactly(ReviewVerdict.NEEDS_DECISION, ReviewVerdictSource.NO_CHANGE);
        assertThat(List.of(review.getStatus(), review.getPhase())).containsExactly(ReviewStatus.DONE, ReviewPhase.DEBATING);
    }

    @Test
    @DisplayName("TC-DOC-654 실행순서_바꾸겠다는지적만다시판정")
    void 실행순서_바꾸겠다는지적만다시판정() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        disputed(c, g, "Our manager reports weekly to the COR.");
        claude = c;
        gpt = g;
        verdict = (judge, issue) -> firstRoundSplit(judge) ? "NOT_VALID" : "VALID";
        willChange = (judge, issue) -> judge == ReviewJudge.C1 && issue.getOrderNo() == 1;

        ProposalReview review = run();

        ProposalReviewIssue x = issueAt(review, 1);
        ProposalReviewIssue y = issueAt(review, 2);
        assertThat(assigned.get("JUDGE_C1/3")).containsExactly(x.getId());
        assertThat(assigned.get("JUDGE_G2/3")).containsExactly(x.getId());
        assertThat(List.of(y.getVerdict(), y.getVerdictSource()))
                .containsExactly(ReviewVerdict.NEEDS_DECISION, ReviewVerdictSource.NO_CHANGE);
        assertThat(assigned.get("ARBITER/1")).containsExactly(x.getId());
    }

    @Test
    @DisplayName("IT-10-174 2 TC-DOC-655 1차판정없음_같지않음")
    void 일차판정없음_같지않음() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        claude = c;
        gpt = g;
        verdict = (judge, issue) -> judge == ReviewJudge.C1 ? null : "VALID";

        ProposalReview review = run();

        ProposalReviewIssue x = issueAt(review, 1);
        assertThat(f.judgmentsOf(x)).extracting(j -> j.getJudge() + "/" + j.getRoundNo())
                .doesNotContain("C1/1").contains("G1/1", "C2/1", "G2/1");
        assertThat(assigned.get("JUDGE_C1/2")).containsExactly(x.getId());
    }

    @Test
    @DisplayName("IT-10-130 9 IT-10-177 5 TC-DOC-656 실행실패_워크플로우오류_회차실패")
    void 실행실패_워크플로우오류_회차실패() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        claude = c;
        gpt = g;
        failures.put("REVIEWER_GPT/1", new LLMPlatformException("Codex CLI 실행이 실패했습니다"));

        ProposalReview review = run();

        ProposalReviewRun gptRun = f.run(review, ReviewRunRole.REVIEWER_GPT, 1);
        assertThat(List.of(gptRun.getStatus(), gptRun.getFailureCode()))
                .containsExactly(ReviewRunStatus.FAILED, ReviewRunFailure.WORKFLOW_ERROR);
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.FAILED);
        assertThat(review.getFailureReason()).contains("GPT 검토관", "Codex CLI 실행이 실패했습니다");
        assertThat(calls).containsExactly("REVIEWER_CLAUDE/1", "REVIEWER_GPT/1");
        assertThat(f.findings).extracting(ProposalReviewFinding::getReviewer).containsExactly(ReviewerSide.CLAUDE);
        then(f.llm).should(never()).runProposalReviewJudge(any(), any());
    }

    @Test
    @DisplayName("IT-10-177 5 TC-DOC-657 실행실패_저장안함")
    void 실행실패_저장안함() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        claude = c;
        gpt = g;
        silent.add("JUDGE_G1/1");

        ProposalReview review = run();

        ProposalReviewRun g1 = f.run(review, ReviewRunRole.JUDGE_G1, 1);
        assertThat(List.of(g1.getStatus(), g1.getFailureCode(), review.getStatus()))
                .containsExactly(ReviewRunStatus.FAILED, ReviewRunFailure.NOT_SAVED, ReviewStatus.FAILED);
        assertThat(review.getFailureReason()).startsWith("심사위원 G1 (1차 심사)");
        assertThat(calls).doesNotContain("JUDGE_C2/1");
    }

    @Test
    @DisplayName("IT-10-177 5 TC-DOC-658 실행실패_구독한도")
    void 실행실패_구독한도() {
        failures.put("REVIEWER_CLAUDE/1", new LLMPlatformException("사용 한도에 걸렸습니다", WorkflowErrorKind.USAGE_LIMIT));

        ProposalReview review = run();

        assertThat(List.of(f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1).getFailureCode(), review.getStatus()))
                .containsExactly(ReviewRunFailure.USAGE_LIMIT, ReviewStatus.FAILED);
        then(f.llm).should(never()).runProposalReviewGpt(any(), any());
    }

    @Test
    @DisplayName("IT-10-130 6 TC-DOC-659 서버기동_실행중줄_실패")
    void 서버기동_실행중줄_실패() {
        ProposalReview review = f.started();

        f.runService.failInterrupted();

        ProposalReviewRun first = f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1);
        assertThat(List.of(review.getStatus(), first.getStatus()))
                .containsExactly(ReviewStatus.FAILED, ReviewRunStatus.FAILED);
        assertThat(List.of(review.getFailureReason(), first.getFailureReason()))
                .containsOnly(ProposalReviewRunService.RESTART_REASON);
    }

    @Test
    @DisplayName("IT-10-177 5 TC-DOC-691 실행실패_시한_회차실패")
    void 실행실패_시한_회차실패() {
        List<Map<String, Object>> c = new ArrayList<>();
        List<Map<String, Object>> g = new ArrayList<>();
        disputed(c, g, "We deliver within 30 days of award.");
        claude = c;
        gpt = g;
        failures.put("JUDGE_C1/1", new LLMPlatformException("실행 시한을 넘겼습니다", WorkflowErrorKind.TIMEOUT));

        ProposalReview review = run();

        ProposalReviewRun c1 = f.run(review, ReviewRunRole.JUDGE_C1, 1);
        assertThat(List.of(c1.getStatus(), c1.getFailureCode(), review.getStatus()))
                .containsExactly(ReviewRunStatus.FAILED, ReviewRunFailure.TIMEOUT, ReviewStatus.FAILED);
        assertThat(review.getFailureReason()).contains("심사위원 C1");
        then(f.llm).should(never()).runProposalReviewJudgeGpt(any(), any());
    }
}
