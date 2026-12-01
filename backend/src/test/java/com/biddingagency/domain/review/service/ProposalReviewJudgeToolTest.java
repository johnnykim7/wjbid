package com.biddingagency.domain.review.service;

import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.review.entity.JudgeVerdict;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import com.biddingagency.domain.review.entity.ProposalReviewJudgment;
import com.biddingagency.domain.review.entity.ReviewFindingType;
import com.biddingagency.domain.review.entity.ReviewIssueKind;
import com.biddingagency.domain.review.entity.ReviewJudge;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewVerdict;
import com.biddingagency.domain.review.entity.ReviewVerdictSource;
import com.biddingagency.domain.review.entity.ReviewerSide;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static com.biddingagency.domain.review.service.ReviewFixture.arbitration;
import static com.biddingagency.domain.review.service.ReviewFixture.criteria;
import static com.biddingagency.domain.review.service.ReviewFixture.debate;
import static com.biddingagency.domain.review.service.ReviewFixture.finding;
import static com.biddingagency.domain.review.service.ReviewFixture.judgment;
import static com.biddingagency.domain.review.service.ReviewFixture.location;
import static com.biddingagency.domain.review.service.ReviewFixture.reasonsOf;
import static com.biddingagency.domain.review.service.ReviewFixture.rejected;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/** TC-DOC-663 ~ 680: 심사위원과 판정관의 입력과 저장 (CR-212, BIZ-145, BIZ-165) */
class ProposalReviewJudgeToolTest {

    private final ReviewFixture f = new ReviewFixture();
    private final ProposalReviewJudgeService judges = f.judgeService;
    private ProposalSection s1;
    private ProposalBlock b1;
    private ProposalBlock b2;
    private ProposalBlock b3;
    private ProposalReview review;

    @BeforeEach
    void setUp() {
        s1 = f.section("Technical Approach");
        b1 = f.block(s1, "We deliver within 30 days of award.");
        b2 = f.block(s1, "Our manager reports weekly to the COR.");
        b3 = f.block(s1, "Crews work five days a week.");
    }

    // 회차 진행

    private List<ProposalReviewIssue> matched(List<Map<String, Object>> claude, List<Map<String, Object>> gpt) {
        review = f.started();
        f.reviewed(review, claude, gpt);
        return f.issuesOf(review);
    }

    /** 같은 블록에 두 검토관이 다른 유형으로 짚은 판정할 지적을 count 개 만든다 */
    private List<ProposalReviewIssue> disputed(int count) {
        List<ProposalBlock> blocks = List.of(b1, b2, b3);
        List<Map<String, Object>> claude = new ArrayList<>();
        List<Map<String, Object>> gpt = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            claude.add(finding("PROOF", false, s1, blocks.get(i), quote(blocks.get(i))));
            gpt.add(finding("CONSISTENCY", false, s1, blocks.get(i), quote(blocks.get(i))));
        }
        return matched(claude, gpt);
    }

    private static String quote(ProposalBlock block) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> content = (List<Map<String, Object>>) block.getContentJson().get("content");
        return ((String) content.get(0).get("text")).substring(0, 12);
    }

    private void open(ReviewRunRole role, int roundNo) {
        f.runService.openRun(review.getId(), role, roundNo);
    }

    /** 네 심사위원이 차례로 실행하고 저장한다. answer 가 null 이면 그 지적은 저장하지 않는다 */
    private void round(int roundNo, BiFunction<ReviewJudge, ProposalReviewIssue, Map<String, Object>> answer) {
        for (ReviewRunRole role : ReviewRunRole.JUDGES) {
            open(role, roundNo);
            List<Map<String, Object>> out = new ArrayList<>();
            for (ProposalReviewIssue issue : assigned(role, roundNo)) {
                Map<String, Object> row = answer.apply(role.judge(), issue);
                if (row != null) {
                    out.add(row);
                }
            }
            judges.saveJudgments(review.getId(), role.judge(), roundNo, out);
            f.runService.finishRun(f.run(review, role, roundNo).getId());
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> input(ReviewRunRole role, int roundNo) {
        return (List<Map<String, Object>>) judges.judgeIssues(review.getId(), role, roundNo).get("issues");
    }

    private List<ProposalReviewIssue> assigned(ReviewRunRole role, int roundNo) {
        return input(role, roundNo).stream().map(r -> UUID.fromString((String) r.get("issueId")))
                .map(id -> f.issues.stream().filter(i -> i.getId().equals(id)).findFirst().orElseThrow()).toList();
    }

    private Map<String, Object> verdict(ProposalReviewIssue issue, String verdict) {
        return judgment(issue, verdict, List.of(f.findingsOf(issue).get(0).getLocationsJson().get(0)));
    }

    /** 1차 넷이 갈려 토론으로 간다 */
    private Map<String, Object> split(ReviewJudge judge, ProposalReviewIssue issue) {
        return verdict(issue, judge.side() == ReviewerSide.GPT ? "NOT_VALID" : "VALID");
    }

    private Map<String, Object> save(ReviewJudge judge, int roundNo, Map<String, Object> row) {
        return judges.saveJudgments(review.getId(), judge, roundNo, List.of(row));
    }

    private ProposalReviewJudgment judgmentOf(ProposalReviewIssue issue, ReviewJudge judge, int roundNo) {
        return f.judgmentsOf(issue).stream().filter(j -> j.getJudge() == judge && j.getRoundNo() == roundNo)
                .findFirst().orElse(null);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> row, String key) {
        return (List<Map<String, Object>>) row.get(key);
    }

    // 심사 입력

    @Test
    @DisplayName("TC-DOC-663 심사입력_1차_일치뺀전부")
    void 심사입력_1차_일치뺀전부() {
        given(f.complianceService.sectionRequirements(any(), any()))
                .willReturn(List.of(Map.<String, Object>of("reqId", "L.3.2", "text", "The offeror shall describe delivery.")));
        List<ProposalReviewIssue> issues = matched(
                List.of(finding("PROOF", false, s1, b1, "We deliver"), finding("PROOF", false, s1, b2, "Our manager")),
                List.of(finding("PROOF", false, s1, b1, "30 days"), finding("EXPRESSION", false, s1, b3, "Crews work")));
        open(ReviewRunRole.JUDGE_C1, 1);

        List<Map<String, Object>> rows = input(ReviewRunRole.JUDGE_C1, 1);

        assertThat(issues.get(0).getKind()).isEqualTo(ReviewIssueKind.AGREED);
        assertThat(rows).extracting(r -> r.get("kind")).containsExactly("ONE_SIDE", "ONE_SIDE");
        assertThat(rows).allSatisfy(r -> {
            assertThat(list(r, "findings")).hasSize(1);
            assertThat(list(r, "blocks")).extracting(b -> b.get("text")).hasSize(1).doesNotContainNull();
            assertThat(list(r, "lines")).extracting(l -> l.get("reqId")).containsExactly("L.3.2");
            assertThat(r).doesNotContainKey("judgments");
        });
    }

    @Test
    @DisplayName("TC-DOC-664 심사입력_토론_넷의1차")
    void 심사입력_토론_넷의1차() {
        disputed(1);
        round(1, this::split);
        open(ReviewRunRole.JUDGE_C1, 2);

        List<Map<String, Object>> rows = input(ReviewRunRole.JUDGE_C1, 2);

        assertThat(rows).hasSize(1);
        assertThat(list(rows.get(0), "judgments")).extracting(j -> j.get("judge"), j -> j.get("verdict"))
                .containsExactly(tuple("C1", "VALID"),
                        tuple("G1", "NOT_VALID"),
                        tuple("C2", "VALID"),
                        tuple("G2", "NOT_VALID"));
        assertThat(list(rows.get(0), "judgments")).allSatisfy(j -> {
            assertThat(j.get("reason")).isNotNull();
            assertThat((List<?>) j.get("quotes")).hasSize(1);
        });
    }

    @Test
    @DisplayName("TC-DOC-665 심사입력_실행아님_거부")
    void 심사입력_실행아님_거부() {
        disputed(1);
        open(ReviewRunRole.JUDGE_C1, 1);

        assertThatThrownBy(() -> judges.judgeIssues(review.getId(), ReviewRunRole.JUDGE_C2, 1))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("심사위원 C2");
    }

    // 심사 판정 저장

    @Test
    @DisplayName("IT-10-180 1 TC-DOC-666 판정저장_인용없음_거부")
    void 판정저장_인용없음_거부() {
        ProposalReviewIssue issue = disputed(1).get(0);
        open(ReviewRunRole.JUDGE_C1, 1);

        Map<String, Object> result = save(ReviewJudge.C1, 1, judgment(issue, "VALID", List.of()));

        assertThat(List.of(result.get("saved"), rejected(result).get(0).get("index"))).containsExactly(0, 0);
        assertThat(reasonsOf(result)).contains("quotes");
    }

    @Test
    @DisplayName("IT-10-180 2 TC-DOC-667 판정저장_인용이블록글에없음_거부")
    void 판정저장_인용이블록글에없음_거부() {
        ProposalReviewIssue issue = disputed(1).get(0);
        open(ReviewRunRole.JUDGE_C1, 1);

        Map<String, Object> result = save(ReviewJudge.C1, 1,
                judgment(issue, "VALID", List.of(location(s1, b1, "We deliver within 10 days"))));

        assertThat(result.get("saved")).isEqualTo(0);
        assertThat(judgmentOf(issue, ReviewJudge.C1, 1)).isNull();
    }

    @Test
    @DisplayName("IT-10-180 3 TC-DOC-668 판정저장_모름인용없음_저장")
    void 판정저장_모름인용없음_저장() {
        ProposalReviewIssue issue = disputed(1).get(0);
        open(ReviewRunRole.JUDGE_C1, 1);

        Map<String, Object> result = save(ReviewJudge.C1, 1, judgment(issue, "UNSURE", List.of()));

        assertThat(result.get("saved")).isEqualTo(1);
        assertThat(judgmentOf(issue, ReviewJudge.C1, 1).getVerdict()).isEqualTo(JudgeVerdict.UNSURE);
    }

    @Test
    @DisplayName("TC-DOC-669 판정저장_맡지않은지적_거부")
    void 판정저장_맡지않은지적_거부() {
        ProposalReviewIssue agreed = matched(
                List.of(finding("PROOF", false, s1, b1, "We deliver"), finding("PROOF", false, s1, b2, "Our manager")),
                List.of(finding("PROOF", false, s1, b1, "30 days"))).get(0);
        open(ReviewRunRole.JUDGE_C1, 1);

        Map<String, Object> result = save(ReviewJudge.C1, 1, verdict(agreed, "VALID"));

        assertThat(reasonsOf(result)).contains("issueId");
    }

    @Test
    @DisplayName("IT-10-177 6 TC-DOC-670 판정저장_두번_마지막남음")
    void 판정저장_두번_마지막남음() {
        ProposalReviewIssue issue = disputed(1).get(0);
        open(ReviewRunRole.JUDGE_C1, 1);

        save(ReviewJudge.C1, 1, verdict(issue, "VALID"));
        save(ReviewJudge.C1, 1, verdict(issue, "NOT_VALID"));

        assertThat(f.judgmentsOf(issue)).extracting(ProposalReviewJudgment::getVerdict).containsExactly(JudgeVerdict.NOT_VALID);
    }

    @Test
    @DisplayName("TC-DOC-671 판정저장_토론꼴틀림_거부")
    void 판정저장_토론꼴틀림_거부() {
        ProposalReviewIssue issue = disputed(1).get(0);
        round(1, this::split);
        open(ReviewRunRole.JUDGE_C1, 2);
        Map<String, Object> withVerdict = debate(issue, false);
        withVerdict.put("verdict", "VALID");
        Map<String, Object> noWillChange = debate(issue, false);
        noWillChange.remove("willChange");

        Map<String, Object> first = save(ReviewJudge.C1, 2, withVerdict);
        Map<String, Object> second = save(ReviewJudge.C1, 2, noWillChange);

        assertThat(List.of(reasonsOf(first).contains("verdict"), reasonsOf(second).contains("willChange")))
                .containsExactly(true, true);
        assertThat(judgmentOf(issue, ReviewJudge.C1, 2)).isNull();
    }

    @Test
    @DisplayName("TC-DOC-672 판정저장_다시판정바꿈표시")
    void 판정저장_다시판정바꿈표시() {
        List<ProposalReviewIssue> issues = disputed(2);
        round(1, this::split);
        round(2, (judge, issue) -> debate(issue, true));
        open(ReviewRunRole.JUDGE_C1, 3);

        judges.saveJudgments(review.getId(), ReviewJudge.C1, 3,
                List.of(verdict(issues.get(0), "NOT_VALID"), verdict(issues.get(1), "VALID")));

        assertThat(List.of(judgmentOf(issues.get(0), ReviewJudge.C1, 3).getChanged(),
                judgmentOf(issues.get(1), ReviewJudge.C1, 3).getChanged())).containsExactly(true, false);
    }

    @Test
    @DisplayName("TC-DOC-673 판정저장_일부만_판정없음")
    void 판정저장_일부만_판정없음() {
        List<ProposalReviewIssue> issues = disputed(2);
        ProposalReviewIssue x = issues.get(0);
        ProposalReviewIssue y = issues.get(1);
        round(1, (judge, issue) -> judge == ReviewJudge.C1 && issue == y ? null : verdict(issue, "VALID"));
        round(2, (judge, issue) -> debate(issue, true));
        round(3, (judge, issue) -> verdict(issue, "VALID"));
        open(ReviewRunRole.ARBITER, 1);

        List<Map<String, Object>> rows = input(ReviewRunRole.ARBITER, 1);

        assertThat(judgmentOf(y, ReviewJudge.C1, 1)).isNull();
        assertThat(judgmentOf(x, ReviewJudge.C1, 1)).isNotNull();
        Map<String, Object> yRow = rows.stream().filter(r -> r.get("issueId").equals(y.getId().toString())).findFirst().orElseThrow();
        assertThat(list(yRow, "judgments")).extracting(j -> j.get("judge") + "/" + j.get("roundNo"))
                .doesNotContain("C1/1").contains("G1/1", "C2/1", "G2/1");
    }

    // 판정관

    /** 1차 넷이 모두 같아 판정관으로 바로 간다 */
    private void toArbiter() {
        round(1, (judge, issue) -> verdict(issue, "VALID"));
        open(ReviewRunRole.ARBITER, 1);
    }

    private Map<String, Object> arbitrate(Map<String, Object> row) {
        return judges.saveArbitration(review.getId(), List.of(row));
    }

    private UUID firstFinding(ProposalReviewIssue issue) {
        return f.findingsOf(issue).get(0).getId();
    }

    @Test
    @DisplayName("TC-DOC-674 판정입력_세차수전문")
    void 판정입력_세차수전문() {
        disputed(1);
        round(1, this::split);
        round(2, (judge, issue) -> debate(issue, judge == ReviewJudge.G1));
        round(3, (judge, issue) -> verdict(issue, "VALID"));
        open(ReviewRunRole.ARBITER, 1);

        Map<String, Object> result = judges.judgeIssues(review.getId(), ReviewRunRole.ARBITER, 1);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("issues");
        assertThat(list(rows.get(0), "judgments")).extracting(j -> j.get("roundNo"))
                .containsExactly(1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3);
        assertThat(list(result, "criteria")).extracting(c -> c.get("no")).containsExactly(1, 2, 3, 4, 5, 6);
    }

    @Test
    @DisplayName("TC-DOC-675 판정저장_선택없음_거부")
    void 판정저장_선택없음_거부() {
        ProposalReviewIssue issue = disputed(1).get(0);
        toArbiter();

        Map<String, Object> result = arbitrate(arbitration(issue, "VALID", "PROOF", false, List.of()));

        assertThat(reasonsOf(result)).contains("selectedFindingIds");
        assertThat(issue.getVerdict()).isNull();
    }

    @Test
    @DisplayName("TC-DOC-676 판정저장_다른지적선택_거부")
    void 판정저장_다른지적선택_거부() {
        List<ProposalReviewIssue> issues = disputed(2);
        toArbiter();

        Map<String, Object> result = arbitrate(arbitration(issues.get(0), "VALID", "PROOF", false,
                List.of(firstFinding(issues.get(1)))));

        assertThat(reasonsOf(result)).contains("selectedFindingIds[0]");
    }

    @Test
    @DisplayName("TC-DOC-677 판정저장_기준여섯아님_거부")
    void 판정저장_기준여섯아님_거부() {
        ProposalReviewIssue issue = disputed(1).get(0);
        toArbiter();
        Map<String, Object> row = arbitration(issue, "VALID", "PROOF", false, List.of(firstFinding(issue)));
        row.put("criteria", criteria(5));

        Map<String, Object> result = arbitrate(row);

        assertThat(reasonsOf(result)).contains("criteria");
    }

    @Test
    @DisplayName("TC-DOC-678 판정저장_문제맞음")
    void 판정저장_문제맞음() {
        ProposalReviewIssue issue = disputed(1).get(0);
        toArbiter();
        List<ProposalReviewFinding> members = f.findingsOf(issue);

        Map<String, Object> result = arbitrate(arbitration(issue, "VALID", "PROOF", true, List.of(members.get(1).getId())));

        assertThat(result.get("saved")).isEqualTo(1);
        assertThat(List.<Object>of(issue.getVerdict(), issue.getVerdictSource(), issue.getFindingType(), issue.getCritical()))
                .containsExactly(ReviewVerdict.VALID, ReviewVerdictSource.ARBITER, ReviewFindingType.PROOF, true);
        assertThat(members).extracting(ProposalReviewFinding::isSelected).containsExactly(false, true);
    }

    @Test
    @DisplayName("TC-DOC-679 판정저장_맡지않은지적_거부")
    void 판정관_맡지않은지적_거부() {
        List<ProposalReviewIssue> issues = matched(
                List.of(finding("PROOF", false, s1, b1, "We deliver"), finding("PROOF", false, s1, b2, "Our manager"),
                        finding("PROOF", false, s1, b3, "Crews work")),
                List.of(finding("PROOF", false, s1, b1, "30 days"), finding("CONSISTENCY", false, s1, b3, "five days")));
        ProposalReviewIssue agreed = issues.get(0);
        ProposalReviewIssue unchanged = issues.get(2);
        round(1, (judge, issue) -> issue == unchanged ? split(judge, issue) : verdict(issue, "VALID"));
        round(2, (judge, issue) -> debate(issue, false));
        judges.closeUnchanged(review.getId());
        open(ReviewRunRole.ARBITER, 1);

        Map<String, Object> a = arbitrate(arbitration(agreed, "VALID", "PROOF", false, List.of(firstFinding(agreed))));
        Map<String, Object> b = arbitrate(arbitration(unchanged, "VALID", "PROOF", false, List.of(firstFinding(unchanged))));

        assertThat(List.of(agreed.getKind(), unchanged.getVerdictSource()))
                .containsExactly(ReviewIssueKind.AGREED, ReviewVerdictSource.NO_CHANGE);
        assertThat(List.of(reasonsOf(a).contains("issueId"), reasonsOf(b).contains("issueId"))).containsExactly(true, true);
        assertThat(unchanged.getVerdict()).isEqualTo(ReviewVerdict.NEEDS_DECISION);
    }

    @Test
    @DisplayName("IT-10-173 4 TC-DOC-680 판정관미판정_판단필요")
    void 판정관미판정_판단필요() {
        List<ProposalReviewIssue> issues = disputed(2);
        toArbiter();
        arbitrate(arbitration(issues.get(0), "NOT_VALID", null, null, null));

        judges.closeNotJudged(review.getId());

        assertThat(List.of(issues.get(0).getVerdict(), issues.get(1).getVerdict(), issues.get(1).getVerdictSource()))
                .containsExactly(ReviewVerdict.NOT_VALID, ReviewVerdict.NEEDS_DECISION, ReviewVerdictSource.NOT_JUDGED);
    }
}
