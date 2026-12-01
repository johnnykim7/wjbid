package com.biddingagency.domain.review.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import com.biddingagency.domain.review.entity.ReviewFindingType;
import com.biddingagency.domain.review.entity.ReviewIssueKind;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewStatus;
import com.biddingagency.domain.review.entity.ReviewVerdict;
import com.biddingagency.domain.review.entity.ReviewVerdictSource;
import com.biddingagency.domain.review.entity.ReviewerSide;
import com.biddingagency.domain.review.entity.ProposalReviewRun;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.biddingagency.domain.review.service.ReviewFixture.finding;
import static com.biddingagency.domain.review.service.ReviewFixture.location;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/** TC-DOC-639 ~ 648: 두 검토관 리뷰 지적 대조 (CR-212, BIZ-147, BIZ-165) */
class ReviewMatcherTest {

    private final ReviewFixture f = new ReviewFixture();
    private final ProposalSection s1 = f.section("Technical Approach");
    private final ProposalSection s2 = f.section("Management Plan");
    private final ProposalBlock b1 = f.block(s1, "We deliver within 30 days of award.");
    private final ProposalBlock b2 = f.block(s1, "Our manager reports weekly to the COR.");
    private final ProposalBlock b3 = f.block(s2, "Crews work five days a week.");

    private List<ProposalReviewIssue> matched(List<Map<String, Object>> claude, List<Map<String, Object>> gpt) {
        ProposalReview review = f.started();
        f.reviewed(review, claude, gpt);
        return f.issuesOf(review);
    }

    private Map<String, Object> at(String type, boolean critical, List<Map<String, Object>> locations) {
        Map<String, Object> raw = finding(type, critical, s1, b1, "We deliver");
        raw.put("locations", locations);
        return raw;
    }

    @Test
    @DisplayName("TC-DOC-639 대조_같은자리같은유형둘다비치명_두검토관일치")
    void 대조_두검토관일치() {
        List<ProposalReviewIssue> issues = matched(List.of(finding("COMPLIANCE", false, s1, b1, "We deliver")),
                List.of(finding("COMPLIANCE", false, s1, b1, "30 days")));

        assertThat(issues).extracting(ProposalReviewIssue::getKind, ProposalReviewIssue::getVerdict,
                        ProposalReviewIssue::getVerdictSource, ProposalReviewIssue::getFindingType, ProposalReviewIssue::getCritical)
                .containsExactly(tuple(ReviewIssueKind.AGREED, ReviewVerdict.VALID, ReviewVerdictSource.MATCH,
                        ReviewFindingType.COMPLIANCE, false));
        assertThat(f.findingsOf(issues.get(0))).extracting(ProposalReviewFinding::getReviewer)
                .containsExactly(ReviewerSide.CLAUDE, ReviewerSide.GPT);
    }

    @Test
    @DisplayName("TC-DOC-640 대조_한쪽치명_치명일치")
    void 대조_한쪽치명_치명일치() {
        List<ProposalReviewIssue> issues = matched(List.of(finding("COMPLIANCE", false, s1, b1, "We deliver")),
                List.of(finding("COMPLIANCE", true, s1, b1, "30 days")));

        assertThat(issues).extracting(ProposalReviewIssue::getKind, ProposalReviewIssue::getVerdict)
                .containsExactly(tuple(ReviewIssueKind.AGREED_CRITICAL, null));
    }

    @Test
    @DisplayName("TC-DOC-641 대조_자리안겹침_한쪽만둘")
    void 대조_자리안겹침_한쪽만둘() {
        List<ProposalReviewIssue> issues = matched(List.of(finding("PROOF", false, s1, b1, "We deliver")),
                List.of(finding("PROOF", false, s2, b3, "Crews work")));

        assertThat(issues).extracting(ProposalReviewIssue::getKind)
                .containsExactly(ReviewIssueKind.ONE_SIDE, ReviewIssueKind.ONE_SIDE);
    }

    @Test
    @DisplayName("TC-DOC-642 대조_유형다름_판단이다름")
    void 대조_유형다름_판단이다름() {
        List<ProposalReviewIssue> issues = matched(List.of(finding("CONSISTENCY", false, s1, b1, "We deliver")),
                List.of(finding("PROOF", false, s1, b1, "30 days")));

        assertThat(issues).extracting(ProposalReviewIssue::getKind).containsExactly(ReviewIssueKind.DIFFERENT);
    }

    @Test
    @DisplayName("TC-DOC-643 대조_한검토관지적둘_판단이다름")
    void 대조_한검토관지적둘_판단이다름() {
        List<ProposalReviewIssue> issues = matched(
                List.of(finding("PROOF", false, s1, b1, "We deliver"), finding("PROOF", false, s1, b2, "reports weekly")),
                List.of(at("PROOF", false, List.of(location(s1, b1, "30 days"), location(s1, b2, "Our manager")))));

        assertThat(issues).extracting(ProposalReviewIssue::getKind).containsExactly(ReviewIssueKind.DIFFERENT);
        assertThat(f.findingsOf(issues.get(0))).hasSize(3);
    }

    @Test
    @DisplayName("TC-DOC-644 대조_같은검토관끼리안이음")
    void 대조_같은검토관끼리안이음() {
        List<ProposalReviewIssue> issues = matched(
                List.of(finding("PROOF", false, s1, b1, "We deliver"), finding("EXPRESSION", false, s1, b1, "30 days")),
                List.of());

        assertThat(issues).extracting(ProposalReviewIssue::getKind)
                .containsExactly(ReviewIssueKind.ONE_SIDE, ReviewIssueKind.ONE_SIDE);
    }

    @Test
    @DisplayName("TC-DOC-645 대조_이어짐이전해짐")
    void 대조_이어짐이전해짐() {
        List<ReviewMatcher.Group> groups = ReviewMatcher.match(List.of(
                stored(1, ReviewerSide.CLAUDE, b1),
                stored(2, ReviewerSide.GPT, b1, b2),
                stored(3, ReviewerSide.CLAUDE, b2)));

        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).kind()).isEqualTo(ReviewIssueKind.DIFFERENT);
        assertThat(groups.get(0).findings()).extracting(ProposalReviewFinding::getOrderNo).containsExactly(1, 2, 3);
    }

    private ProposalReviewFinding stored(int orderNo, ReviewerSide reviewer, ProposalBlock... blocks) {
        List<Map<String, Object>> places = java.util.Arrays.stream(blocks)
                .map(b -> location(b.getSectionId().equals(s1.getId()) ? s1 : s2, b, "quote")).toList();
        return TestHelper.withId(ProposalReviewFinding.builder().orderNo(orderNo).reviewer(reviewer)
                .findingType(ReviewFindingType.PROOF).critical(false)
                .locationsJson(places).problem("문제").fixDirection("고칠 방향").build());
    }

    @Test
    @DisplayName("TC-DOC-646 대조_순번")
    void 대조_순번() {
        List<ReviewMatcher.Group> groups = ReviewMatcher.match(List.of(
                stored(3, ReviewerSide.CLAUDE, b3), stored(1, ReviewerSide.CLAUDE, b1), stored(2, ReviewerSide.CLAUDE, b2)));

        assertThat(groups).extracting(g -> g.first().getOrderNo()).containsExactly(1, 2, 3);
    }

    @Test
    @DisplayName("IT-10-130 8 TC-DOC-647 대조_두검토관0개_심사없이끝")
    void 대조_두검토관0개_심사없이끝() {
        given(f.llm.runProposalReview(any(), any())).willAnswer(inv -> {
            f.service.saveFindings(UUID.fromString((String) inv.<Map<String, Object>>getArgument(0).get("reviewId")),
                    ReviewerSide.CLAUDE, List.of());
            return null;
        });
        given(f.llm.runProposalReviewGpt(any(), any())).willAnswer(inv -> {
            f.service.saveFindings(UUID.fromString((String) inv.<Map<String, Object>>getArgument(0).get("reviewId")),
                    ReviewerSide.GPT, List.of());
            return null;
        });
        ProposalReview review = f.started();

        f.runner.run(f.bid.getId(), review.getId());

        assertThat(f.issues).isEmpty();
        assertThat(f.runs).extracting(ProposalReviewRun::getRole)
                .containsExactly(ReviewRunRole.REVIEWER_CLAUDE, ReviewRunRole.REVIEWER_GPT);
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.DONE);
    }

    @Test
    @DisplayName("IT-10-174 1 TC-DOC-648 대조_한쪽0개_전부한쪽만")
    void 대조_한쪽0개_전부한쪽만() {
        List<ProposalReviewIssue> issues = matched(List.of(
                finding("PROOF", false, s1, b1, "We deliver"),
                finding("PROOF", false, s1, b2, "Our manager"),
                finding("PROOF", false, s2, b3, "Crews work")), List.of());

        assertThat(issues).extracting(ProposalReviewIssue::getKind).containsOnly(ReviewIssueKind.ONE_SIDE).hasSize(3);
        assertThat(issues).extracting(i -> ProposalReviewService.foundBy(f.findingsOf(i))).containsOnly("CLAUDE");
    }
}
