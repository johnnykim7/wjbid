package com.biddingagency.domain.review.service;

import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.service.SubmissionCheckService;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewerSide;
import com.biddingagency.mcp.tool.ProposalReviewMcpTool;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.biddingagency.domain.review.service.ReviewFixture.NOW;
import static com.biddingagency.domain.review.service.ReviewFixture.finding;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** TC-DOC-660 ~ 662: 두 검토관 리뷰 지적 저장 도구 (CR-212, BIZ-145) */
class ProposalReviewMcpToolTest {

    private final ReviewFixture f = new ReviewFixture();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ProposalReviewMcpTool tool = new ProposalReviewMcpTool(f.service, f.judgeService,
            mock(BidRequestService.class), mock(SubmissionCheckService.class), f.documentCompositionService,
            f.proposalService, objectMapper);

    private ProposalSection section;
    private ProposalBlock b1;
    private ProposalBlock b2;
    private ProposalReview review;

    @BeforeEach
    void setUp() {
        section = f.section("Technical Approach");
        b1 = f.block(section, "We deliver within 30 days of award.");
        b2 = f.block(section, "Our manager reports weekly to the COR.");
        review = f.started();
    }

    private Map<String, Object> save(String reviewer, List<Map<String, Object>> findings) throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("reviewId", review.getId().toString());
        if (reviewer != null) {
            args.put("reviewer", reviewer);
        }
        args.put("findings", findings);
        return objectMapper.readValue(tool.saveReviewFindings(args), new TypeReference<>() {
        });
    }

    private List<Map<String, Object>> two() {
        return List.of(finding("PROOF", false, section, b1, "We deliver"), finding("EXPRESSION", false, section, b2, "Our manager"));
    }

    @SuppressWarnings("unchecked")
    private static List<String> reasons(Map<String, Object> result, int index) {
        return (List<String>) ((List<Map<String, Object>>) result.get("rejected")).get(index).get("reasons");
    }

    @Test
    @DisplayName("IT-10-180 5 TC-DOC-660 지적저장_reviewer없음_거부")
    void 지적저장_reviewer없음_거부() throws Exception {
        Map<String, Object> result = save(null, two());

        assertThat(List.of(result.get("saved"), ((List<?>) result.get("rejected")).size())).containsExactly(0, 2);
        assertThat(reasons(result, 0)).containsExactly(ProposalReviewService.NO_REVIEWER);
        assertThat(f.findings).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-661 지적저장_그검토관실행아님_거부")
    void 지적저장_그검토관실행아님_거부() throws Exception {
        save("CLAUDE", List.of());
        f.runService.finishRun(f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1).getId());
        f.runService.openRun(review.getId(), ReviewRunRole.REVIEWER_GPT, 1);

        Map<String, Object> result = save("CLAUDE", two());

        assertThat(List.of(result.get("saved"), ((List<?>) result.get("rejected")).size())).containsExactly(0, 2);
        assertThat(reasons(result, 1)).containsExactly(ProposalReviewService.NOT_RUNNING);
    }

    @Test
    @DisplayName("TC-DOC-662 지적저장_검토관과순번")
    void 지적저장_검토관과순번() throws Exception {
        save("CLAUDE", two());
        f.runService.finishRun(f.run(review, ReviewRunRole.REVIEWER_CLAUDE, 1).getId());
        f.runService.openRun(review.getId(), ReviewRunRole.REVIEWER_GPT, 1);

        Map<String, Object> result = save("gpt", two());

        assertThat(result.get("saved")).isEqualTo(2);
        assertThat(f.findings.stream().filter(x -> x.getReviewer() == ReviewerSide.GPT).map(ProposalReviewFinding::getOrderNo))
                .containsExactly(3, 4);
        assertThat(f.run(review, ReviewRunRole.REVIEWER_GPT, 1).getSavedAt()).isEqualTo(NOW);
    }
}
