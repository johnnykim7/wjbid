package com.biddingagency.mcp.tool;

import com.biddingagency.domain.proposal.service.EvidenceAttachService;
import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.entity.FulfillmentParty;
import com.biddingagency.domain.compliance.entity.FulfillmentStatus;
import com.biddingagency.domain.compliance.entity.FulfillmentType;
import com.biddingagency.domain.compliance.entity.RequirementFulfillmentMap;
import com.biddingagency.domain.compliance.repository.RequirementFulfillmentMapRepository;
import com.biddingagency.domain.compliance.service.ComplianceFixture;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.compliance.service.RequirementSyncService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.repository.BidDocumentRepository;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.notice.entity.NoticeGenerationStatus;
import com.biddingagency.domain.notice.repository.NoticeRepository;
import com.biddingagency.domain.opportunity.entity.OpportunityRequirementItem;
import com.biddingagency.domain.opportunity.entity.OpportunityVisibility;
import com.biddingagency.domain.opportunity.entity.RequirementCategory;
import com.biddingagency.domain.opportunity.entity.RequirementLevel;
import com.biddingagency.domain.opportunity.repository.OpportunityRequirementItemRepository;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.FormFillService;
import com.biddingagency.domain.proposal.service.FormSourceService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.proposal.service.VerificationLogService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.rfp.service.ReferenceSampleService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;

/**
 * TC-COMP-013 ~ TC-COMP-020: 제안서 도구가 컴플라이언스 매트릭스를 쓴다 (CR-159, BIZ-076, BIZ-077)
 * TC-DOC-288, 289, TC-COMP-028, 029: 평가받지 않는 문서는 평가 항목과 대응 REQ ID 를 받지 않는다 (CR-178, BIZ-095)
 * TC-DOC-298 ~ 301, TC-COMP-032, 033: 문서마다 자기 평가 항목과 그 항목의 줄만 받는다 (CR-180, BIZ-096)
 * TC-DOC-554, 557, 558, 581: 목차 저장의 문서 서식과 설계 입력의 공고 사실 (CR-173 4회차, BIZ-152)
 * TC-DOC-590, 591: 정부 양식 줄은 평가받는 문서가 받지도 걸지도 않는다 (CR-210, BIZ-096, BIZ-102)
 */
@ExtendWith(MockitoExtension.class)
class ProposalMcpToolTest {

    @Mock private BidRequestService bidRequestService;
    @Mock private BidDocumentService bidDocumentService;
    @Mock private NoticeRepository noticeRepository;
    @Mock private ProposalService proposalService;
    @Mock private ReferenceSampleService referenceSampleService;
    @Mock private VerificationLogService verificationLogService;
    @Mock private BidRequestRepository bidRequestRepository;
    @Mock private OpportunityRequirementItemRepository requirementRepository;
    @Mock private RequirementFulfillmentMapRepository fulfillmentMapRepository;
    @Mock private BidDocumentRepository documentRepository;
    @Mock private DocumentReadingService documentReadingService;
    @Mock private com.biddingagency.domain.analysis.service.BidAnalysisService bidAnalysisService;
    @Mock private com.biddingagency.domain.compliance.service.SubmissionCheckService submissionCheckService;
    @Mock private com.biddingagency.domain.strategy.service.WinStrategyService winStrategyService;
    @Mock private com.biddingagency.domain.planning.service.ProposalPlanningService planningService;
    @Mock private FormSourceService formSourceService;
    @Mock private FormFillService formFillService;
    @Mock private com.biddingagency.domain.reading.service.DocumentPagesService documentPagesService;
    @Mock private com.biddingagency.domain.proposal.repository.ProposalBlockRepository blockRepository;
    @Mock private com.biddingagency.domain.setting.service.SystemSettingService systemSettingService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ComplianceFixture f = new ComplianceFixture();
    private ProposalMcpTool tool;
    private OpportunityRequirementItem req1;
    private OpportunityRequirementItem req2;

    @BeforeEach
    void setUp() {
        DocumentCompositionService compositionService = new DocumentCompositionService(noticeRepository,
                org.mockito.Mockito.mock(com.biddingagency.domain.bid.repository.BidRequestRepository.class), "COVER_LETTER,TECHNICAL_PROPOSAL");
        ComplianceService complianceService = new ComplianceService(bidRequestRepository, requirementRepository,
                fulfillmentMapRepository, documentRepository, noticeRepository, proposalService, compositionService,
                Clock.systemDefaultZone());
        tool = new ProposalMcpTool(bidRequestService, bidDocumentService, noticeRepository, proposalService,
                referenceSampleService, verificationLogService, complianceService, compositionService, documentReadingService,
                bidAnalysisService, submissionCheckService, winStrategyService, planningService, formSourceService,
                formFillService, new EvidenceAttachService(documentReadingService, documentPagesService, blockRepository),
                new com.biddingagency.domain.document.format.SubmissionFormatService(systemSettingService), objectMapper);
        lenient().doAnswer(inv -> {
            f.document.replaceSubmissionFormat(inv.getArgument(1));
            return null;
        }).when(bidDocumentService).replaceSubmissionFormat(eq(f.document.getId()), any());
        lenient().when(bidAnalysisService.decisionConditions(any())).thenReturn(
                new com.biddingagency.domain.analysis.service.BidAnalysisService.DecisionConditions(null, List.of()));
        req1 = f.shallPlatform("REQ-001", ComplianceFixture.QC);
        req2 = f.shallPlatform("REQ-002", ComplianceFixture.PP);
        lenient().when(documentRepository.findById(f.document.getId())).thenReturn(Optional.of(f.document));
        lenient().when(bidDocumentService.findById(f.document.getId())).thenReturn(f.document);
        lenient().when(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).thenReturn(f.bidRequest);
    }

    private void givenMatrix(OpportunityRequirementItem... lines) {
        given(requirementRepository.findByOpportunityIdAndReqIdIsNotNullOrderBySortOrderAsc(f.opportunityId()))
                .willReturn(List.of(lines));
    }

    private Map<String, Object> structureArgs(List<String> refs) {
        return Map.of("documentId", f.document.getId().toString(), "chapters", List.of(Map.of(
                "factorLabel", "1", "factorTitle", "Technical",
                "sections", List.of(Map.of("title", "Quality", "requirementRefs", refs)))));
    }

    private void givenSavedStructure(ProposalSection section) {
        given(proposalService.saveStructure(any(), any())).willReturn(List.of(f.chapter));
        given(proposalService.getSections(f.chapter.getId())).willReturn(List.of(section));
        given(proposalService.getAllSections(f.document.getId())).willReturn(List.of(section));
    }

    private void givenSection(ProposalSection section) {
        given(proposalService.getSection(section.getId())).willReturn(section);
        given(proposalService.getChapter(f.chapter.getId())).willReturn(f.chapter);
    }

    private Map<String, Object> verifyArgs(ProposalSection section, Map<String, Object> check) {
        return Map.of("targetType", "PROPOSAL_SECTION", "targetId", section.getId().toString(), "verdict", "PASS",
                "attempt", 1, "requirementChecks", List.of(check));
    }

    private RequirementFulfillmentMap savedMap() {
        ArgumentCaptor<RequirementFulfillmentMap> captor = ArgumentCaptor.forClass(RequirementFulfillmentMap.class);
        then(fulfillmentMapRepository).should().save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("TC-COMP-013 설계저장_매트릭스에없는ID_전체거부")
    void 설계저장_매트릭스에없는ID_전체거부() {
        givenMatrix(req1, req2);

        assertThatThrownBy(() -> tool.saveProposalStructure(structureArgs(List.of("REQ-001", "REQ-099"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("REQ-099");
        then(proposalService).should(never()).saveStructure(any(), any());
    }

    @Test
    @DisplayName("TC-COMP-014 설계저장_안걸린대상_응답에")
    void 설계저장_안걸린대상_응답에() throws Exception {
        given(requirementRepository.findByOpportunityIdAndReqIdIsNotNullOrderBySortOrderAsc(f.opportunityId()))
                .willReturn(List.of(req1, req2));
        givenSavedStructure(f.section("Quality", List.of("REQ-001")));

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(structureArgs(List.of("REQ-001"))));

        assertThat(result.get("unassignedReqIds").toString()).isEqualTo("[\"REQ-002\"]");
    }

    @Test
    @DisplayName("TC-COMP-015 설계저장_매트릭스없는공고_검사안함")
    void 설계저장_매트릭스없는공고_검사안함() throws Exception {
        given(requirementRepository.findByOpportunityIdAndReqIdIsNotNullOrderBySortOrderAsc(f.opportunityId()))
                .willReturn(List.of());
        givenSavedStructure(f.section("Quality", List.of("L.4.1")));

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(structureArgs(List.of("L.4.1"))));

        assertThat(result.get("unassignedReqIds").size()).isZero();
    }

    @Test
    @DisplayName("TC-COMP-016 절정보_대응REQ_원문같이")
    void 절정보_대응REQ_원문같이() throws Exception {
        givenMatrix(req1, req2);
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        givenSection(section);
        given(bidDocumentService.findById(f.document.getId())).willReturn(f.document);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);

        JsonNode requirements = objectMapper.readTree(tool.getSectionContext(Map.of("sectionId", section.getId().toString())))
                .get("requirements");

        assertThat(List.<Object>of(requirements.size(), requirements.get(0).get("reqId").asText(), requirements.get(0).get("text").asText(),
                requirements.get(0).get("translation").asText(), requirements.get(0).get("verb").asText(),
                requirements.get(0).get("level").asText()))
                .containsExactly(1, "REQ-001", ComplianceFixture.QC, "번역 REQ-001", "describe", "SHALL");
    }

    @Test
    @DisplayName("TC-COMP-017 검증저장_답함_제안서절충족")
    void 검증저장_답함_제안서절충족() {
        givenMatrix(req1, req2);
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        givenSection(section);
        given(fulfillmentMapRepository.findByBidRequestIdAndRequirementItemId(f.bidRequest.getId(), req1.getId()))
                .willReturn(Optional.empty());

        tool.saveVerificationResult(verifyArgs(section, Map.of("reqId", "REQ-001", "answered", true,
                "evidenceQuote", "Our quality control plan")));

        RequirementFulfillmentMap map = savedMap();
        assertThat(List.<Object>of(map.getFulfillmentType(), map.getStatus(), map.getDocument().getId(), map.getDocumentSectionPath()))
                .containsExactly(FulfillmentType.DOCUMENT_SECTION, FulfillmentStatus.FULFILLED, f.document.getId(),
                        section.getId().toString());
    }

    @Test
    @DisplayName("TC-COMP-018 검증저장_답안함_다른절충족매핑_안바꿈")
    void 검증저장_답안함_다른절충족매핑_안바꿈() {
        givenMatrix(req1, req2);
        ProposalSection sectionB = f.section("Staffing", List.of("REQ-001"));
        givenSection(sectionB);
        String sectionA = UUID.randomUUID().toString();
        RequirementFulfillmentMap existing = RequirementFulfillmentMap.builder().bidRequest(f.bidRequest).requirementItem(req1)
                .fulfillmentType(FulfillmentType.DOCUMENT_SECTION).document(f.document).documentSectionPath(sectionA)
                .status(FulfillmentStatus.FULFILLED).build();
        given(fulfillmentMapRepository.findByBidRequestIdAndRequirementItemId(f.bidRequest.getId(), req1.getId()))
                .willReturn(Optional.of(existing));

        tool.saveVerificationResult(verifyArgs(sectionB, Map.of("reqId", "REQ-001", "answered", false, "reason", "not covered")));

        assertThat(List.of(existing.getDocumentSectionPath(), existing.getStatus().name())).containsExactly(sectionA, "FULFILLED");
    }

    @Test
    @DisplayName("TC-COMP-019 검증저장_답안함_매핑없음_누락")
    void 검증저장_답안함_매핑없음_누락() {
        givenMatrix(req1, req2);
        ProposalSection section = f.section("Past Performance", List.of("REQ-002"));
        givenSection(section);
        given(fulfillmentMapRepository.findByBidRequestIdAndRequirementItemId(f.bidRequest.getId(), req2.getId()))
                .willReturn(Optional.empty());

        tool.saveVerificationResult(verifyArgs(section, Map.of("reqId", "REQ-002", "answered", false, "reason", "no references")));

        RequirementFulfillmentMap map = savedMap();
        assertThat(List.<Object>of(map.getFulfillmentType(), map.getStatus(), map.getDocumentSectionPath()))
                .containsExactly(FulfillmentType.DOCUMENT_SECTION, FulfillmentStatus.MISSING, section.getId().toString());
    }

    @Test
    @DisplayName("TC-COMP-020 검증저장_대응아닌번호_버림")
    void 검증저장_대응아닌번호_버림() {
        OpportunityRequirementItem req3 = f.shallPlatform("REQ-003", "The offeror shall demonstrate key personnel.");
        givenMatrix(req1, req2, req3);
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        givenSection(section);

        tool.saveVerificationResult(verifyArgs(section, Map.of("reqId", "REQ-003", "answered", true, "evidenceQuote", "x")));

        then(fulfillmentMapRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("TC-DOC-233 설계저장_읽음아닌근거_전체거부(도구)")
    void 설계저장_읽음아닌근거_전체거부() {
        given(requirementRepository.findByOpportunityIdAndReqIdIsNotNullOrderBySortOrderAsc(f.opportunityId()))
                .willReturn(List.of());
        String failedId = UUID.randomUUID().toString();
        willThrow(new IllegalArgumentException("unknownReadingIds: [" + failedId + "]"))
                .given(documentReadingService).requireReadableSources(f.bidRequest.getId(), List.of(failedId));
        Map<String, Object> args = Map.of("documentId", f.document.getId().toString(), "chapters", List.of(Map.of(
                "factorLabel", "1", "factorTitle", "Technical",
                "sections", List.of(Map.of("title", "Quality", "requirementRefs", List.of(),
                        "sourceReadingIds", List.of(failedId))))));

        assertThatThrownBy(() -> tool.saveProposalStructure(args)).isInstanceOf(IllegalArgumentException.class);
        then(proposalService).should(never()).saveStructure(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-236 검증입력_근거서류같이")
    void 검증입력_근거서류같이() throws Exception {
        String readingId = UUID.randomUUID().toString();
        ProposalSection section = TestHelper.withId(ProposalSection.builder().chapterId(f.chapter.getId())
                .title("Quality").requirementRefs(List.of()).sourceReadingIds(List.of(readingId)).build());
        givenSection(section);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        given(documentReadingService.sourceDocuments(f.bidRequest.getId(), List.of(readingId))).willReturn(List.of(Map.of(
                "readingId", readingId, "fileName", "a.pdf", "facts", List.of(Map.of("key", "상호", "value", "우진", "page", "1")))));
        Map<String, Object> args = Map.of("sectionId", section.getId().toString());

        JsonNode context = objectMapper.readTree(tool.getSectionContext(args)).get("sourceDocuments");
        JsonNode verify = objectMapper.readTree(tool.getSectionVerifyInput(args)).get("sourceDocuments");

        assertThat(List.<Object>of(context.size(), verify)).containsExactly(1, context);
    }

    @Test
    @DisplayName("IT-10-151 1 TC-DOC-598 절작성검증입력_다른읽은고객서류_clientDocuments")
    void 절작성검증입력_다른읽은고객서류_clientDocuments() throws Exception {
        String r1 = UUID.randomUUID().toString();
        String r2 = UUID.randomUUID().toString();
        ProposalSection section = TestHelper.withId(ProposalSection.builder().chapterId(f.chapter.getId())
                .title("Price").requirementRefs(List.of()).sourceReadingIds(List.of(r1)).build());
        givenSection(section);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        given(documentReadingService.sourceDocuments(f.bidRequest.getId(), List.of(r1))).willReturn(List.of(Map.of(
                "readingId", r1, "fileName", "a.pdf", "facts", List.of(Map.of("key", "상호", "value", "우진", "page", "1")))));
        given(documentReadingService.otherClientDocuments(f.bidRequest.getId(), List.of(r1))).willReturn(List.of(Map.of(
                "readingId", r2, "fileName", "b.pdf", "facts", List.of(Map.of("key", "허용 보관량", "value", "15톤", "page", "1")))));
        Map<String, Object> args = Map.of("sectionId", section.getId().toString());

        JsonNode context = objectMapper.readTree(tool.getSectionContext(args));
        JsonNode verify = objectMapper.readTree(tool.getSectionVerifyInput(args));

        for (JsonNode input : List.of(context, verify)) {
            assertThat(input.get("clientDocuments")).hasSize(1);
            assertThat(input.get("clientDocuments").get(0).get("readingId").asText()).isEqualTo(r2);
            assertThat(input.get("clientDocuments").get(0).get("facts").get(0).get("value").asText()).isEqualTo("15톤");
            assertThat(input.get("sourceDocuments")).hasSize(1);
            assertThat(input.get("sourceDocuments").get(0).get("readingId").asText()).isEqualTo(r1);
        }
    }

    @Test
    @DisplayName("TC-DOC-478 검증입력_붙임과쪽사실")
    void 검증입력_붙임과쪽사실() throws Exception {
        UUID clientDocumentId = UUID.randomUUID();
        ProposalSection section = TestHelper.withId(ProposalSection.builder().chapterId(f.chapter.getId())
                .title("Registration").requirementRefs(List.of()).sourceReadingIds(List.of("R-1")).build());
        givenSection(section);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        given(proposalService.getBlocks(section.getId())).willReturn(List.of(ProposalBlock.builder()
                .blockType(com.biddingagency.domain.proposal.entity.BlockType.EVIDENCE)
                .sourceEvidence(Map.of("reqId", "REQ-1", "equivalenceReason", "same registry",
                        "attachments", List.of(Map.of("readingId", "R-1", "clientDocumentId", clientDocumentId.toString(),
                                "fileName", "reg.pdf", "pageFrom", 2, "pageTo", 3))))
                .build()));
        given(documentReadingService.evidenceFiles(f.bidRequest.getId(), List.of("R-1"))).willReturn(Map.of("R-1",
                new DocumentReadingService.EvidenceFile("R-1", clientDocumentId, "reg.pdf", "application/pdf", "bid/reg.pdf",
                        List.of(Map.of("key", "등록번호", "value", "2024-1", "page", "2"),
                                Map.of("key", "대표", "value", "김", "page", "5")))));

        JsonNode attachments = objectMapper.readTree(tool.getSectionVerifyInput(
                Map.of("sectionId", section.getId().toString()))).get("attachments");

        assertThat(objectMapper.convertValue(attachments, List.class)).isEqualTo(List.of(Map.of(
                "reqId", "REQ-1", "fileName", "reg.pdf", "pageFrom", 2, "pageTo", 3, "equivalenceReason", "same registry",
                "facts", List.of(Map.of("key", "등록번호", "value", "2024-1", "page", "2")))));
    }

    private BidDocument coverLetter() {
        BidDocument cover = TestHelper.withId(BidDocument.builder()
                .bidRequest(f.bidRequest).documentType(DocumentType.COVER_LETTER).build());
        lenient().when(documentRepository.findById(cover.getId())).thenReturn(Optional.of(cover));
        lenient().when(bidDocumentService.findById(cover.getId())).thenReturn(cover);
        return cover;
    }

    private JsonNode designInput(BidDocument document) throws Exception {
        return designInput(document, null);
    }

    private JsonNode designInput(BidDocument document, String factsJson) throws Exception {
        Notice notice = Notice.builder().opportunity(f.opportunity)
                .generationStatus(NoticeGenerationStatus.COMPLETED)
                .factorTreeJsonRaw("{\"factors\":[{\"label\":\"1\",\"title\":\"Technical\"}]}")
                .priceItemsJsonRaw("{\"items\":[]}")
                .extractedFactsJsonRaw(factsJson)
                .build();
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        given(noticeRepository.findBidNotice(f.opportunityId())).willReturn(Optional.of(notice));
        lenient().when(requirementRepository.findByOpportunityIdAndReqIdIsNotNullOrderBySortOrderAsc(f.opportunityId()))
                .thenReturn(List.of(req1, req2));
        return objectMapper.readTree(tool.getProposalDesignInput(Map.of("documentId", document.getId().toString())));
    }

    @Test
    @DisplayName("TC-DOC-288 커버레터_설계입력_평가항목과매트릭스없음")
    void 커버레터_설계입력_평가항목과매트릭스없음() throws Exception {
        JsonNode input = designInput(coverLetter());

        assertThat(List.<Object>of(input.get("evaluatedDocument").asBoolean(), input.get("factorTree").isNull(),
                input.get("priceItems").isNull(), input.get("complianceMatrix").size()))
                .containsExactly(false, true, true, 0);
    }

    @Test
    @DisplayName("TC-DOC-289 기술제안서_설계입력_평가항목과매트릭스있음")
    void 기술제안서_설계입력_평가항목과매트릭스있음() throws Exception {
        JsonNode input = designInput(f.document);

        assertThat(List.<Object>of(input.get("evaluatedDocument").asBoolean(), input.get("factorTree").isNull(),
                input.get("complianceMatrix").size()))
                .containsExactly(true, false, 2);
    }

    @Test
    @DisplayName("TC-COMP-028 커버레터_설계저장_대응REQ있으면_전체거부")
    void 커버레터_설계저장_대응REQ있으면_전체거부() {
        BidDocument cover = coverLetter();
        lenient().when(requirementRepository.findByOpportunityIdAndReqIdIsNotNullOrderBySortOrderAsc(f.opportunityId()))
                .thenReturn(List.of(req1, req2));
        Map<String, Object> args = Map.of("documentId", cover.getId().toString(), "chapters", List.of(Map.of(
                "factorLabel", "1", "factorTitle", "Cover Letter",
                "sections", List.of(Map.of("title", "Cover Letter", "requirementRefs", List.of("REQ-001"))))));

        assertThatThrownBy(() -> tool.saveProposalStructure(args))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("평가받지 않는 문서")
                .hasMessageContaining("REQ-001");
        then(proposalService).should(never()).saveStructure(any(), any());
    }

    @Test
    @DisplayName("TC-COMP-029 커버레터_설계저장_REQ없음_저장되고미배정빈배열")
    void 커버레터_설계저장_REQ없음_저장되고미배정빈배열() throws Exception {
        BidDocument cover = coverLetter();
        lenient().when(requirementRepository.findByOpportunityIdAndReqIdIsNotNullOrderBySortOrderAsc(f.opportunityId()))
                .thenReturn(List.of(req1, req2));
        given(proposalService.saveStructure(any(), any())).willReturn(List.of(f.chapter));
        given(proposalService.getSections(f.chapter.getId())).willReturn(List.of(f.section("Cover Letter", List.of())));
        Map<String, Object> args = Map.of("documentId", cover.getId().toString(), "chapters", List.of(Map.of(
                "factorLabel", "1", "factorTitle", "Cover Letter",
                "sections", List.of(Map.of("title", "Cover Letter", "requirementRefs", List.of())))));

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(args));

        assertThat(result.get("unassignedReqIds").size()).isZero();
    }

    private BidDocument documentOf(DocumentType type) {
        BidDocument document = f.document(type);
        lenient().when(documentRepository.findById(document.getId())).thenReturn(Optional.of(document));
        lenient().when(bidDocumentService.findById(document.getId())).thenReturn(document);
        return document;
    }

    /** F1 줄 10, F2 줄 3, 평가 항목 없는 줄 2 */
    private void givenComposedNotice(String factorTreeJson) {
        givenComposedNotice(f.notice(factorTreeJson));
    }

    private void givenComposedNotice(Notice notice, OpportunityRequirementItem... extraLines) {
        List<OpportunityRequirementItem> lines = new ArrayList<>();
        for (int i = 1; i <= 15; i++) {
            lines.add(f.shallPlatformOf(String.format("REQ-%03d", i), i <= 10 ? "F1" : i <= 13 ? "F2" : null));
        }
        lines.addAll(List.of(extraLines));
        lenient().when(requirementRepository.findByOpportunityIdAndReqIdIsNotNullOrderBySortOrderAsc(f.opportunityId()))
                .thenReturn(lines);
        lenient().when(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).thenReturn(f.bidRequest);
        lenient().when(noticeRepository.findBidNotice(f.opportunityId())).thenReturn(Optional.of(notice));
    }

    /** 기본 15줄에 정부 양식 줄 REQ-016(평가 항목 없음), REQ-017(F1)을 더한 공고. 공고 매트릭스에도 양식 줄이 있어 구성에 정부 양식 문서가 든다 */
    private void givenFormsNotice() {
        Notice notice = Notice.builder().opportunity(f.opportunity).generationStatus(NoticeGenerationStatus.COMPLETED)
                .factorTreeJsonRaw(ComplianceFixture.COMPOSED_TREE).priceItemsJsonRaw("{\"items\":[{\"clin\":\"0001\"}]}")
                .complianceMatrixJsonRaw("{\"lines\":[{\"reqId\":\"REQ-016\",\"fulfillmentParty\":\"SYSTEM_FORM\"}]}")
                .build();
        givenComposedNotice(notice, formLine("REQ-016", null), formLine("REQ-017", "F1"));
    }

    private OpportunityRequirementItem formLine(String reqId, String factorId) {
        OpportunityRequirementItem item = f.line(reqId, RequirementLevel.SHALL, FulfillmentParty.SYSTEM_FORM,
                "The offeror shall complete 52.204-24 for " + reqId + ".");
        item.getRequirementJson().put(RequirementSyncService.KEY_FACTOR_ID, factorId);
        return item;
    }

    private static final List<String> TECHNICAL_OWN = List.of("REQ-001", "REQ-002", "REQ-003", "REQ-004", "REQ-005",
            "REQ-006", "REQ-007", "REQ-008", "REQ-009", "REQ-010", "REQ-014", "REQ-015");

    private JsonNode composedInput(BidDocument document) throws Exception {
        return objectMapper.readTree(tool.getProposalDesignInput(Map.of("documentId", document.getId().toString())));
    }

    private static List<String> texts(JsonNode array, String field) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.get(field).isNull() ? null : node.get(field).asText()));
        return values;
    }

    @Test
    @DisplayName("TC-DOC-298 과거실적_설계입력_자기평가항목과줄만")
    void 과거실적_설계입력_자기평가항목과줄만() throws Exception {
        givenComposedNotice(ComplianceFixture.COMPOSED_TREE);

        JsonNode input = composedInput(documentOf(DocumentType.PAST_PERFORMANCE));

        assertThat(List.<Object>of(texts(input.get("factorTree").get("factors"), "factorId"),
                texts(input.get("complianceMatrix"), "reqId")))
                .containsExactly(List.of("F2"), List.of("REQ-011", "REQ-012", "REQ-013"));
    }

    @Test
    @DisplayName("TC-DOC-299 기술제안서_설계입력_평가항목없는줄까지받음")
    void 기술제안서_설계입력_평가항목없는줄까지받음() throws Exception {
        givenComposedNotice(ComplianceFixture.COMPOSED_TREE);

        JsonNode input = composedInput(f.document);

        assertThat(List.<Object>of(texts(input.get("factorTree").get("factors"), "factorId"), input.get("complianceMatrix").size()))
                .containsExactly(List.of("F1"), 12);
    }

    @Test
    @DisplayName("TC-DOC-300 가격항목_가격요약있으면_가격요약만")
    void 가격항목_가격요약있으면_가격요약만() throws Exception {
        givenComposedNotice(ComplianceFixture.COMPOSED_TREE);

        JsonNode pricing = composedInput(documentOf(DocumentType.PRICING_SUMMARY));
        JsonNode technical = composedInput(f.document);

        assertThat(List.of(pricing.get("priceItems").isNull(), technical.get("priceItems").isNull())).containsExactly(false, true);
    }

    @Test
    @DisplayName("TC-DOC-301 가격항목_가격요약없으면_첫평가문서")
    void 가격항목_가격요약없으면_첫평가문서() throws Exception {
        givenComposedNotice("{\"coverLetterRequired\":false,\"factors\":[{\"factorId\":\"F1\",\"documentType\":\"TECHNICAL_PROPOSAL\"}]}");

        JsonNode technical = composedInput(f.document);

        assertThat(technical.get("priceItems").isNull()).isFalse();
    }

    @Test
    @DisplayName("TC-COMP-032 과거실적_설계저장_남의줄REQ있으면_전체거부")
    void 과거실적_설계저장_남의줄REQ있으면_전체거부() {
        givenComposedNotice(ComplianceFixture.COMPOSED_TREE);
        BidDocument pastPerformance = documentOf(DocumentType.PAST_PERFORMANCE);
        Map<String, Object> args = Map.of("documentId", pastPerformance.getId().toString(), "chapters", List.of(Map.of(
                "factorLabel", "B", "factorTitle", "FACTOR B. PAST PERFORMANCE",
                "sections", List.of(Map.of("title", "Past Performance", "requirementRefs", List.of("REQ-011", "REQ-001"))))));

        assertThatThrownBy(() -> tool.saveProposalStructure(args))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("REQ-001")
                .hasMessageNotContaining("REQ-011");
        then(proposalService).should(never()).saveStructure(any(), any());
    }

    @Test
    @DisplayName("TC-COMP-033 과거실적_미배정_자기줄로만셈")
    void 과거실적_미배정_자기줄로만셈() throws Exception {
        givenComposedNotice(ComplianceFixture.COMPOSED_TREE);
        BidDocument pastPerformance = documentOf(DocumentType.PAST_PERFORMANCE);
        List<String> own = List.of("REQ-011", "REQ-012", "REQ-013");
        ProposalSection section = f.section("Past Performance", own);
        given(proposalService.saveStructure(any(), any())).willReturn(List.of(f.chapter));
        given(proposalService.getSections(f.chapter.getId())).willReturn(List.of(section));
        given(proposalService.getAllSections(pastPerformance.getId())).willReturn(List.of(section));
        Map<String, Object> args = Map.of("documentId", pastPerformance.getId().toString(), "chapters", List.of(Map.of(
                "factorLabel", "B", "factorTitle", "FACTOR B. PAST PERFORMANCE",
                "sections", List.of(Map.of("title", "Past Performance", "requirementRefs", own)))));

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(args));

        assertThat(result.get("unassignedReqIds").size()).isZero();
    }

    @Test
    @DisplayName("TC-DOC-590 평가받는문서설계입력_양식줄뺌")
    void 평가받는문서설계입력_양식줄뺌() throws Exception {
        givenFormsNotice();

        JsonNode input = composedInput(f.document);

        assertThat(texts(input.get("complianceMatrix"), "reqId")).isEqualTo(TECHNICAL_OWN);
    }

    @Test
    @DisplayName("TC-DOC-591 평가받는문서_양식줄걸면거부_걸리지않은줄에안셈")
    void 평가받는문서_양식줄걸면거부_걸리지않은줄에안셈() throws Exception {
        givenFormsNotice();
        Map<String, Object> withForm = structureArgs(List.of("REQ-001", "REQ-016"));

        assertThatThrownBy(() -> tool.saveProposalStructure(withForm))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("이 문서(TECHNICAL_PROPOSAL)가 받지 않는 REQ ID: REQ-016.");
        then(proposalService).should(never()).saveStructure(any(), any());

        givenSavedStructure(f.section("Quality", TECHNICAL_OWN));
        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(structureArgs(TECHNICAL_OWN)));

        assertThat(result.get("unassignedReqIds").size()).isZero();
    }

    private static final String FACTS ="[{\"key\":\"Location\",\"value\":\"Camp Casey\"},"
            + "{\"key\":\"Area\",\"value\":\"843.50 Acre\"},{\"key\":\"Period\",\"value\":\"Base + 4 Option Years\"}]";

    private void givenGroundsNotice(String factorTreeJson) {
        Notice notice = Notice.builder().opportunity(f.opportunity).generationStatus(NoticeGenerationStatus.COMPLETED)
                .factorTreeJsonRaw(factorTreeJson).extractedFactsJsonRaw(FACTS)
                .priceItemsJsonRaw("{\"items\":[{\"clin\":\"0001AA\",\"quantity\":843.5,\"unit\":\"Acre\"}]}").build();
        lenient().when(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).thenReturn(f.bidRequest);
        lenient().when(noticeRepository.findBidNotice(f.opportunityId())).thenReturn(Optional.of(notice));
    }

    private ProposalSection sectionOf(BidDocument document) {
        ProposalChapter chapter = TestHelper.withId(ProposalChapter.builder()
                .documentId(document.getId()).factorLabel("1").factorTitle("Technical").build());
        ProposalSection section = TestHelper.withId(ProposalSection.builder()
                .chapterId(chapter.getId()).title("Approach").requirementRefs(List.of()).build());
        given(proposalService.getSection(section.getId())).willReturn(section);
        given(proposalService.getChapter(chapter.getId())).willReturn(chapter);
        return section;
    }

    @Test
    @DisplayName("TC-DOC-303 절작성입력_공고사실과회사칸_실림")
    void 절작성입력_공고사실과회사칸_실림() throws Exception {
        givenGroundsNotice(ComplianceFixture.COMPOSED_TREE);
        ProposalSection section = sectionOf(f.document);

        JsonNode context = objectMapper.readTree(tool.getSectionContext(Map.of("sectionId", section.getId().toString())));

        assertThat(List.<Object>of(context.get("noticeFacts").size(), context.get("company").get("companyName").asText(),
                context.get("company").get("uei").asText(), context.get("company").get("cageCode").asText()))
                .containsExactly(3, "Woojin E&C", "XBY4J73A66M4", "438PF");
    }

    @Test
    @DisplayName("TC-DOC-304 절작성입력_가격항목_가격받는문서절만")
    void 절작성입력_가격항목_가격받는문서절만() throws Exception {
        givenGroundsNotice("{\"coverLetterRequired\":false,\"factors\":["
                + "{\"factorId\":\"F1\",\"documentType\":\"TECHNICAL_PROPOSAL\"},"
                + "{\"factorId\":\"F3\",\"documentType\":\"PRICING_SUMMARY\"}]}");
        ProposalSection pricing = sectionOf(documentOf(DocumentType.PRICING_SUMMARY));
        ProposalSection technical = sectionOf(f.document);

        JsonNode pricingItems = objectMapper.readTree(tool.getSectionContext(Map.of("sectionId", pricing.getId().toString())))
                .get("priceItems");
        JsonNode technicalItems = objectMapper.readTree(tool.getSectionContext(Map.of("sectionId", technical.getId().toString())))
                .get("priceItems");

        assertThat(List.<Object>of(pricingItems.get("items").get(0).get("clin").asText(), technicalItems.isNull()))
                .containsExactly("0001AA", true);
    }

    @Test
    @DisplayName("TC-DOC-305 절검증입력_공고사실가격항목회사칸_실림")
    void 절검증입력_공고사실가격항목회사칸_실림() throws Exception {
        givenGroundsNotice("{\"coverLetterRequired\":false,\"factors\":[{\"factorId\":\"F1\",\"documentType\":\"TECHNICAL_PROPOSAL\"}]}");
        ProposalSection section = sectionOf(f.document);
        Map<String, Object> args = Map.of("sectionId", section.getId().toString());

        JsonNode context = objectMapper.readTree(tool.getSectionContext(args));
        JsonNode verify = objectMapper.readTree(tool.getSectionVerifyInput(args));

        assertThat(List.of(verify.get("noticeFacts"), verify.get("priceItems"), verify.get("company")))
                .containsExactly(context.get("noticeFacts"), context.get("priceItems"), context.get("company"));
    }

    @Test
    @DisplayName("TC-DOC-309 정부양식설계입력_양식요구와회사칸_평가항목없음")
    void 정부양식설계입력_양식요구와회사칸_평가항목없음() throws Exception {
        givenGroundsNotice(ComplianceFixture.COMPOSED_TREE);
        OpportunityRequirementItem formDocument = TestHelper.withId(OpportunityRequirementItem.builder()
                .opportunity(f.opportunity).category(RequirementCategory.SUBMISSION).title("52.212-3 Representations")
                .description("Complete the offeror representations.")
                .requirementJson(new HashMap<>(Map.of(RequirementSyncService.KEY_FULFILLMENT_PARTY, "SYSTEM_FORM")))
                .build());
        OpportunityRequirementItem formLine = f.line("REQ-050", RequirementLevel.SHALL, FulfillmentParty.SYSTEM_FORM,
                "The offeror shall complete 52.204-24.");
        OpportunityRequirementItem upload = f.line("REQ-051", RequirementLevel.SHALL, FulfillmentParty.CLIENT_UPLOAD,
                "The offeror shall provide a business license.");
        lenient().when(requirementRepository.findByOpportunityIdOrderBySortOrderAsc(f.opportunityId()))
                .thenReturn(List.of(formDocument, formLine, upload));

        JsonNode input = composedInput(documentOf(DocumentType.GOVERNMENT_FORMS));

        assertThat(List.<Object>of(texts(input.get("formRequirements"), "reqId"), input.get("company").get("companyName").asText(),
                input.get("evaluatedDocument").asBoolean(), input.get("factorTree").isNull(), input.get("complianceMatrix").size()))
                .containsExactly(Arrays.asList(null, "REQ-050"), "Woojin E&C", false, true, 0);
    }
    @Test
    @org.junit.jupiter.api.DisplayName("TC-DOC-313 절작성입력_결정조건_목록으로실림")
    void 결정조건_두입력에_실림() throws Exception {
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        givenMatrix(req1);
        given(proposalService.getSection(section.getId())).willReturn(section);
        given(proposalService.getChapter(f.chapter.getId())).willReturn(f.chapter);
        given(proposalService.getBlocks(section.getId())).willReturn(List.of());
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        given(bidAnalysisService.decisionConditions(f.bidRequest.getId())).willReturn(
                new com.biddingagency.domain.analysis.service.BidAnalysisService.DecisionConditions(UUID.randomUUID(), List.of("a", "b")));
        Map<String, Object> args = Map.of("sectionId", section.getId().toString());

        org.assertj.core.api.Assertions.assertThat(List.of(
                objectMapper.readTree(tool.getSectionContext(args)).get("decisionConditions").size(),
                objectMapper.readTree(tool.getSectionVerifyInput(args)).get("decisionConditions").size()))
                .containsExactly(2, 2);
    }

    @Test
    @org.junit.jupiter.api.DisplayName("TC-DOC-314 절작성입력_입찰분석없음_빈목록")
    void 입찰분석없음_빈목록() throws Exception {
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        givenMatrix(req1);
        given(proposalService.getSection(section.getId())).willReturn(section);
        given(proposalService.getChapter(f.chapter.getId())).willReturn(f.chapter);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);

        org.assertj.core.api.Assertions.assertThat(objectMapper.readTree(
                tool.getSectionContext(Map.of("sectionId", section.getId().toString()))).get("decisionConditions").size())
                .isZero();
    }

    @Test
    @org.junit.jupiter.api.DisplayName("IT-10-146 1,2 TC-DOC-587 절작성입력과검증입력_고객확인실음")
    void 절작성입력과검증입력_고객확인실음() throws Exception {
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        givenMatrix(req1);
        given(proposalService.getSection(section.getId())).willReturn(section);
        given(proposalService.getChapter(f.chapter.getId())).willReturn(f.chapter);
        given(proposalService.getBlocks(section.getId())).willReturn(List.of());
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        given(bidAnalysisService.decisionConditions(f.bidRequest.getId())).willReturn(
                new com.biddingagency.domain.analysis.service.BidAnalysisService.DecisionConditions(UUID.randomUUID(), List.of("보증 확보", "인력 확보")));
        java.time.LocalDateTime at = java.time.LocalDateTime.of(2026, 11, 22, 10, 0);
        given(winStrategyService.confirmedConditions(f.bidRequest.getId())).willReturn(List.of(
                new com.biddingagency.domain.strategy.service.WinStrategyService.ConfirmedCondition(
                        "보증 확보", com.biddingagency.domain.strategy.entity.ConfirmationResult.MET,
                        "고객이 이행보증서 발급을 확인함", UUID.randomUUID(), at)));
        Map<String, Object> args = Map.of("sectionId", section.getId().toString());

        com.fasterxml.jackson.databind.JsonNode context = objectMapper.readTree(tool.getSectionContext(args));
        com.fasterxml.jackson.databind.JsonNode verify = objectMapper.readTree(tool.getSectionVerifyInput(args));

        org.assertj.core.api.Assertions.assertThat(List.of(
                context.get("conditionConfirmations").toString(),
                verify.get("conditionConfirmations").toString(),
                context.get("decisionConditions").toString()))
                .containsExactly(
                        "[{\"condition\":\"보증 확보\",\"note\":\"고객이 이행보증서 발급을 확인함\",\"confirmedAt\":\"2026-11-22T10:00\"}]",
                        "[{\"condition\":\"보증 확보\",\"note\":\"고객이 이행보증서 발급을 확인함\",\"confirmedAt\":\"2026-11-22T10:00\"}]",
                        "[\"보증 확보\",\"인력 확보\"]");
    }

    // TC-DOC-745: 미충족 확인은 근거가 아니라 절 작성과 절 검증 입력에 싣지 않는다 (CR-221, BIZ-109)
    @Test
    @DisplayName("IT-10-227 1 TC-DOC-745 절작성입력_미충족확인_뺌")
    void 절작성입력_미충족확인_뺌() throws Exception {
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        givenMatrix(req1);
        given(proposalService.getSection(section.getId())).willReturn(section);
        given(proposalService.getChapter(f.chapter.getId())).willReturn(f.chapter);
        given(proposalService.getBlocks(section.getId())).willReturn(List.of());
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        given(bidAnalysisService.decisionConditions(f.bidRequest.getId())).willReturn(
                new com.biddingagency.domain.analysis.service.BidAnalysisService.DecisionConditions(UUID.randomUUID(), List.of("보증 확보", "등록증 보유")));
        java.time.LocalDateTime at = java.time.LocalDateTime.of(2026, 12, 5, 10, 0);
        given(winStrategyService.confirmedConditions(f.bidRequest.getId())).willReturn(List.of(
                new com.biddingagency.domain.strategy.service.WinStrategyService.ConfirmedCondition(
                        "보증 확보", com.biddingagency.domain.strategy.entity.ConfirmationResult.MET,
                        "고객이 이행보증서 발급을 확인함", UUID.randomUUID(), at),
                new com.biddingagency.domain.strategy.service.WinStrategyService.ConfirmedCondition(
                        "등록증 보유", com.biddingagency.domain.strategy.entity.ConfirmationResult.NOT_MET,
                        "당사는 이 등록증을 보유하고 있지 않습니다", UUID.randomUUID(), at)));
        Map<String, Object> args = Map.of("sectionId", section.getId().toString());

        com.fasterxml.jackson.databind.JsonNode context = objectMapper.readTree(tool.getSectionContext(args));
        com.fasterxml.jackson.databind.JsonNode verify = objectMapper.readTree(tool.getSectionVerifyInput(args));

        org.assertj.core.api.Assertions.assertThat(List.of(
                context.get("conditionConfirmations").toString(),
                verify.get("conditionConfirmations").toString()))
                .containsExactly(
                        "[{\"condition\":\"보증 확보\",\"note\":\"고객이 이행보증서 발급을 확인함\",\"confirmedAt\":\"2026-12-05T10:00\"}]",
                        "[{\"condition\":\"보증 확보\",\"note\":\"고객이 이행보증서 발급을 확인함\",\"confirmedAt\":\"2026-12-05T10:00\"}]");
    }

    // TC-DOC-357: 승인된 지금 수주 전략을 목차 설계 입력에 싣는다 (CR-171, BIZ-121)
    @Test
    @DisplayName("TC-DOC-357 목차설계입력_승인전략_winStrategy실림")
    void 목차설계입력_승인전략_winStrategy실림() throws Exception {
        Map<String, Object> approved = new java.util.LinkedHashMap<>();
        approved.put("method", "LPTA");
        approved.put("hotButtons", List.of(Map.of("id", "HB-1", "title", "적시 납품", "reqIds", List.of("REQ-001"))));
        given(winStrategyService.approvedForDesign(f.bidRequest.getId())).willReturn(approved);

        JsonNode input = designInput(f.document);

        assertThat(input.get("winStrategy").get("hotButtons")).isEqualTo(objectMapper.valueToTree(approved.get("hotButtons")));
    }

    // TC-DOC-358: 승인된 지금 전략이 없으면 winStrategy 는 null 이다 (CR-171, BIZ-121)
    @Test
    @DisplayName("TC-DOC-358 목차설계입력_미승인_null")
    void 목차설계입력_미승인_null() throws Exception {
        given(winStrategyService.approvedForDesign(f.bidRequest.getId())).willReturn(null);

        JsonNode input = designInput(f.document);

        assertThat(input.get("winStrategy").isNull()).isTrue();
    }

    // ─── CR-172 목차 전략표와 답의 형태 (BIZ-125, 126, 130, 131) ─────────

    private Map<String, Object> outlineArgs(List<String> refs, Map<String, Object> outline) {
        Map<String, Object> section = new java.util.LinkedHashMap<>();
        section.put("title", "Quality");
        section.put("requirementRefs", refs);
        section.put("outline", outline);
        return Map.of("documentId", f.document.getId().toString(), "chapters", List.of(Map.of(
                "factorLabel", "1", "factorTitle", "Technical", "sections", List.of(section))));
    }

    private ProposalSection outlinedSection(Map<String, Object> plan) {
        ProposalSection section = TestHelper.withId(ProposalSection.builder().chapterId(f.chapter.getId()).title("Quality")
                .requirementRefs(List.of("REQ-001")).outlineJson(Map.of("pages", 2, "hotButtonIds", List.of("HB-1"))).build());
        if (plan != null) section.savePlan(plan, java.time.LocalDateTime.now());
        return section;
    }

    private static Map<String, Object> planWith(String answerForm) {
        return Map.of("checklist", List.of(Map.of("reqId", "REQ-001", "answerForm", answerForm, "reason", "근거",
                "sourceRef", "L.4.2")), "topic", Map.of("sentence", "주제문"));
    }

    @Test
    @DisplayName("TC-DOC-396 목차저장_outline저장")
    @SuppressWarnings("unchecked")
    void 목차저장_outline저장() {
        givenMatrix(req1, req2);
        given(planningService.hotButtonIds(f.bidRequest.getId())).willReturn(List.of("HB-1"));
        givenSavedStructure(f.section("Quality", List.of("REQ-001")));
        Map<String, Object> outline = Map.of("pages", 2, "hotButtonIds", List.of("HB-1"), "evaluationItem", "Factor 1 Quality control");

        tool.saveProposalStructure(outlineArgs(List.of("REQ-001"), outline));

        ArgumentCaptor<List<ProposalService.ChapterInput>> captor = ArgumentCaptor.forClass(List.class);
        then(proposalService).should().saveStructure(eq(f.document.getId()), captor.capture());
        assertThat(captor.getValue().get(0).sections().get(0).outline()).isEqualTo(outline);
    }

    @Test
    @DisplayName("TC-DOC-397 목차저장_없는HotButton_전체거부_응답에그id")
    void 목차저장_없는HotButton_거부() {
        given(planningService.hotButtonIds(f.bidRequest.getId())).willReturn(List.of("HB-1"));

        assertThatThrownBy(() -> tool.saveProposalStructure(outlineArgs(List.of("REQ-001"),
                Map.of("pages", 2, "hotButtonIds", List.of("HB-1", "HB-9")))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HB-9");
        then(proposalService).should(never()).saveStructure(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-398 목차저장_배분페이지0_전체거부")
    void 목차저장_배분페이지0_거부() {
        assertThatThrownBy(() -> tool.saveProposalStructure(outlineArgs(List.of("REQ-001"),
                Map.of("pages", 0, "hotButtonIds", List.of()))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outline.pages");
        then(proposalService).should(never()).saveStructure(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-399 목차저장_걸리지않은줄_수준이행주체무관")
    void 목차저장_걸리지않은줄_수준이행주체무관() throws Exception {
        OpportunityRequirementItem should = f.line("REQ-002", RequirementLevel.SHOULD, FulfillmentParty.CLIENT_UPLOAD,
                "The offeror should provide a license copy.");
        givenMatrix(req1, should);
        givenSavedStructure(f.section("Quality", List.of()));

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(outlineArgs(List.of(), Map.of("pages", 1))));

        assertThat(result.get("unassignedReqIds").toString()).isEqualTo("[\"REQ-001\",\"REQ-002\"]");
    }

    @Test
    @DisplayName("TC-DOC-400 목차저장_배정안된HotButton_응답")
    void 목차저장_배정안된HotButton_응답() throws Exception {
        givenMatrix(req1, req2);
        given(planningService.hotButtonIds(f.bidRequest.getId())).willReturn(List.of("HB-1", "HB-2"));
        given(planningService.unassignedHotButtonIds(f.bidRequest.getId())).willReturn(List.of("HB-2"));
        givenSavedStructure(f.section("Quality", List.of("REQ-001")));

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(outlineArgs(List.of("REQ-001"),
                Map.of("pages", 2, "hotButtonIds", List.of("HB-1")))));

        assertThat(result.get("unassignedHotButtonIds").toString()).isEqualTo("[\"HB-2\"]");
    }

    @Test
    @DisplayName("TC-DOC-401 목차저장_기획중아님_거부")
    void 목차저장_기획중아님_거부() {
        willThrow(new IllegalArgumentException("입찰 건의 지금 기획 회차가 기획 중이 아닙니다. 저장하지 않았습니다"))
                .given(planningService).requireRunning(f.bidRequest.getId());

        assertThatThrownBy(() -> tool.saveProposalStructure(outlineArgs(List.of("REQ-001"), Map.of("pages", 2))))
                .isInstanceOf(IllegalArgumentException.class);
        then(proposalService).should(never()).saveStructure(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-419 절작성입력_목차전략표와기획서와답의형태")
    void 절작성입력_목차전략표와기획서와답의형태() throws Exception {
        givenMatrix(req1, req2);
        ProposalSection section = outlinedSection(planWith("EVIDENCE"));
        givenSection(section);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);

        JsonNode context = objectMapper.readTree(tool.getSectionContext(Map.of("sectionId", section.getId().toString())));

        assertThat(List.<Object>of(context.get("outline").get("pages").asInt(), context.get("plan").get("topic").get("sentence").asText(),
                context.get("requirements").get(0).get("answerForm").asText(),
                context.get("requirements").get(0).get("answerFormDefault").asText()))
                .containsExactly(2, "주제문", "EVIDENCE", "NARRATIVE");
    }

    @Test
    @DisplayName("TC-DOC-420 절작성입력_기획서없음_답의형태기본값")
    void 절작성입력_기획서없음_답의형태기본값() throws Exception {
        givenMatrix(req1, req2);
        ProposalSection section = outlinedSection(null);
        givenSection(section);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);

        JsonNode context = objectMapper.readTree(tool.getSectionContext(Map.of("sectionId", section.getId().toString())));

        assertThat(List.<Object>of(context.get("plan").isNull(), context.get("requirements").get(0).get("answerForm").asText()))
                .containsExactly(true, "NARRATIVE");
    }

    @Test
    @DisplayName("TC-DOC-424 절작성입력_요구줄_공고원문위치")
    void 절작성입력_요구줄_공고원문위치() throws Exception {
        req1.getRequirementJson().put(RequirementSyncService.KEY_CLAUSE, "52.212-3(k)(3)(i)");
        req1.getRequirementJson().put(RequirementSyncService.KEY_SOURCE_FILE, "attachments/Solicitation.pdf");
        req1.getRequirementJson().put(RequirementSyncService.KEY_PAGE, "69");
        givenMatrix(req1, req2);
        ProposalSection section = outlinedSection(null);
        givenSection(section);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);

        JsonNode line = objectMapper.readTree(tool.getSectionContext(Map.of("sectionId", section.getId().toString())))
                .get("requirements").get(0);

        assertThat(List.of(line.get("clause").asText(), line.get("sourceFile").asText(), line.get("page").asText()))
                .containsExactly("52.212-3(k)(3)(i)", "attachments/Solicitation.pdf", "69");
    }

    @Test
    @DisplayName("TC-DOC-421 검증결과_답하지않음줄_충족매핑제외")
    void 검증결과_답하지않음줄_충족매핑제외() {
        givenMatrix(req1, req2);
        ProposalSection section = outlinedSection(planWith("NOT_ANSWERED"));
        givenSection(section);

        tool.saveVerificationResult(verifyArgs(section, Map.of("reqId", "REQ-001", "answered", true, "evidenceQuote", "x")));

        then(fulfillmentMapRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("TC-DOC-422 설계입력_다시기획지시")
    void 설계입력_다시기획지시() throws Exception {
        given(planningService.currentInstruction(f.bidRequest.getId())).willReturn("기술 제안서 2장을 더 짧게");

        JsonNode input = designInput(f.document);

        assertThat(input.get("instruction").asText()).isEqualTo("기술 제안서 2장을 더 짧게");
    }

    // TC-DOC-430 ~ 435: 정부 양식 문서의 절은 양식 요구 줄만 걸고, 서버가 첨부에서 양식 원문을 뽑아 둔다 (CR-173, BIZ-102, BIZ-132, BIZ-133)
    private final OpportunityRequirementItem form50 = f.line("REQ-050", RequirementLevel.SHALL, FulfillmentParty.SYSTEM_FORM,
            "The offeror shall complete SF 1449.");
    private final OpportunityRequirementItem form52 = f.line("REQ-052", RequirementLevel.SHALL, FulfillmentParty.SYSTEM_FORM,
            "The offeror shall complete 52.204-24.");
    private final OpportunityRequirementItem upload51 = f.line("REQ-051", RequirementLevel.SHALL, FulfillmentParty.CLIENT_UPLOAD,
            "The offeror shall provide a business license.");

    private static Map<String, Object> formSection(String title, String reqId, Map<String, Object> formSource) {
        Map<String, Object> section = new HashMap<>();
        section.put("title", title);
        section.put("requirementRefs", List.of(reqId));
        if (formSource != null) section.put("formSource", formSource);
        return section;
    }

    private static Map<String, Object> structureOf(BidDocument document, List<Map<String, Object>> sections) {
        return Map.of("documentId", document.getId().toString(), "chapters", List.of(Map.of(
                "factorLabel", "1", "factorTitle", "Government Forms", "sections", sections)));
    }

    private void givenSavedSections(BidDocument document, List<ProposalSection> sections) {
        given(proposalService.saveStructure(any(), any())).willReturn(List.of(f.chapter));
        given(proposalService.getSections(f.chapter.getId())).willReturn(sections);
        lenient().when(proposalService.getAllSections(document.getId())).thenReturn(sections);
    }

    @SuppressWarnings("unchecked")
    private List<ProposalService.SectionInput> savedSectionInputs() {
        ArgumentCaptor<List<ProposalService.ChapterInput>> captor = ArgumentCaptor.forClass(List.class);
        then(proposalService).should().saveStructure(any(), captor.capture());
        return captor.getValue().get(0).sections();
    }

    @Test
    @DisplayName("TC-DOC-430 정부양식문서_시스템양식줄_저장")
    void 정부양식문서_시스템양식줄_저장() throws Exception {
        BidDocument forms = documentOf(DocumentType.GOVERNMENT_FORMS);
        givenMatrix(req1, form50, upload51, form52);
        givenSavedSections(forms, List.of(f.section("SF 1449", List.of("REQ-050"))));

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(
                structureOf(forms, List.of(formSection("SF 1449", "REQ-050", null)))));

        assertThat(texts(result.get("unassignedReqIds"))).containsExactly("REQ-052");
    }

    @Test
    @DisplayName("TC-DOC-431 정부양식문서_고객업로드줄_거부")
    void 정부양식문서_고객업로드줄_거부() {
        BidDocument forms = documentOf(DocumentType.GOVERNMENT_FORMS);
        givenMatrix(req1, form50, upload51, form52);

        assertThatThrownBy(() -> tool.saveProposalStructure(
                structureOf(forms, List.of(formSection("Business License", "REQ-051", null)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("REQ-051");
    }

    @Test
    @DisplayName("TC-DOC-432 커버레터문서_REQ_거부유지")
    void 커버레터문서_REQ_거부유지() {
        BidDocument cover = coverLetter();

        assertThatThrownBy(() -> tool.saveProposalStructure(
                structureOf(cover, List.of(formSection("Cover Letter", "REQ-050", null)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("평가받지 않는 문서");
    }

    @Test
    @DisplayName("TC-DOC-433 정부양식문서_양식원문사유_응답")
    void 정부양식문서_양식원문사유_응답() throws Exception {
        BidDocument forms = documentOf(DocumentType.GOVERNMENT_FORMS);
        givenMatrix(form50, form52);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        Map<String, Object> good = Map.of("sourceFile", "Attachment_1.pdf", "pageFrom", 1, "pageTo", 1);
        Map<String, Object> bad = Map.of("sourceFile", "Attachment_1.pdf", "pageFrom", 3, "pageTo", 1);
        given(formSourceService.extract(f.opportunityId(), good)).willReturn(new FormSourceService.Extracted(
                Map.of("sourceFile", "Attachment_1.pdf", "pageFrom", 1, "pageTo", 1, "text", "SF 1449 block 17a"), null));
        given(formSourceService.extract(f.opportunityId(), bad)).willReturn(new FormSourceService.Extracted(
                null, "쪽 범위가 맞지 않습니다: pageFrom 3, pageTo 1"));
        givenSavedSections(forms, List.of(f.section("SF 1449", List.of("REQ-050")), f.section("52.204-24", List.of("REQ-052"))));

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(structureOf(forms, List.of(
                formSection("SF 1449", "REQ-050", good), formSection("52.204-24", "REQ-052", bad)))));
        List<ProposalService.SectionInput> saved = savedSectionInputs();

        assertThat(List.<Object>of(saved.get(0).formSource() != null, saved.get(1).formSource() == null,
                result.get("formSourceErrors").get(0).get("title").asText(),
                result.get("formSourceErrors").get(0).get("reason").asText().contains("쪽 범위")))
                .containsExactly(true, true, "52.204-24", true);
    }

    @Test
    @DisplayName("TC-DOC-434 평가받는문서_formSource_버림")
    void 평가받는문서_formSource_버림() throws Exception {
        givenMatrix(req1);
        givenSavedSections(f.document, List.of(f.section("Quality", List.of("REQ-001"))));

        tool.saveProposalStructure(structureOf(f.document, List.of(formSection("Quality", "REQ-001",
                Map.of("sourceFile", "Attachment_1.pdf", "pageFrom", 1, "pageTo", 1)))));

        assertThat(savedSectionInputs().get(0).formSource()).isNull();
        then(formSourceService).should(never()).extract(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-435 절작성입력_양식원문")
    void 절작성입력_양식원문() throws Exception {
        lenient().when(requirementRepository.findByOpportunityIdAndReqIdIsNotNullOrderBySortOrderAsc(f.opportunityId()))
                .thenReturn(List.of(form50));
        ProposalSection section = TestHelper.withId(ProposalSection.builder().chapterId(f.chapter.getId()).title("SF 1449")
                .requirementRefs(List.of("REQ-050"))
                .formSourceJson(new HashMap<>(Map.of("sourceFile", "Attachment_1.pdf", "pageFrom", 1, "pageTo", 1,
                        "text", "SF 1449 block 17a")))
                .build());
        givenSection(section);
        lenient().when(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).thenReturn(f.bidRequest);

        JsonNode context = objectMapper.readTree(tool.getSectionContext(Map.of("sectionId", section.getId().toString())));

        assertThat(context.get("formSource").get("text").asText()).isEqualTo("SF 1449 block 17a");
    }

    @Test
    @DisplayName("TC-DOC-463 쪽글읽기도구_문서의공고첨부")
    void 쪽글읽기도구_문서의공고첨부() throws Exception {
        BidDocument forms = documentOf(DocumentType.GOVERNMENT_FORMS);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        Map<String, Object> args = Map.of("documentId", forms.getId().toString(), "sourceFile", "Attachment_1.pdf",
                "pageFrom", 2, "pageTo", 3);
        given(formSourceService.pages(f.opportunityId(), args)).willReturn(new FormSourceService.Pages("Attachment_1.pdf", 3,
                List.of(Map.of("page", 2, "text", "52.204-24"), Map.of("page", 3, "text", "52.204-26")), null));

        JsonNode result = objectMapper.readTree(tool.getFormPages(args));

        assertThat(List.<Object>of(result.get("sourceFile").asText(), result.get("totalPages").asInt(),
                result.get("pages").get(1).get("page").asInt(), result.get("pages").get(1).get("text").asText(), result.has("error")))
                .containsExactly("Attachment_1.pdf", 3, 3, "52.204-26", false);
    }

    private Map<String, Object> blockArgs(ProposalSection section, String text) {
        return Map.of("sectionId", section.getId().toString(), "blocks", List.of(Map.of("blockType", "PARAGRAPH",
                "contentJson", Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", text))))));
    }

    @Test
    @DisplayName("TC-DOC-500 블록저장_본문사유_거부")
    void 블록저장_본문사유_거부() throws Exception {
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        givenSection(section);

        JsonNode result = objectMapper.readTree(tool.saveSectionBlocks(blockArgs(section, "This answers REQ-001.")));

        assertThat(List.<Object>of(result.get("status").asText(), texts(result.get("reasons"))))
                .containsExactly("REJECTED", List.of("블록 1: REQ ID \"This answers REQ-001.\""));
        then(proposalService).should(never()).replaceBlocks(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-501 블록저장_영문본문_저장")
    void 블록저장_영문본문_저장() throws Exception {
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        givenSection(section);

        JsonNode result = objectMapper.readTree(tool.saveSectionBlocks(
                blockArgs(section, "We hold the Construction Business Registration (건설업 등록증).")));

        assertThat(result.get("status").asText()).isEqualTo("DRAFTED");
        then(proposalService).should().replaceBlocks(eq(section.getId()), any());
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    @Test
    @DisplayName("TC-DOC-539 절작성맥락_고칠것실림")
    void 절작성맥락_고칠것실림() throws Exception {
        givenMatrix(req1, req2);
        ProposalSection section = f.section("Quality", List.of("REQ-001"));
        section.setFixNotes(Map.of("source", "REVIEW", "reviewId", "r-1",
                "items", List.of(Map.of("type", "PROOF", "quotes", List.of("We deliver"),
                        "problem", "근거가 없습니다", "fixDirection", "붙임을 가리킵니다"))));
        givenSection(section);
        given(bidDocumentService.findById(f.document.getId())).willReturn(f.document);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);

        JsonNode fixNotes = objectMapper.readTree(tool.getSectionContext(Map.of("sectionId", section.getId().toString())))
                .get("fixNotes");

        assertThat(objectMapper.convertValue(fixNotes, Map.class)).isEqualTo(section.getFixNotesJson());
    }

    private static final String FORMAT_FACTS = "[{\"key\":\"제출서류-서식\","
            + "\"value\":\"Times New Roman 12pt, Letter (8.5x11), 1 inch margins\","
            + "\"sourceFile\":\"rfp.pdf\",\"sourceQuote\":\"Times New Roman 12pt, Letter (8.5x11), 1 inch margins\",\"page\":3}]";

    private void givenFormatNotice() {
        Notice notice = Notice.builder().opportunity(f.opportunity).generationStatus(NoticeGenerationStatus.COMPLETED)
                .extractedFactsJsonRaw(FORMAT_FACTS).build();
        lenient().when(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).thenReturn(f.bidRequest);
        lenient().when(noticeRepository.findBidNotice(f.opportunityId())).thenReturn(Optional.of(notice));
    }

    private Map<String, Object> twoSectionArgs(Map<String, Object> submissionFormat) {
        Map<String, Object> args = new HashMap<>(Map.of("documentId", f.document.getId().toString(),
                "chapters", List.of(Map.of("factorLabel", "1", "factorTitle", "Technical", "sections", List.of(
                        Map.of("title", "Quality", "requirementRefs", List.of("REQ-001")),
                        Map.of("title", "Plan", "requirementRefs", List.of("REQ-002")))))));
        if (submissionFormat != null) {
            args.put("submissionFormat", submissionFormat);
        }
        return args;
    }

    @Test
    @DisplayName("TC-DOC-554 서식검사_값하나버려도목차저장")
    @SuppressWarnings("unchecked")
    void 서식검사_값하나버려도목차저장() throws Exception {
        givenMatrix(req1, req2);
        givenFormatNotice();
        givenSavedStructure(f.section("Quality", List.of("REQ-001")));

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(twoSectionArgs(Map.of(
                "bodyFontPt", 11, "sources", Map.of("bodyFontPt", "제출서류-서식")))));

        ArgumentCaptor<List<ProposalService.ChapterInput>> chapters = ArgumentCaptor.forClass(List.class);
        then(proposalService).should().saveStructure(eq(f.document.getId()), chapters.capture());
        assertThat(List.<Object>of(chapters.getValue().size(), chapters.getValue().get(0).sections().size(),
                result.get("formatErrors").size(), result.get("submissionFormat").get("bodyFontPt").isNull()))
                .containsExactly(1, 2, 1, true);
    }

    @Test
    @DisplayName("TC-DOC-557 다시기획_서식덮어씀")
    void 다시기획_서식덮어씀() {
        givenMatrix(req1, req2);
        givenFormatNotice();
        givenSavedStructure(f.section("Quality", List.of("REQ-001")));
        f.document.replaceSubmissionFormat(Map.of("pageLimit", 20));

        tool.saveProposalStructure(twoSectionArgs(null));

        assertThat(f.document.getSubmissionFormatJson()).containsEntry("pageLimit", null);
    }

    @Test
    @DisplayName("TC-DOC-581 서식_JSON글로와도_객체로읽음")
    void 서식_JSON글로와도_객체로읽음() throws Exception {
        givenMatrix(req1, req2);
        Notice notice = Notice.builder().opportunity(f.opportunity).generationStatus(NoticeGenerationStatus.COMPLETED)
                .extractedFactsJsonRaw("[{\"key\":\"서식 규격\",\"value\":\"8.5x11 또는 A4, 여백 0.75인치, "
                        + "표준 서체(Arial/Calibri/Times New Roman) 11pt(표·차트 9pt 허용)\"},"
                        + "{\"key\":\"제출서류 구조\",\"value\":\"2개 PDF: File 1 비가격(요소 1~4, 최대 25쪽, "
                        + "표지·목차·OEM 수료증·PPQ 제외), File 2 가격·비즈니스(쪽수 제한 없음)\"}]").build();
        lenient().when(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).thenReturn(f.bidRequest);
        lenient().when(noticeRepository.findBidNotice(f.opportunityId())).thenReturn(Optional.of(notice));
        givenSavedStructure(f.section("Quality", List.of("REQ-001")));
        Map<String, Object> args = twoSectionArgs(null);
        args.put("submissionFormat", "{\"pageSize\":\"LETTER\",\"marginsInch\":0.75,\"bodyFontPt\":11,"
                + "\"tableFontMinPt\":9,\"pageLimit\":25,\"pageLimitExcludes\":[\"TITLE_PAGE\",\"CLIENT_ATTACHMENTS\"],"
                + "\"sources\":{\"pageSize\":\"서식 규격\",\"marginsInch\":\"서식 규격\",\"bodyFontPt\":\"서식 규격\","
                + "\"tableFontMinPt\":\"서식 규격\",\"pageLimit\":\"제출서류 구조\",\"pageLimitExcludes\":\"제출서류 구조\"}}");

        JsonNode result = objectMapper.readTree(tool.saveProposalStructure(args));

        JsonNode saved = result.get("submissionFormat");
        assertThat(List.<Object>of(result.get("formatErrors").toString(), saved.get("pageSize").asText(),
                saved.get("bodyFontPt").asInt(), saved.get("tableFontMinPt").asInt(), saved.get("pageLimit").asInt(),
                saved.get("pageLimitExcludes").toString()))
                .containsExactly("[]", "LETTER", 11, 9, 25, "[\"TITLE_PAGE\",\"CLIENT_ATTACHMENTS\"]");
    }

    private static final String GRID_FACTS = "[{\"key\":\"서식 규격\","
            + "\"value\":\"Times New Roman 12pt, Letter (8.5x11), 1 inch margins\"}]";

    private JsonNode saveWithFormat(String factsJson, Object submissionFormat) throws Exception {
        givenMatrix(req1, req2);
        Notice notice = Notice.builder().opportunity(f.opportunity).generationStatus(NoticeGenerationStatus.COMPLETED)
                .extractedFactsJsonRaw(factsJson).build();
        lenient().when(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).thenReturn(f.bidRequest);
        lenient().when(noticeRepository.findBidNotice(f.opportunityId())).thenReturn(Optional.of(notice));
        givenSavedStructure(f.section("Quality", List.of("REQ-001")));
        Map<String, Object> args = twoSectionArgs(null);
        args.put("submissionFormat", submissionFormat);
        return objectMapper.readTree(tool.saveProposalStructure(args));
    }

    @Test
    @DisplayName("IT-10-139 1 사실글에없는크기_formatErrors한줄")
    void 사실글에없는크기_formatErrors한줄() throws Exception {
        JsonNode errors = saveWithFormat(GRID_FACTS,
                Map.of("bodyFontPt", 11, "sources", Map.of("bodyFontPt", "서식 규격"))).get("formatErrors");

        assertThat(List.<Object>of(errors.size(), errors.get(0).get("field").asText(), errors.get(0).get("value").asInt(),
                errors.get(0).get("reason").asText())).containsExactly(1, "bodyFontPt", 11, "NOT_IN_FACT");
    }

    @Test
    @DisplayName("IT-10-139 2 서식값버려도_장하나절둘저장")
    @SuppressWarnings("unchecked")
    void 서식값버려도_장하나절둘저장() throws Exception {
        saveWithFormat(GRID_FACTS, Map.of("bodyFontPt", 11, "sources", Map.of("bodyFontPt", "서식 규격")));

        ArgumentCaptor<List<ProposalService.ChapterInput>> chapters = ArgumentCaptor.forClass(List.class);
        then(proposalService).should().saveStructure(eq(f.document.getId()), chapters.capture());
        assertThat(List.of(chapters.getValue().size(), chapters.getValue().get(0).sections().size()))
                .containsExactly(1, 2);
    }

    @Test
    @DisplayName("IT-10-139 3 범위밖크기_OUT_OF_RANGE_저장안함")
    void 범위밖크기_OUT_OF_RANGE_저장안함() throws Exception {
        JsonNode result = saveWithFormat("[{\"key\":\"서식 규격\","
                        + "\"value\":\"Times New Roman 6pt, Letter (8.5x11), 1 inch margins\"}]",
                Map.of("bodyFontPt", 6, "sources", Map.of("bodyFontPt", "서식 규격")));

        assertThat(List.<Object>of(result.get("formatErrors").get(0).get("reason").asText(),
                result.get("submissionFormat").get("bodyFontPt").isNull(),
                f.document.getSubmissionFormatJson().get("bodyFontPt") == null))
                .containsExactly("OUT_OF_RANGE", true, true);
    }

    @Test
    @DisplayName("IT-10-139 4 서식JSON글_오류없이값저장")
    void 서식JSON글_오류없이값저장() throws Exception {
        JsonNode result = saveWithFormat(GRID_FACTS, "{\"pageSize\":\"LETTER\",\"bodyFont\":\"TIMES_NEW_ROMAN\","
                + "\"bodyFontPt\":12,\"sources\":{\"pageSize\":\"서식 규격\",\"bodyFont\":\"서식 규격\","
                + "\"bodyFontPt\":\"서식 규격\"}}");

        JsonNode saved = result.get("submissionFormat");
        assertThat(List.<Object>of(result.get("formatErrors").toString(), saved.get("pageSize").asText(),
                saved.get("bodyFont").asText(), saved.get("bodyFontPt").asInt(),
                String.valueOf(f.document.getSubmissionFormatJson().get("bodyFont"))))
                .containsExactly("[]", "LETTER", "TIMES_NEW_ROMAN", 12, "TIMES_NEW_ROMAN");
    }

    @Test
    @DisplayName("TC-DOC-558 설계입력_공고사실실림")
    void 설계입력_공고사실실림() throws Exception {
        JsonNode input = designInput(f.document, FACTS);

        assertThat(input.get("noticeFacts").toString()).isEqualTo(objectMapper.readTree(FACTS).toString());
    }

    // ── CR-213 본문 CLIN 번호 대조 (BIZ-167) ──

    private static final String RESTORATION_PRICE = "{\"items\":[{\"clin\":\"0005AF\"},{\"clin\":\"0005AG\"},{\"clin\":\"0005AH\"}]}";

    private ProposalSection clinSection(String priceItemsRaw, String bodyText, Map<String, Object> formSource) {
        ProposalSection section = TestHelper.withId(ProposalSection.builder().chapterId(f.chapter.getId())
                .title("Price").requirementRefs(List.of()).formSourceJson(formSource).build());
        given(proposalService.getSection(section.getId())).willReturn(section);
        lenient().when(proposalService.getChapter(f.chapter.getId())).thenReturn(f.chapter);
        Notice notice = Notice.builder().opportunity(f.opportunity).generationStatus(NoticeGenerationStatus.COMPLETED)
                .priceItemsJsonRaw(priceItemsRaw).build();
        lenient().when(noticeRepository.findBidNotice(f.opportunityId())).thenReturn(Optional.of(notice));
        lenient().when(proposalService.getBlocks(section.getId())).thenReturn(List.of(ProposalBlock.builder()
                .blockType(com.biddingagency.domain.proposal.entity.BlockType.PARAGRAPH)
                .contentJson(Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", bodyText))))
                .build()));
        return section;
    }

    private Map<String, Object> clinVerifyArgs(String targetType, UUID targetId, String verdict, List<Map<String, Object>> hallucinations) {
        return Map.of("targetType", targetType, "targetId", targetId.toString(), "verdict", verdict, "attempt", 1,
                "hallucinations", hallucinations);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> savedHallucinations(com.biddingagency.domain.proposal.entity.Verdict verdict) {
        ArgumentCaptor<List<Map<String, Object>>> captor = ArgumentCaptor.forClass(List.class);
        then(verificationLogService).should().recordLlm(any(), any(), any(), eq(verdict), captor.capture(), any(), any(),
                eq(1), any());
        return captor.getValue();
    }

    @Test
    @DisplayName("TC-DOC-693 절검증저장_가격표에없는CLIN_실패")
    void 절검증저장_가격표에없는CLIN_실패() throws Exception {
        ProposalSection section = clinSection(RESTORATION_PRICE, "Restoration CLIN X006AF covers grass repair.", null);

        JsonNode result = objectMapper.readTree(tool.saveVerificationResult(
                clinVerifyArgs("PROPOSAL_SECTION", section.getId(), "PASS", List.of())));

        assertThat(savedHallucinations(com.biddingagency.domain.proposal.entity.Verdict.FAIL))
                .extracting(h -> h.get("sentence"), h -> String.valueOf(h.get("reason")).contains("X006AF"))
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Restoration CLIN X006AF covers grass repair.", true));
        assertThat(List.of(result.get("verdict").asText(), result.get("hallucinationCount").asInt()))
                .containsExactly("FAIL", 1);
    }

    @Test
    @DisplayName("TC-DOC-697 절검증저장_공고가격항목없음_대조안함")
    void 절검증저장_공고가격항목없음_대조안함() {
        ProposalSection section = clinSection("{\"items\":[]}", "Restoration CLIN X006AF covers grass repair.", null);

        tool.saveVerificationResult(clinVerifyArgs("PROPOSAL_SECTION", section.getId(), "PASS", List.of()));

        assertThat(savedHallucinations(com.biddingagency.domain.proposal.entity.Verdict.PASS)).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-698 절검증저장_양식원문절_대조안함")
    void 절검증저장_양식원문절_대조안함() {
        ProposalSection section = clinSection(RESTORATION_PRICE, "Item X006AF",
                new HashMap<>(Map.of("sourceFile", "Attachment_1.pdf", "pageFrom", 1, "pageTo", 1, "text", "SF 1449 block 20")));

        tool.saveVerificationResult(clinVerifyArgs("PROPOSAL_SECTION", section.getId(), "PASS", List.of()));

        assertThat(savedHallucinations(com.biddingagency.domain.proposal.entity.Verdict.PASS)).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-700 절검증저장_워크플로우환각에더함")
    void 절검증저장_워크플로우환각에더함() {
        ProposalSection section = clinSection(RESTORATION_PRICE, "Restoration CLIN X006AF covers grass repair.", null);
        Map<String, Object> fromWorkflow = Map.of("sentence", "The crew has 12 trucks.", "reason", "회사 사실에 없음");

        tool.saveVerificationResult(clinVerifyArgs("PROPOSAL_SECTION", section.getId(), "FAIL", List.of(fromWorkflow)));

        assertThat(savedHallucinations(com.biddingagency.domain.proposal.entity.Verdict.FAIL)).hasSize(2)
                .first().isEqualTo(fromWorkflow);
    }

    @Test
    @DisplayName("TC-DOC-701 절검증저장_공고문검증_대조안함")
    void 절검증저장_공고문검증_대조안함() {
        UUID noticeId = UUID.randomUUID();

        tool.saveVerificationResult(clinVerifyArgs("NOTICE", noticeId, "PASS", List.of()));

        assertThat(savedHallucinations(com.biddingagency.domain.proposal.entity.Verdict.PASS)).isEmpty();
        then(proposalService).should(never()).getSection(any());
    }

    @Test
    @DisplayName("IT-10-184 절검증저장_같은회차두번_대조결과같음")
    void 절검증저장_같은회차두번_대조결과같음() {
        ProposalSection section = clinSection(RESTORATION_PRICE, "Restoration CLIN X006AF covers grass repair.", null);

        tool.saveVerificationResult(clinVerifyArgs("PROPOSAL_SECTION", section.getId(), "PASS", List.of()));
        tool.saveVerificationResult(clinVerifyArgs("PROPOSAL_SECTION", section.getId(), "PASS", List.of()));

        then(verificationLogService).should(org.mockito.Mockito.times(2)).recordLlm(any(), any(), any(),
                eq(com.biddingagency.domain.proposal.entity.Verdict.FAIL),
                org.mockito.ArgumentMatchers.argThat(list -> list.size() == 1), any(), any(), eq(1), any());
    }

    @Test
    @DisplayName("TC-DOC-734 도구설명_사실주인")
    void 도구설명_사실주인() {
        for (String name : List.of("get_proposal_design_input", "get_section_context")) {
            Map<String, Object> definition = ProposalMcpTool.TOOL_DEFINITIONS.stream()
                    .filter(t -> name.equals(t.get("name"))).findFirst().orElseThrow();
            assertThat((String) definition.get("description")).as(name).contains("holder");
        }
    }

    @Test
    @DisplayName("TC-DOC-765 saveFormFills_labelKo_선택인자")
    void saveFormFills_labelKo_선택인자() throws Exception {
        UUID sectionId = UUID.randomUUID();
        List<Map<String, Object>> fills = List.of(
                Map.of("anchor", "Total", "kind", "TEXT", "source", "CLIENT", "reason", "The offeror sets it", "labelKo", "합계 금액"),
                Map.of("anchor", "Tax", "kind", "TEXT", "source", "CLIENT", "reason", "The offeror sets it"));
        given(formFillService.save(sectionId, fills)).willReturn(new FormFillService.Result("SAVED", List.of(), 0, 2));

        JsonNode result = objectMapper.readTree(tool.saveFormFills(Map.of("sectionId", sectionId.toString(), "fills", fills)));

        JsonNode schema = ProposalMcpTool.TOOL_DEFINITIONS.stream().filter(t -> "save_form_fills".equals(t.get("name")))
                .map(t -> objectMapper.<JsonNode>valueToTree(t)).findFirst().orElseThrow();
        assertThat(result.get("status").asText()).isEqualTo("SAVED");
        assertThat(schema.findValue("items").get("properties").has("labelKo")).isTrue();
        assertThat(schema.findValue("items").path("required").toString()).doesNotContain("labelKo");
    }
}
