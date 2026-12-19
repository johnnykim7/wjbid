package com.biddingagency.domain.bid.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.ClientDocumentRepository;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.document.service.DocumentVersionService;
import com.biddingagency.domain.notice.repository.NoticeRepository;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.entity.OpportunityVisibility;
import com.biddingagency.domain.opportunity.repository.OpportunityRequirementItemRepository;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.DocumentComposition;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalAssembleService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.rfp.entity.IndustryType;
import com.biddingagency.domain.rfp.entity.PatternGuide;
import com.biddingagency.domain.rfp.repository.PatternGuideRepository;
import com.biddingagency.domain.rfp.service.ReferenceSampleService;
import com.biddingagency.integration.llmplatform.LLMPlatformClient;
import com.biddingagency.integration.llmplatform.LLMPlatformException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * AIWorkflowService.build3PipelineContext 테스트 (CR-014).
 * P3 교체 검증 — industry_type=null이면 빈 처리, 비-null이면 successGuide+referenceSamples 채움.
 */
@ExtendWith(MockitoExtension.class)
class AIWorkflowServiceTest {

    private static final UUID DOCUMENT_ID = UUID.randomUUID();

    @Mock private LLMPlatformClient llmPlatformClient;
    @Mock private OpportunityRequirementItemRepository requirementItemRepository;
    @Mock private NoticeRepository noticeRepository;
    @Mock private ClientDocumentRepository clientDocumentRepository;
    @Mock private PatternGuideRepository patternGuideRepository;
    @Mock private ReferenceSampleService referenceSampleService;
    @Mock private BidDocumentService bidDocumentService;
    @Mock private DocumentVersionService documentVersionService;
    @Mock private ProposalService proposalService;
    @Mock private ProposalAssembleService proposalAssembleService;
    @Mock private BidFSMService bidFSMService;
    @Mock private com.biddingagency.domain.reading.service.DocumentReadingService documentReadingService;
    @Mock private com.biddingagency.domain.analysis.service.BidAnalysisService bidAnalysisService;
    @Mock private DocumentCompositionService documentCompositionService;
    @Mock private com.biddingagency.domain.proposal.service.VerificationLogService verificationLogService;
    @Mock private com.biddingagency.domain.bid.repository.BidRequestRepository bidRequestRepository;
    @Mock private com.biddingagency.domain.planning.service.ProposalPlanningService planningService;
    @Mock private com.biddingagency.domain.proposal.service.FormFillService formFillService;

    @InjectMocks
    private AIWorkflowService aiWorkflowService;

    private BidRequest bidRequest(Opportunity opp) {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest br = BidRequest.builder().opportunity(opp).build();
        ReflectionTestUtils.setField(br, "id", bidRequestId);
        return br;
    }

    private Opportunity opportunity(IndustryType type) {
        Opportunity opp = Opportunity.builder()
                .noticeId("N-1").title("Ground Maintenance at Kunsan AB").industryType(type)
                .build();
        ReflectionTestUtils.setField(opp, "id", UUID.randomUUID());
        return opp;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> invokeContext(BidRequest br, Opportunity opp) {
        // P1/P2 공통 stub (조건분기 없음 — 항상 조회). CR-016: 노출 공고문 없음 가정
        lenient().when(noticeRepository.findBidNotice(opp.getId()))
                .thenReturn(Optional.empty());
        lenient().when(clientDocumentRepository.findByBidRequestId(br.getId()))
                .thenReturn(List.of());
        return (Map<String, Object>) ReflectionTestUtils.invokeMethod(
                aiWorkflowService, "build3PipelineContext", br, opp);
    }

    @Test
    @DisplayName("미분류공고_P3빈처리_successGuide_null_referenceSamples_빈")
    void context_미분류_빈처리() {
        Opportunity opp = opportunity(null);
        BidRequest br = bidRequest(opp);
        given(referenceSampleService.collect(null)).willReturn(List.of());

        Map<String, Object> context = invokeContext(br, opp);

        assertThat(context).containsKey("successGuide");
        assertThat(context.get("successGuide")).isNull();
        assertThat((List<?>) context.get("referenceSamples")).isEmpty();
        assertThat(context.get("referenceUsagePolicy")).asString().contains("복사하지 마세요");
        // P3 교체 확인 — 구 pastSubmissions 키는 더 이상 없음
        assertThat(context).doesNotContainKey("pastSubmissions");
    }

    @Test
    @DisplayName("유형분류공고_가이드와원본메타_채움")
    void context_유형분류_채움() {
        Opportunity opp = opportunity(IndustryType.GROUND_MAINTENANCE);
        BidRequest br = bidRequest(opp);

        PatternGuide guide = PatternGuide.builder()
                .industryType(IndustryType.GROUND_MAINTENANCE).build();
        guide.markCompleted(Map.of("checklist", List.of("실적은 표로 12건+")), 2);

        given(patternGuideRepository.findByIndustryType(IndustryType.GROUND_MAINTENANCE))
                .willReturn(Optional.of(guide));
        given(referenceSampleService.collect(IndustryType.GROUND_MAINTENANCE))
                .willReturn(List.of(Map.of("rfpSampleId", "s1", "files", List.of())));

        Map<String, Object> context = invokeContext(br, opp);

        assertThat(context.get("successGuide")).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> sg = (Map<String, Object>) context.get("successGuide");
        assertThat(sg).containsKey("checklist");
        assertThat((List<?>) context.get("referenceSamples")).hasSize(1);
    }

    @Test
    @DisplayName("제안서작성시작_빈문서생성_GENERATING으로넘긴관리자가편집자")
    void 제안서작성시작_빈문서_편집자는작성시킨관리자() {
        BidRequest br = bidRequest(opportunity(IndustryType.GROUND_MAINTENANCE));
        UUID admin = UUID.randomUUID();
        br.transitionTo(BidRequestState.GENERATING, admin, "admin@example.com", null);
        BidDocument doc = BidDocument.builder().build();
        ReflectionTestUtils.setField(doc, "id", UUID.randomUUID());
        given(bidDocumentService.findByBidRequestAndType(br.getId(), DocumentType.TECHNICAL_PROPOSAL))
                .willThrow(new IllegalArgumentException("없음"));
        given(documentVersionService.createDocument(eq(br.getId()), eq(DocumentType.TECHNICAL_PROPOSAL), any(), eq(admin)))
                .willReturn(doc);

        ReflectionTestUtils.invokeMethod(aiWorkflowService, "ensureDocument", br, DocumentType.TECHNICAL_PROPOSAL);

        verify(documentVersionService).createDocument(eq(br.getId()), eq(DocumentType.TECHNICAL_PROPOSAL), any(), eq(admin));
    }

    private BidRequest generatingBy(UUID admin) {
        BidRequest br = bidRequest(opportunity(IndustryType.GROUND_MAINTENANCE));
        br.transitionTo(BidRequestState.GENERATING, admin, "admin@example.com", null);
        givenComposition(br, DocumentType.COVER_LETTER, DocumentType.TECHNICAL_PROPOSAL);
        return br;
    }

    private void givenComposition(BidRequest br, DocumentType... documents) {
        lenient().when(documentCompositionService.compose(br.getOpportunity().getId()))
                .thenReturn(DocumentComposition.of(null, List.of(documents), false));
        lenient().when(bidRequestRepository.findByIdWithDetails(br.getId())).thenReturn(Optional.of(br));
    }

    /** 문서와 그 절. 목차 설계가 저장하면 장을 다시 만들므로 절이 있는 문서는 조회마다 장 id 가 바뀐다 */
    private UUID givenDocument(BidRequest br, DocumentType type, List<ProposalSection> sections) {
        BidDocument doc = TestHelper.withId(BidDocument.builder().build());
        lenient().when(bidDocumentService.findByBidRequestAndType(br.getId(), type)).thenReturn(doc);
        lenient().when(bidDocumentService.findOptionalByBidRequestAndType(br.getId(), type)).thenReturn(Optional.of(doc));
        lenient().when(proposalService.getAllSections(doc.getId())).thenReturn(sections);
        lenient().when(proposalService.getChapters(doc.getId())).thenAnswer(call -> sections.isEmpty()
                ? List.of() : List.of(TestHelper.withId(ProposalChapter.builder().build())));
        lenient().when(planningService.orderedSections(doc.getId())).thenReturn(sections);
        sections.forEach(s -> lenient().when(proposalService.getSection(s.getId())).thenReturn(s));
        return doc.getId();
    }

    private static ProposalSection section() {
        return TestHelper.withId(ProposalSection.builder().build());
    }

    private static ProposalSection plannedSection() {
        ProposalSection s = section();
        s.savePlan(Map.of("topic", Map.of("sentence", "주제문")), LocalDateTime.now());
        return s;
    }

    private static List<ProposalSection> sections(int count) {
        List<ProposalSection> sections = new ArrayList<>();
        for (int i = 0; i < count; i++) sections.add(section());
        return sections;
    }

    /** 절 기획 실행마다 받은 sectionIds 를 모으고, skip 에 없는 절은 워크플로우가 기획서를 저장한 것으로 둔다 */
    @SuppressWarnings("unchecked")
    private List<List<String>> givenPlanRuns(List<ProposalSection> sections, Set<UUID> skip) {
        List<List<String>> batches = new ArrayList<>();
        given(llmPlatformClient.runProposalSectionPlan(any())).willAnswer(call -> {
            List<String> ids = (List<String>) ((Map<String, Object>) call.getArgument(0)).get("sectionIds");
            batches.add(ids);
            sections.stream().filter(s -> ids.contains(s.getId().toString()) && !skip.contains(s.getId()))
                    .forEach(s -> s.savePlan(Map.of("topic", Map.of("sentence", "주제문")), LocalDateTime.now()));
            return null;
        });
        return batches;
    }

    @Test
    @DisplayName("TC-DOC-243 문서종류둘중하나만묶임_작성끝_REVIEW로넘기고전환한사람은작성시킨관리자")
    void 하나라도묶이면_작성끝_REVIEW() {
        UUID admin = UUID.randomUUID();
        BidRequest br = generatingBy(admin);
        givenDocument(br, DocumentType.COVER_LETTER, List.of());
        UUID technical = givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, List.of(plannedSection()));

        aiWorkflowService.writeDocumentsAsync(br.getId());

        verify(proposalAssembleService).assemble(technical, admin);
        verify(bidFSMService).transition(br.getId(), BidRequestState.REVIEW, admin, "admin@example.com", null);
    }

    @Test
    @DisplayName("TC-DOC-244 두종류모두설계절0_작성끝_전환없이GENERATING유지")
    void 하나도못묶으면_작성끝_전환없음() {
        BidRequest br = generatingBy(UUID.randomUUID());
        givenDocument(br, DocumentType.COVER_LETTER, List.of());
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, List.of());

        aiWorkflowService.writeDocumentsAsync(br.getId());

        verify(bidFSMService, never()).transition(any(), any(), any(), any(), any());
    }

    // TC-DOC-247: 읽기 회차가 결과를 마감한 뒤 그 회차가 읽은 내용을 쓰는 분석 단계 건마다 입찰 분석 시작을 본다 (CR-170, BIZ-090)
    @Test
    @DisplayName("TC-DOC-247 읽기회차끝_마감뒤_입찰분석시작확인")
    void 읽기회차끝_입찰분석시작확인() {
        UUID bidRequestId = UUID.randomUUID();
        UUID readingId = UUID.randomUUID();
        UUID otherBid = UUID.randomUUID();
        given(documentReadingService.beginReading(bidRequestId, List.of(readingId)))
                .willReturn(Map.of("targets", List.of(Map.of("readingId", readingId.toString()))));
        given(bidAnalysisService.pendingBidRequestIds(List.of(readingId))).willReturn(List.of(bidRequestId, otherBid));

        aiWorkflowService.readClientDocumentsAsync(bidRequestId, List.of(readingId));

        org.mockito.InOrder order = inOrder(documentReadingService, bidAnalysisService);
        order.verify(documentReadingService).closeUnfinished(eq(List.of(readingId)), any());
        order.verify(bidAnalysisService).startIfReady(bidRequestId);
        order.verify(bidAnalysisService).startIfReady(otherBid);
    }

    // TC-DOC-255: 워크플로우가 실패해도 회차를 마감한다 (CR-170, BID-DOC-006)
    @Test
    @DisplayName("TC-DOC-255 입찰분석워크플로우실패_회차마감")
    void 입찰분석워크플로우실패_회차마감() {
        UUID bidRequestId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        given(llmPlatformClient.runBidAnalysis(any(), any())).willThrow(new RuntimeException("Aimbase 연결 실패"));

        aiWorkflowService.runBidAnalysisAsync(bidRequestId, analysisId);

        then(bidAnalysisService).should().closeUnfinished(analysisId);
    }

    @Test
    @DisplayName("IT-10-002 2 미분류공고_문서작성_설계와절작성입력에성공가이드와참조샘플비어있음")
    void 미분류공고_문서작성입력_가이드샘플비어있음() {
        BidRequest br = bidRequest(opportunity(null));
        br.transitionTo(BidRequestState.GENERATING, UUID.randomUUID(), "admin@example.com", null);
        givenComposition(br, DocumentType.TECHNICAL_PROPOSAL);
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, List.of(plannedSection()));
        List<Map<String, Object>> inputs = new ArrayList<>();
        given(llmPlatformClient.runProposalDesign(any())).willAnswer(call -> { inputs.add(call.getArgument(0)); return null; });
        given(llmPlatformClient.runWriteSection(any())).willAnswer(call -> { inputs.add(call.getArgument(0)); return null; });

        aiWorkflowService.planDocumentsAsync(br.getId(), UUID.randomUUID());
        aiWorkflowService.writeDocumentsAsync(br.getId());

        assertThat(inputs).hasSize(2).allSatisfy(input -> assertThat(input.get("successGuide") == null
                && ((List<?>) input.getOrDefault("referenceSamples", List.of())).isEmpty()).isTrue());
    }

    @Test
    @DisplayName("IT-14-030 2 설계워크플로우실패_작성끝_REVIEW로바뀌지않음")
    void 설계워크플로우실패_REVIEW아님() {
        BidRequest br = generatingBy(UUID.randomUUID());
        givenDocument(br, DocumentType.COVER_LETTER, List.of(section()));
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, List.of(section()));
        given(llmPlatformClient.runProposalDesign(any())).willThrow(new LLMPlatformException("워크플로우 실행 실패: runId=r-1"));

        aiWorkflowService.planDocumentsAsync(br.getId(), UUID.randomUUID());

        verify(bidFSMService, never()).transition(any(), eq(BidRequestState.REVIEW), any(), any(), any());
    }

    @Test
    @DisplayName("TC-DOC-297 문서작성시작_구성대로문서생성")
    void 문서작성시작_구성대로문서생성() {
        BidRequest br = bidRequest(opportunity(IndustryType.GROUND_MAINTENANCE));
        br.transitionTo(BidRequestState.GENERATING, UUID.randomUUID(), "admin@example.com", null);
        Map<String, Object> tree = Map.of("coverLetterRequired", false, "factors", List.of(
                Map.of("factorId", "F1", "documentType", "TECHNICAL_PROPOSAL"),
                Map.of("factorId", "F2", "documentType", "PAST_PERFORMANCE"),
                Map.of("factorId", "F3", "documentType", "PRICING_SUMMARY")));
        given(documentCompositionService.compose(br.getOpportunity().getId()))
                .willReturn(DocumentComposition.of(tree, List.of(DocumentType.COVER_LETTER, DocumentType.TECHNICAL_PROPOSAL), false));
        given(bidRequestRepository.findByIdWithDetails(br.getId())).willReturn(Optional.of(br));
        for (DocumentType type : List.of(DocumentType.TECHNICAL_PROPOSAL, DocumentType.PAST_PERFORMANCE, DocumentType.PRICING_SUMMARY)) {
            givenDocument(br, type, List.of(plannedSection()));
        }
        List<Object> designed = new ArrayList<>();
        given(llmPlatformClient.runProposalDesign(any())).willAnswer(call -> {
            designed.add(((Map<?, ?>) call.getArgument(0)).get("documentType"));
            return null;
        });

        aiWorkflowService.planDocumentsAsync(br.getId(), UUID.randomUUID());

        assertThat(designed).containsExactly("TECHNICAL_PROPOSAL", "PAST_PERFORMANCE", "PRICING_SUMMARY");
    }

    // ─── CR-172 목차와 절 기획 (BIZ-125, 126, 130) ──────────────────────

    @Test
    @DisplayName("TC-DOC-373 모든문서기획끝_확정대기")
    void 모든문서기획끝_확정대기() {
        UUID planningId = UUID.randomUUID();
        BidRequest br = generatingBy(UUID.randomUUID());
        givenDocument(br, DocumentType.COVER_LETTER, List.of(section()));
        List<ProposalSection> technical = sections(2);
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, technical);
        givenPlanRuns(technical, Set.of());

        aiWorkflowService.planDocumentsAsync(br.getId(), planningId);

        then(planningService).should().markWaiting(planningId);
        then(planningService).should(never()).markFailed(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-374 목차설계실패_기획실패_사유에문서종류")
    void 목차설계실패_기획실패() {
        UUID planningId = UUID.randomUUID();
        BidRequest br = generatingBy(UUID.randomUUID());
        givenDocument(br, DocumentType.COVER_LETTER, List.of(section()));
        given(llmPlatformClient.runProposalDesign(any())).willThrow(new LLMPlatformException("워크플로우 실행 실패: runId=r-1"));

        aiWorkflowService.planDocumentsAsync(br.getId(), planningId);

        then(planningService).should().markFailed(eq(planningId), startsWith("COVER_LETTER 목차 설계 실패"));
    }

    @Test
    @DisplayName("TC-DOC-375 장과절없는문서_기획실패_사유에문서종류")
    void 장과절없는문서_기획실패() {
        UUID planningId = UUID.randomUUID();
        BidRequest br = generatingBy(UUID.randomUUID());
        givenComposition(br, DocumentType.TECHNICAL_PROPOSAL);
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, List.of());

        aiWorkflowService.planDocumentsAsync(br.getId(), planningId);

        then(planningService).should().markFailed(planningId, "TECHNICAL_PROPOSAL 문서에 장과 절이 없습니다");
    }

    @Test
    @DisplayName("TC-DOC-376 절기획_세개씩_장절순서")
    void 절기획_세개씩_장절순서() {
        BidRequest br = generatingBy(UUID.randomUUID());
        givenComposition(br, DocumentType.TECHNICAL_PROPOSAL);
        List<ProposalSection> technical = sections(7);
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, technical);
        List<List<String>> batches = givenPlanRuns(technical, Set.of());

        aiWorkflowService.planDocumentsAsync(br.getId(), UUID.randomUUID());

        List<String> ids = technical.stream().map(s -> s.getId().toString()).toList();
        assertThat(batches).containsExactly(ids.subList(0, 3), ids.subList(3, 6), ids.subList(6, 7));
    }

    @Test
    @DisplayName("TC-DOC-377 절기획뒤기획서없는절_한번더_그뒤로는부르지않음")
    void 절기획뒤기획서없는절_한번더() {
        BidRequest br = generatingBy(UUID.randomUUID());
        givenComposition(br, DocumentType.TECHNICAL_PROPOSAL);
        List<ProposalSection> technical = sections(4);
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, technical);
        Set<UUID> skip = Set.of(technical.get(1).getId(), technical.get(3).getId());
        List<List<String>> batches = givenPlanRuns(technical, skip);

        aiWorkflowService.planDocumentsAsync(br.getId(), UUID.randomUUID());

        assertThat(batches).hasSize(3);
        assertThat(batches.get(2)).containsExactly(technical.get(1).getId().toString(), technical.get(3).getId().toString());
    }

    @Test
    @DisplayName("TC-DOC-378 평가받지않는문서_절기획안함")
    void 평가받지않는문서_절기획안함() {
        UUID planningId = UUID.randomUUID();
        BidRequest br = generatingBy(UUID.randomUUID());
        givenComposition(br, DocumentType.COVER_LETTER);
        givenDocument(br, DocumentType.COVER_LETTER, List.of(section()));

        aiWorkflowService.planDocumentsAsync(br.getId(), planningId);

        then(llmPlatformClient).should(never()).runProposalSectionPlan(any());
        then(planningService).should().markWaiting(planningId);
    }

    @Test
    @DisplayName("TC-DOC-380 확정대기_절작성시작안함")
    void 확정대기_절작성시작안함() {
        BidRequest br = generatingBy(UUID.randomUUID());
        givenComposition(br, DocumentType.TECHNICAL_PROPOSAL);
        List<ProposalSection> technical = sections(1);
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, technical);
        givenPlanRuns(technical, Set.of());

        aiWorkflowService.planDocumentsAsync(br.getId(), UUID.randomUUID());

        then(llmPlatformClient).should(never()).runWriteSection(any());
        then(proposalAssembleService).should(never()).assemble(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-395 다시기획_잠긴절있는문서_기획실패_목차설계안함")
    void 잠긴절있는문서_기획실패() {
        UUID planningId = UUID.randomUUID();
        BidRequest br = generatingBy(UUID.randomUUID());
        givenComposition(br, DocumentType.TECHNICAL_PROPOSAL);
        ProposalSection locked = section();
        locked.lock();
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, List.of(locked));

        aiWorkflowService.planDocumentsAsync(br.getId(), planningId);

        then(planningService).should().markFailed(eq(planningId), startsWith("TECHNICAL_PROPOSAL"));
        then(llmPlatformClient).should(never()).runProposalDesign(any());
    }
    private void givenAttempt(UUID sectionId, int attempt) {
        given(verificationLogService.nextAttempt(com.biddingagency.domain.proposal.entity.VerificationTargetType.PROPOSAL_SECTION, sectionId))
                .willReturn(attempt);
        ProposalSection section = ProposalSection.builder().build();
        ReflectionTestUtils.setField(section, "id", sectionId);
        lenient().when(proposalService.getSection(sectionId)).thenReturn(section);
        givenChapter();
    }

    // CR-174 BIZ-146: 절 작성 뒤 그 절이 속한 문서를 다시 묶는다
    private void givenChapter() {
        lenient().when(proposalService.getChapter(any())).thenReturn(
                com.biddingagency.domain.proposal.entity.ProposalChapter.builder().documentId(DOCUMENT_ID).build());
    }

    // TC-DOC-452 ~ 454: 양식 원문이 있는 절은 채움 검사가 검증이라 충실성 검증을 부르지 않는다 (CR-173, BIZ-132)
    private ProposalSection givenSectionOf(boolean formSource) {
        ProposalSection section = TestHelper.withId(ProposalSection.builder()
                .formSourceJson(formSource ? new java.util.HashMap<>(Map.of("sourceFile", "Attachment_1.pdf", "pageFrom", 1,
                        "pageTo", 1, "text", "SF 1449 block 17a")) : null)
                .build());
        lenient().when(proposalService.getSection(section.getId())).thenReturn(section);
        givenChapter();
        return section;
    }

    @Test
    @DisplayName("TC-DOC-452 양식절작성_작성끝_절검증안부름")
    void 양식절작성_작성끝_절검증안부름() {
        ProposalSection section = givenSectionOf(true);
        section.markDrafted();

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        then(llmPlatformClient).should(org.mockito.Mockito.times(1)).runWriteSection(any());
        then(llmPlatformClient).should(never()).runVerifyFidelity(any());
    }

    @Test
    @DisplayName("TC-DOC-453 양식절작성_두번탈락_다시작성대상")
    void 양식절작성_두번탈락_다시작성대상() {
        ProposalSection section = givenSectionOf(true);

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        then(llmPlatformClient).should(org.mockito.Mockito.times(2)).runWriteSection(any());
        then(proposalService).should().markNeedsRegen(section.getId());
        then(llmPlatformClient).should(never()).runVerifyFidelity(any());
    }

    @Test
    @DisplayName("TC-DOC-454 양식원문없는절_절검증부름")
    void 양식원문없는절_절검증부름() {
        ProposalSection section = givenSectionOf(false);
        given(llmPlatformClient.runVerifyFidelity(any())).willThrow(new RuntimeException("boom"));

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        then(llmPlatformClient).should(org.mockito.Mockito.times(1)).runVerifyFidelity(any());
    }

    @Test
    @DisplayName("TC-DOC-310 절검증_작업흐름실패_검증못함남음")
    void 절검증_작업흐름실패_검증못함() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 2);
        given(llmPlatformClient.runVerifyFidelity(any())).willThrow(new RuntimeException("boom"));

        aiWorkflowService.writeSectionAsync(sectionId, null);

        verify(verificationLogService).recordUnverified(
                com.biddingagency.domain.proposal.entity.VerificationTargetType.PROPOSAL_SECTION, sectionId, 2);
        verify(llmPlatformClient, org.mockito.Mockito.times(1)).runWriteSection(any());
    }

    @Test
    @DisplayName("TC-DOC-311 절검증_이번시도결과없음_검증못함")
    void 절검증_이번시도결과없음_앞시도PASS안씀() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 4);
        given(verificationLogService.findLlmOfAttempt(
                com.biddingagency.domain.proposal.entity.VerificationTargetType.PROPOSAL_SECTION, sectionId, 4))
                .willReturn(Optional.empty());

        aiWorkflowService.verifySectionAsync(sectionId);

        verify(verificationLogService).recordUnverified(
                com.biddingagency.domain.proposal.entity.VerificationTargetType.PROPOSAL_SECTION, sectionId, 4);
    }

    @Test
    @DisplayName("TC-DOC-312 절검증_이번시도실패_자동다시쓰기1회")
    void 절검증_실패_자동다시쓰기한번() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 2);
        given(verificationLogService.findLlmOfAttempt(any(), eq(sectionId), org.mockito.ArgumentMatchers.anyInt()))
                .willReturn(Optional.of(com.biddingagency.domain.proposal.entity.VerificationLog.builder()
                        .verdict(com.biddingagency.domain.proposal.entity.Verdict.FAIL).build()));
        given(verificationLogService.findLatest(any(), eq(sectionId))).willReturn(Optional.empty());

        aiWorkflowService.writeSectionAsync(sectionId, null);

        verify(llmPlatformClient, org.mockito.Mockito.times(2)).runWriteSection(any());
    }

    // TC-DOC-536 ~ 543: 고칠 것, 다시 묶기 (CR-174, BIZ-146)

    private void givenVerdicts(UUID sectionId, com.biddingagency.domain.proposal.entity.Verdict... verdicts) {
        org.mockito.stubbing.OngoingStubbing<Optional<com.biddingagency.domain.proposal.entity.VerificationLog>> stub =
                org.mockito.Mockito.when(verificationLogService.findLlmOfAttempt(any(), eq(sectionId), org.mockito.ArgumentMatchers.anyInt()));
        for (com.biddingagency.domain.proposal.entity.Verdict verdict : verdicts) {
            stub = stub.thenReturn(Optional.of(com.biddingagency.domain.proposal.entity.VerificationLog.builder()
                    .verdict(verdict).build()));
        }
    }

    private void givenHallucinations(UUID sectionId) {
        lenient().when(verificationLogService.findLatest(any(), eq(sectionId))).thenReturn(Optional.of(
                com.biddingagency.domain.proposal.entity.VerificationLog.builder()
                        .hallucinations(List.of(
                                Map.of("sentence", "We have 50 trucks.", "reason", "근거 자료에 없는 수치"),
                                Map.of("sentence", "We hold ISO 9001.", "reason", "근거 자료에 없는 인증")))
                        .build()));
    }

    private static Map<String, Object> reviewNotes() {
        return Map.of("source", "REVIEW", "reviewId", UUID.randomUUID().toString(),
                "items", List.of(Map.of("type", "PROOF", "quotes", List.of("We deliver"),
                        "problem", "근거가 없습니다", "fixDirection", "붙임을 가리킵니다")));
    }

    @Test
    @DisplayName("TC-DOC-536 절작성_반영_고칠것실림")
    void 절작성_반영_고칠것실림() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 1);
        givenVerdicts(sectionId, com.biddingagency.domain.proposal.entity.Verdict.PASS);
        Map<String, Object> notes = reviewNotes();

        aiWorkflowService.rewriteSectionsAsync(List.of(new AIWorkflowService.SectionRewrite(DOCUMENT_ID, sectionId, notes)), null);

        org.mockito.InOrder order = inOrder(proposalService, llmPlatformClient);
        order.verify(proposalService).setFixNotes(sectionId, notes);
        order.verify(llmPlatformClient).runWriteSection(any());
    }

    @Test
    @DisplayName("TC-DOC-537 절작성_검증FAIL자동다시_앞지적실림")
    @SuppressWarnings("unchecked")
    void 절작성_검증FAIL자동다시_앞지적실림() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 1);
        givenVerdicts(sectionId, com.biddingagency.domain.proposal.entity.Verdict.FAIL,
                com.biddingagency.domain.proposal.entity.Verdict.PASS);
        givenHallucinations(sectionId);

        aiWorkflowService.writeSectionAsync(sectionId, null);

        org.mockito.ArgumentCaptor<Map<String, Object>> notes = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(proposalService, org.mockito.Mockito.times(2)).setFixNotes(eq(sectionId), notes.capture());
        Map<String, Object> second = notes.getAllValues().get(1);
        assertThat(second.get("source")).isEqualTo("VERIFY");
        assertThat((List<Map<String, Object>>) second.get("items")).extracting(i -> i.get("sentence"), i -> i.get("reason"))
                .containsExactly(org.assertj.core.api.Assertions.tuple("We have 50 trucks.", "근거 자료에 없는 수치"),
                        org.assertj.core.api.Assertions.tuple("We hold ISO 9001.", "근거 자료에 없는 인증"));
    }

    @Test
    @DisplayName("TC-DOC-538 절작성_관리자다시_고칠것비움")
    void 절작성_관리자다시_고칠것비움() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 1);
        givenVerdicts(sectionId, com.biddingagency.domain.proposal.entity.Verdict.PASS);
        proposalService.getSection(sectionId).setFixNotes(reviewNotes());

        aiWorkflowService.writeSectionAsync(sectionId, UUID.randomUUID());

        org.mockito.InOrder order = inOrder(proposalService, llmPlatformClient);
        order.verify(proposalService).setFixNotes(sectionId, null);
        order.verify(llmPlatformClient).runWriteSection(any());
    }

    @Test
    @DisplayName("TC-DOC-540 자동다시쓰기_옛입력안보냄")
    @SuppressWarnings("unchecked")
    void 자동다시쓰기_옛입력안보냄() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 1);
        givenVerdicts(sectionId, com.biddingagency.domain.proposal.entity.Verdict.FAIL,
                com.biddingagency.domain.proposal.entity.Verdict.PASS);
        givenHallucinations(sectionId);

        aiWorkflowService.writeSectionAsync(sectionId, null);

        org.mockito.ArgumentCaptor<Map<String, Object>> inputs = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(llmPlatformClient, org.mockito.Mockito.times(2)).runWriteSection(inputs.capture());
        assertThat(inputs.getAllValues().get(1)).doesNotContainKey("avoidHallucinations");
    }

    @Test
    @DisplayName("TC-DOC-541 절하나다시_검증뒤_다시묶음")
    void 절하나다시_검증뒤_다시묶음() {
        UUID sectionId = UUID.randomUUID();
        UUID editorId = UUID.randomUUID();
        givenAttempt(sectionId, 1);
        givenVerdicts(sectionId, com.biddingagency.domain.proposal.entity.Verdict.PASS);

        aiWorkflowService.writeSectionAsync(sectionId, editorId);

        org.mockito.InOrder order = inOrder(llmPlatformClient, proposalAssembleService);
        order.verify(llmPlatformClient).runVerifyFidelity(any());
        order.verify(proposalAssembleService, org.mockito.Mockito.times(1)).assemble(DOCUMENT_ID, editorId);
    }

    @Test
    @DisplayName("TC-DOC-542 절하나다시_검증FAIL_그래도묶음")
    void 절하나다시_검증FAIL_그래도묶음() {
        UUID sectionId = UUID.randomUUID();
        UUID editorId = UUID.randomUUID();
        givenAttempt(sectionId, 1);
        givenVerdicts(sectionId, com.biddingagency.domain.proposal.entity.Verdict.FAIL,
                com.biddingagency.domain.proposal.entity.Verdict.FAIL);
        givenHallucinations(sectionId);

        aiWorkflowService.writeSectionAsync(sectionId, editorId);

        org.mockito.InOrder order = inOrder(proposalService, proposalAssembleService);
        order.verify(proposalService).markNeedsRegen(sectionId);
        order.verify(proposalAssembleService).assemble(DOCUMENT_ID, editorId);
    }

    @Test
    @DisplayName("TC-DOC-543 반영한문서절둘_한번묶음")
    void 반영한문서절둘_한번묶음() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID editorId = UUID.randomUUID();
        givenAttempt(first, 1);
        givenAttempt(second, 1);
        givenVerdicts(first, com.biddingagency.domain.proposal.entity.Verdict.PASS);
        givenVerdicts(second, com.biddingagency.domain.proposal.entity.Verdict.PASS);

        aiWorkflowService.rewriteSectionsAsync(List.of(
                new AIWorkflowService.SectionRewrite(DOCUMENT_ID, first, reviewNotes()),
                new AIWorkflowService.SectionRewrite(DOCUMENT_ID, second, reviewNotes())), editorId);

        verify(llmPlatformClient, org.mockito.Mockito.times(2)).runWriteSection(any());
        verify(proposalAssembleService, org.mockito.Mockito.times(1)).assemble(DOCUMENT_ID, editorId);
    }

    // TC-DOC-746 ~ 749: 작성 실행이 본문을 저장하지 않고 끝난 절 (CR-225)

    /** 작성 중 표시를 실제로 바꾸고, saves 차례대로 본문을 저장하거나 저장하지 않는 작성 실행 */
    private void givenWriteRuns(UUID sectionId, boolean... saves) {
        ProposalSection section = proposalService.getSection(sectionId);
        org.mockito.Mockito.doAnswer(call -> { section.markDrafting(); return null; })
                .when(proposalService).markDrafting(sectionId);
        java.util.Iterator<Boolean> runs = java.util.stream.IntStream.range(0, saves.length)
                .mapToObj(i -> saves[i]).iterator();
        given(llmPlatformClient.runWriteSection(any())).willAnswer(call -> {
            if (runs.next()) section.markDrafted();
            return null;
        });
    }

    @Test
    @DisplayName("TC-DOC-746 절작성_본문저장안됨_한번더쓰고검증")
    void 절작성_본문저장안됨_한번더쓰고검증() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 1);
        givenWriteRuns(sectionId, false, true);
        givenVerdicts(sectionId, com.biddingagency.domain.proposal.entity.Verdict.PASS);

        aiWorkflowService.writeSectionAsync(sectionId, null);

        verify(llmPlatformClient, org.mockito.Mockito.times(2)).runWriteSection(any());
        verify(llmPlatformClient, org.mockito.Mockito.times(1)).runVerifyFidelity(any());
        verify(proposalService, never()).markNeedsRegen(sectionId);
    }

    @Test
    @DisplayName("TC-DOC-747 절작성_두번다본문저장안됨_검증없이다시작성대상")
    void 절작성_두번다본문저장안됨_검증없이다시작성대상() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 3);
        givenWriteRuns(sectionId, false, false);

        aiWorkflowService.writeSectionAsync(sectionId, null);

        verify(llmPlatformClient, never()).runVerifyFidelity(any());
        verify(verificationLogService).recordRule(
                com.biddingagency.domain.proposal.entity.VerificationTargetType.PROPOSAL_SECTION, sectionId,
                List.of("절 본문이 저장되지 않았습니다"), null, 3);
        verify(proposalService).markNeedsRegen(sectionId);
    }

    @Test
    @DisplayName("TC-DOC-748 검증FAIL자동다시_본문저장안됨_다시작성대상")
    void 검증FAIL자동다시_본문저장안됨_다시작성대상() {
        UUID sectionId = UUID.randomUUID();
        givenAttempt(sectionId, 1);
        givenWriteRuns(sectionId, true, false);
        givenVerdicts(sectionId, com.biddingagency.domain.proposal.entity.Verdict.FAIL);
        givenHallucinations(sectionId);

        aiWorkflowService.writeSectionAsync(sectionId, null);

        verify(llmPlatformClient, org.mockito.Mockito.times(1)).runVerifyFidelity(any());
        verify(proposalService).markNeedsRegen(sectionId);
    }

    @Test
    @DisplayName("TC-DOC-749 첫작성_작성실행실패_작성중으로안남음")
    void 첫작성_작성실행실패_작성중으로안남음() {
        BidRequest br = generatingBy(UUID.randomUUID());
        ProposalSection section = section();
        givenComposition(br, DocumentType.TECHNICAL_PROPOSAL);
        givenDocument(br, DocumentType.TECHNICAL_PROPOSAL, List.of(section));
        lenient().when(proposalService.getSection(section.getId())).thenReturn(section);
        org.mockito.Mockito.doAnswer(call -> { section.markDrafting(); return null; })
                .when(proposalService).markDrafting(section.getId());
        given(llmPlatformClient.runWriteSection(any())).willThrow(new LLMPlatformException("워크플로우 실행 실패: runId=r-1"));

        aiWorkflowService.writeDocumentsAsync(br.getId());

        verify(proposalService).markNeedsRegen(section.getId());
    }

    // TC-DOC-775 ~ 777, 779 ~ 781, 783: 절을 쓰기 전 확인 (CR-233, BIZ-178)

    private static final String OLD_READING = "R-OLD";
    private static final String NOW_READING = "R-NOW";

    /**
     * 근거 서류가 sources 인 절. plan 이면 섹션 기획서를 두고, evidence 가 있으면 증빙 줄 하나가 그 서류를 붙인다.
     * 이 건의 지금 읽음 서류는 current 다
     */
    private ProposalSection givenSourcedSection(List<String> sources, boolean plan, String evidence, Set<String> current) {
        Map<String, Object> planJson = null;
        if (plan) {
            Map<String, Object> line = new java.util.LinkedHashMap<>();
            line.put("reqId", "REQ-001");
            line.put("answerForm", evidence == null ? "NARRATIVE" : "EVIDENCE");
            if (evidence != null) {
                line.put("evidence", List.of(Map.of("readingId", evidence, "pageFrom", 1, "pageTo", 1)));
            }
            planJson = new java.util.HashMap<>(Map.of("checklist", List.of(line)));
        }
        ProposalSection section = TestHelper.withId(ProposalSection.builder().chapterId(UUID.randomUUID())
                .sourceReadingIds(new ArrayList<>(sources)).planJson(planJson).build());
        lenient().when(proposalService.getSection(section.getId())).thenReturn(section);
        givenChapter();
        BidRequest br = bidRequest(opportunity(IndustryType.GROUND_MAINTENANCE));
        lenient().when(bidDocumentService.findById(DOCUMENT_ID)).thenReturn(BidDocument.builder().bidRequest(br).build());
        Map<String, String> done = new java.util.LinkedHashMap<>();
        current.forEach(id -> done.put(id, id + ".pdf"));
        lenient().when(documentReadingService.doneReadingNames(br.getId())).thenReturn(done);
        lenient().when(verificationLogService.nextAttempt(any(), eq(section.getId()))).thenReturn(1);
        return section;
    }

    /** 절 기획 실행. saves 차례대로 섹션 기획서를 저장하거나 저장하지 않는다 */
    private void givenPlanRuns(ProposalSection section, boolean... saves) {
        java.util.Iterator<Boolean> runs = java.util.stream.IntStream.range(0, saves.length)
                .mapToObj(i -> saves[i]).iterator();
        given(llmPlatformClient.runProposalSectionPlan(any())).willAnswer(call -> {
            if (runs.next()) section.savePlan(new java.util.HashMap<>(Map.of("checklist", List.of())), LocalDateTime.now());
            return null;
        });
    }

    @Test
    @DisplayName("TC-DOC-775 절쓰기_없는서류없음_바로작성")
    void 절쓰기_없는서류없음_바로작성() {
        ProposalSection section = givenSourcedSection(List.of(NOW_READING), true, NOW_READING, Set.of(NOW_READING));
        givenWriteRuns(section.getId(), true);
        givenVerdicts(section.getId(), com.biddingagency.domain.proposal.entity.Verdict.PASS);

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        verify(documentReadingService, never()).queueUnread(any());
        verify(llmPlatformClient, never()).runProposalSectionPlan(any());
        verify(llmPlatformClient, org.mockito.Mockito.times(1)).runWriteSection(any());
    }

    @Test
    @DisplayName("TC-DOC-776 절쓰기_붙일서류바뀜_그절만다시기획후작성")
    @SuppressWarnings("unchecked")
    void 절쓰기_붙일서류바뀜_그절만다시기획후작성() {
        ProposalSection section = givenSourcedSection(List.of(OLD_READING), true, OLD_READING, Set.of(NOW_READING));
        givenPlanRuns(section, true);
        givenWriteRuns(section.getId(), true);
        givenVerdicts(section.getId(), com.biddingagency.domain.proposal.entity.Verdict.PASS);

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        org.mockito.ArgumentCaptor<Map<String, Object>> plans = org.mockito.ArgumentCaptor.forClass(Map.class);
        org.mockito.InOrder order = inOrder(llmPlatformClient);
        order.verify(llmPlatformClient).runProposalSectionPlan(plans.capture());
        order.verify(llmPlatformClient).runWriteSection(any());
        assertThat(plans.getValue().get("sectionIds")).isEqualTo(List.of(section.getId().toString()));
    }

    @Test
    @DisplayName("TC-DOC-777 절쓰기_근거서류만바뀜_다시기획")
    void 절쓰기_근거서류만바뀜_다시기획() {
        ProposalSection section = givenSourcedSection(List.of(OLD_READING, NOW_READING), true, null, Set.of(NOW_READING));
        givenPlanRuns(section, true);
        givenWriteRuns(section.getId(), true);
        givenVerdicts(section.getId(), com.biddingagency.domain.proposal.entity.Verdict.PASS);

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        verify(llmPlatformClient, org.mockito.Mockito.times(1)).runProposalSectionPlan(any());
        verify(llmPlatformClient, org.mockito.Mockito.times(1)).runWriteSection(any());
    }

    @Test
    @DisplayName("TC-DOC-779 절쓰기_바꾼파일읽지않음_먼저읽고기획")
    void 절쓰기_바꾼파일읽지않음_먼저읽고기획() {
        ProposalSection section = givenSourcedSection(List.of(OLD_READING), true, OLD_READING, Set.of(NOW_READING));
        UUID unread = UUID.randomUUID();
        given(documentReadingService.queueUnread(any())).willReturn(List.of(unread));
        given(documentReadingService.beginReading(any(), eq(List.of(unread))))
                .willReturn(Map.of("targets", List.of(Map.of("readingId", unread.toString()))));
        givenPlanRuns(section, true);
        givenWriteRuns(section.getId(), true);
        givenVerdicts(section.getId(), com.biddingagency.domain.proposal.entity.Verdict.PASS);

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        org.mockito.InOrder order = inOrder(llmPlatformClient);
        order.verify(llmPlatformClient).runClientDocumentRead(any(), any());
        order.verify(llmPlatformClient).runProposalSectionPlan(any());
    }

    @Test
    @DisplayName("TC-DOC-780 절쓰기_다른요청이읽는중_끝난뒤기획")
    void 절쓰기_다른요청이읽는중_끝난뒤기획() {
        ProposalSection section = givenSourcedSection(List.of(OLD_READING), true, OLD_READING, Set.of(NOW_READING));
        given(documentReadingService.hasReadingInProgress(any())).willReturn(true, false);
        givenPlanRuns(section, true);
        givenWriteRuns(section.getId(), true);
        givenVerdicts(section.getId(), com.biddingagency.domain.proposal.entity.Verdict.PASS);

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        org.mockito.InOrder order = inOrder(documentReadingService, llmPlatformClient);
        order.verify(documentReadingService, org.mockito.Mockito.times(2)).hasReadingInProgress(any());
        order.verify(llmPlatformClient).runProposalSectionPlan(any());
        verify(llmPlatformClient, never()).runClientDocumentRead(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-781 절쓰기_다시기획두번저장안됨_작성안함")
    void 절쓰기_다시기획두번저장안됨_작성안함() {
        ProposalSection section = givenSourcedSection(List.of(OLD_READING), true, OLD_READING, Set.of(NOW_READING));
        givenPlanRuns(section, false, false);

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        verify(llmPlatformClient, org.mockito.Mockito.times(2)).runProposalSectionPlan(any());
        verify(llmPlatformClient, never()).runWriteSection(any());
        verify(verificationLogService).recordRule(
                com.biddingagency.domain.proposal.entity.VerificationTargetType.PROPOSAL_SECTION, section.getId(),
                List.of("근거 서류가 바뀐 절의 섹션 기획서를 다시 저장하지 못했습니다"), null, 1);
        verify(proposalService).markNeedsRegen(section.getId());
    }

    @Test
    @DisplayName("TC-DOC-783 절쓰기_기획서없는절_근거서류빼고작성")
    void 절쓰기_기획서없는절_근거서류빼고작성() {
        ProposalSection section = givenSourcedSection(List.of(OLD_READING, NOW_READING), false, null, Set.of(NOW_READING));
        givenWriteRuns(section.getId(), true);
        givenVerdicts(section.getId(), com.biddingagency.domain.proposal.entity.Verdict.PASS);

        aiWorkflowService.writeSectionAsync(section.getId(), null);

        verify(llmPlatformClient, never()).runProposalSectionPlan(any());
        verify(proposalService).removeSourceReadings(section.getId(), Set.of(OLD_READING));
        verify(llmPlatformClient, org.mockito.Mockito.times(1)).runWriteSection(any());
    }
}
