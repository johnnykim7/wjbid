package com.biddingagency.mcp.tool;

import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.service.ComplianceFixture;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.planning.service.ProposalPlanningService;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;

/** TC-DOC-417, 418: 절 기획 입력 (CR-172, BID-DOC-011, BIZ-125) */
@ExtendWith(MockitoExtension.class)
class ProposalPlanningMcpToolTest {

    @Mock private BidDocumentService bidDocumentService;
    @Mock private BidRequestService bidRequestService;
    @Mock private ProposalService proposalService;
    @Mock private ComplianceService complianceService;
    @Mock private DocumentReadingService documentReadingService;
    @Mock private DocumentCompositionService documentCompositionService;
    @Mock private WinStrategyService winStrategyService;
    @Mock private ProposalPlanningService planningService;
    @Mock private DocumentPagesService documentPagesService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ComplianceFixture f = new ComplianceFixture();
    private ProposalPlanningMcpTool tool;
    private ProposalSection first;
    private ProposalSection fourth;

    @BeforeEach
    void setUp() {
        tool = new ProposalPlanningMcpTool(bidDocumentService, bidRequestService, proposalService, complianceService,
                documentReadingService, documentPagesService, documentCompositionService, winStrategyService, planningService,
                objectMapper);
        first = f.section("Quality", List.of("REQ-001"));
        first.savePlan(Map.of("sectionStrategy", Map.of("what", "품질 관리"), "topic", Map.of("sentence", "점검으로 결함을 줄입니다")),
                LocalDateTime.now());
        fourth = f.section("Staffing", List.of("REQ-002"));
        lenient().when(bidDocumentService.findById(f.document.getId())).thenReturn(f.document);
        lenient().when(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).thenReturn(f.bidRequest);
        lenient().when(planningService.orderedSections(f.document.getId())).thenReturn(List.of(first, fourth));
        lenient().when(proposalService.getChapters(f.document.getId())).thenReturn(List.of(f.chapter));
        lenient().when(proposalService.getSections(f.chapter.getId())).thenReturn(List.of(first, fourth));
        lenient().when(documentCompositionService.designNotice(f.opportunityId())).thenReturn(Optional.empty());
    }

    private JsonNode input(String... sectionIds) throws Exception {
        return objectMapper.readTree(tool.getSectionPlanInput(Map.of(
                "documentId", f.document.getId().toString(), "sectionIds", List.of(sectionIds))));
    }

    @Test
    @DisplayName("TC-DOC-417 절기획입력_앞서저장한기획서포함")
    void 절기획입력_앞서저장한기획서포함() throws Exception {
        JsonNode prior = input(fourth.getId().toString()).get("priorPlans");

        assertThat(List.<Object>of(prior.size(), prior.get(0).get("sectionId").asText(),
                prior.get(0).get("sectionStrategy").get("what").asText(), prior.get(0).get("topic").get("sentence").asText()))
                .containsExactly(1, first.getId().toString(), "품질 관리", "점검으로 결함을 줄입니다");
    }

    @Test
    @DisplayName("TC-DOC-418 절기획입력_다른문서절_거부")
    void 절기획입력_다른문서절_거부() {
        ProposalSection other = TestHelper.withId(ProposalSection.builder().chapterId(UUID.randomUUID()).title("Other").build());

        assertThatThrownBy(() -> input(fourth.getId().toString(), other.getId().toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(other.getId().toString());
    }
}
