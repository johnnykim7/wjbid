package com.biddingagency.domain.compliance.service;

import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.repository.ClientDocumentRepository;
import com.biddingagency.domain.bid.service.BidPriceService;
import com.biddingagency.domain.bid.service.PriceSourceCheck;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.entity.FulfillmentStatus;
import com.biddingagency.domain.compliance.entity.FulfillmentType;
import com.biddingagency.domain.compliance.entity.RequirementFulfillmentMap;
import com.biddingagency.domain.compliance.entity.SubmissionCheckNote;
import com.biddingagency.domain.compliance.entity.SubmissionDisposition;
import com.biddingagency.domain.compliance.entity.SubmissionNoteTarget;
import com.biddingagency.domain.compliance.repository.RequirementFulfillmentMapRepository;
import com.biddingagency.domain.compliance.repository.SubmissionCheckNoteRepository;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.repository.BidDocumentRepository;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.entity.OpportunityRequirementItem;
import com.biddingagency.domain.opportunity.entity.RequirementCategory;
import com.biddingagency.domain.opportunity.entity.RequirementLevel;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.Verdict;
import com.biddingagency.domain.proposal.entity.VerificationLog;
import com.biddingagency.domain.proposal.entity.VerificationMethod;
import com.biddingagency.domain.proposal.entity.VerificationTargetType;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.FormFillService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.proposal.service.VerificationLogService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.strategy.entity.ConfirmationResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** TC-COMP-036 ~ 047: 제출 검사 (CR-194, BID-COMP-004, BIZ-105 ~ 107, BIZ-109) */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SubmissionCheckServiceTest {

    private static final LocalDateTime ANALYZED_AT = LocalDateTime.of(2026, 11, 8, 18, 35);
    private static final UUID ANALYSIS_ID = UUID.randomUUID();
    private static final UUID READING_ID = UUID.randomUUID();

    @Mock private BidRequestService bidRequestService;
    @Mock private BidDocumentRepository documentRepository;
    @Mock private ClientDocumentRepository clientDocumentRepository;
    @Mock private RequirementFulfillmentMapRepository fulfillmentMapRepository;
    @Mock private SubmissionCheckNoteRepository noteRepository;
    @Mock private ComplianceService complianceService;
    @Mock private ProposalService proposalService;
    @Mock private VerificationLogService verificationLogService;
    @Mock private DocumentCompositionService documentCompositionService;
    @Mock private DocumentReadingService documentReadingService;
    @Mock private BidAnalysisService bidAnalysisService;
    @Mock private BidPriceService bidPriceService;
    @Mock private com.biddingagency.domain.review.service.FinalFileCheckService finalFileCheckService;
    @Mock private com.biddingagency.domain.review.service.ProposalReviewService proposalReviewService;
    @Mock private com.biddingagency.domain.strategy.service.WinStrategyService winStrategyService;
    @Mock private FormFillService formFillService;
    @Mock private Notice notice;

    private SubmissionCheckService service;
    private BidRequest bidRequest;
    private UUID bidRequestId;
    private ProposalSection section;
    private final List<OpportunityRequirementItem> matrix = new ArrayList<>();
    private final List<RequirementFulfillmentMap> maps = new ArrayList<>();
    private final List<SubmissionCheckNote> notes = new ArrayList<>();
    private final List<BidDocument> documents = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new SubmissionCheckService(bidRequestService, documentRepository, clientDocumentRepository,
                fulfillmentMapRepository, noteRepository, complianceService, proposalService, verificationLogService,
                documentCompositionService, documentReadingService, bidAnalysisService, bidPriceService,
                finalFileCheckService, proposalReviewService, winStrategyService, formFillService, new ObjectMapper(),
                Clock.systemDefaultZone());
        given(finalFileCheckService.latest(any())).willReturn(new com.biddingagency.domain.review.dto.FinalFileCheckDto.View(
                UUID.randomUUID(), com.biddingagency.domain.review.entity.FinalCheckStatus.DONE, null, ANALYZED_AT,
                false, null, List.of()));
        Opportunity opportunity = Opportunity.builder().build();
        ReflectionTestUtils.setField(opportunity, "id", UUID.randomUUID());
        Member member = Member.builder().companyName("NOKHWA").build();
        bidRequest = BidRequest.builder().opportunity(opportunity).member(member).build();
        bidRequestId = UUID.randomUUID();
        ReflectionTestUtils.setField(bidRequest, "id", bidRequestId);

        BidDocument document = BidDocument.builder().bidRequest(bidRequest).build();
        ReflectionTestUtils.setField(document, "id", UUID.randomUUID());
        ProposalChapter chapter = ProposalChapter.builder().documentId(document.getId()).build();
        ReflectionTestUtils.setField(chapter, "id", UUID.randomUUID());
        section = ProposalSection.builder().chapterId(chapter.getId()).title("Quality")
                .requirementRefs(List.of("REQ-001"))
                .sourceReadingIds(List.of(READING_ID.toString())).build();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());

        given(bidRequestService.findByIdWithDetails(bidRequestId)).willReturn(bidRequest);
        documents.add(document);
        given(documentRepository.findByBidRequestId(bidRequestId)).willReturn(documents);
        given(documentRepository.findById(document.getId())).willReturn(Optional.of(document));
        given(proposalService.getTree(document.getId()))
                .willReturn(List.of(new ProposalService.ChapterWithSections(chapter, List.of(section))));
        given(proposalService.getSection(section.getId())).willReturn(section);
        given(proposalService.getChapter(chapter.getId())).willReturn(chapter);
        given(notice.getAnalyzedAt()).willReturn(ANALYZED_AT);
        given(documentCompositionService.designNotice(opportunity.getId())).willReturn(Optional.of(notice));
        given(complianceService.matrixLines(opportunity.getId())).willReturn(matrix);
        given(fulfillmentMapRepository.findByBidRequestId(bidRequestId)).willReturn(maps);
        given(noteRepository.findByBidRequestId(bidRequestId)).willReturn(notes);
        given(clientDocumentRepository.findByBidRequestId(bidRequestId)).willReturn(List.of());
        given(documentReadingService.contentsOf(any())).willReturn(Set.of("hash-1"));
        given(bidAnalysisService.decisionConditions(bidRequestId))
                .willReturn(new BidAnalysisService.DecisionConditions(ANALYSIS_ID, List.of()));
        givenPrice(BidPriceService.COMPLETE);
    }

    private void givenPrice(String status) {
        given(bidPriceService.adminTable(bidRequestId))
                .willReturn(new BidPriceService.PriceTable(status, false, List.of(), BigDecimal.ZERO));
    }

    private OpportunityRequirementItem line(String reqId, RequirementLevel level, String party) {
        OpportunityRequirementItem item = OpportunityRequirementItem.builder()
                .title(reqId).category(RequirementCategory.ELIGIBILITY).reqId(reqId).reqLevel(level)
                .requirementJson(Map.of(RequirementSyncService.KEY_FULFILLMENT_PARTY, party)).build();
        ReflectionTestUtils.setField(item, "id", UUID.randomUUID());
        matrix.add(item);
        return item;
    }

    private OpportunityRequirementItem shall() {
        return line("REQ-001", RequirementLevel.SHALL, "PLATFORM_GENERATED");
    }

    private void record(OpportunityRequirementItem item, FulfillmentStatus status) {
        maps.add(RequirementFulfillmentMap.builder().requirementItem(item)
                .fulfillmentType(FulfillmentType.DOCUMENT_SECTION)
                .documentSectionPath(section.getId().toString())
                .status(status).notes("quote").build());
    }

    private void givenVerdict(Verdict verdict) {
        givenVerdict(verdict, service.currentBundle(section.getId()));
    }

    private void givenVerdict(Verdict verdict, String bundle) {
        given(verificationLogService.findLatest(VerificationTargetType.PROPOSAL_SECTION, section.getId()))
                .willReturn(Optional.of(VerificationLog.builder().method(VerificationMethod.LLM).verdict(verdict)
                        .inputBundleJson(bundle).build()));
    }

    private void givenLineNote(String reqId, SubmissionDisposition disposition, LocalDateTime analyzedAt) {
        notes.add(SubmissionCheckNote.builder().bidRequestId(bidRequestId).targetType(SubmissionNoteTarget.REQ_LINE)
                .targetKey(reqId).disposition(disposition).reason("근거").sourceRef("p.1")
                .noticeAnalyzedAt(analyzedAt).decidedBy("admin").decidedAt(ANALYZED_AT).build());
    }

    private String statusOfFirstLine() {
        return service.check(bidRequestId).lines().get(0).status();
    }

    @Test
    @DisplayName("TC-COMP-036 제출검사_SHALL줄_채우는쪽모두포함")
    void SHALL줄_채우는쪽_모두() {
        line("REQ-001", RequirementLevel.SHALL, "CLIENT_UPLOAD");
        line("REQ-002", RequirementLevel.SHALL, "PLATFORM_GENERATED");
        line("REQ-003", RequirementLevel.SHALL, "SYSTEM_FORM");
        line("REQ-004", RequirementLevel.SHOULD, "PLATFORM_GENERATED");

        assertThat(service.check(bidRequestId).lines()).hasSize(3);
    }

    @Test
    @DisplayName("TC-COMP-037 제출검사_답함기록과통과_충족")
    void 답함과_통과_충족() {
        record(shall(), FulfillmentStatus.FULFILLED);
        givenVerdict(Verdict.PASS);

        assertThat(statusOfFirstLine()).isEqualTo("MET");
    }

    @Test
    @DisplayName("TC-COMP-038 제출검사_미충족기록_미충족")
    void 미충족기록() {
        record(shall(), FulfillmentStatus.MISSING);
        givenVerdict(Verdict.PASS);

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.lines().get(0).status()).isEqualTo("NOT_MET");
        assertThat(check.submittable()).isFalse();
    }

    @Test
    @DisplayName("TC-COMP-039 제출검사_기록없음_확인안됨")
    void 기록없음() {
        line("REQ-009", RequirementLevel.SHALL, "CLIENT_UPLOAD");
        givenVerdict(Verdict.PASS);

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.lines().get(0).status()).isEqualTo("NOT_CHECKED");
        assertThat(check.submittable()).isFalse();
    }

    // TC-DOC-455, 456: 양식 원문이 있는 절은 채움 검사 기록이 절 판정이다 (CR-173, BIZ-132)
    private void givenRuleVerdict(Verdict verdict) {
        given(verificationLogService.findLatest(VerificationTargetType.PROPOSAL_SECTION, section.getId()))
                .willReturn(Optional.of(VerificationLog.builder().method(VerificationMethod.RULE).verdict(verdict).build()));
    }

    @Test
    @DisplayName("TC-DOC-455 제출검사_양식절_채움검사통과")
    void 제출검사_양식절_채움검사통과() {
        ReflectionTestUtils.setField(section, "formSourceJson", new HashMap<>(Map.of("sourceFile", "Attachment_1.pdf",
                "pageFrom", 1, "pageTo", 1, "text", "SF 1449 block 17a")));
        givenRuleVerdict(Verdict.PASS);

        assertThat(service.check(bidRequestId).sections().get(0).verdict()).isEqualTo("PASS");
    }

    @Test
    @DisplayName("TC-DOC-456 제출검사_양식원문없는절_규칙기록만")
    void 제출검사_양식원문없는절_규칙기록만() {
        givenRuleVerdict(Verdict.PASS);

        assertThat(service.check(bidRequestId).sections().get(0).verdict()).isEqualTo("UNVERIFIED");
    }

    @Test
    @DisplayName("TC-COMP-040 제출검사_절검증못함_줄도검증못함")
    void 절검증못함() {
        record(shall(), FulfillmentStatus.FULFILLED);
        givenVerdict(Verdict.UNVERIFIED, null);

        assertThat(statusOfFirstLine()).isEqualTo("UNVERIFIED");
    }

    @Test
    @DisplayName("TC-COMP-041 제출검사_입력바뀜_검증못함")
    void 입력바뀜() {
        record(shall(), FulfillmentStatus.FULFILLED);
        givenVerdict(Verdict.PASS);
        given(documentReadingService.contentsOf(any())).willReturn(Set.of("hash-2"));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.lines().get(0).status()).isEqualTo("UNVERIFIED");
        assertThat(check.sections().get(0).inputChanged()).isTrue();
    }

    @Test
    @DisplayName("IT-10-151 2 TC-COMP-079 제출검사_입찰의읽은서류더함_검증못함")
    void 입찰의읽은서류더함_검증못함() {
        ReflectionTestUtils.setField(section, "sourceReadingIds", List.of());
        record(shall(), FulfillmentStatus.FULFILLED);
        givenVerdict(Verdict.PASS);
        assertThat(statusOfFirstLine()).isEqualTo("MET");

        given(documentReadingService.doneReadingNames(bidRequestId)).willReturn(Map.of(UUID.randomUUID().toString(), "b.pdf"));
        given(documentReadingService.contentsOf(any())).willReturn(Set.of("hash-2"));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.lines().get(0).status()).isEqualTo("UNVERIFIED");
        assertThat(check.sections().get(0).inputChanged()).isTrue();
    }

    @Test
    @DisplayName("TC-COMP-042 줄처리_답하지않는줄_근거빠지면거절")
    void 답하지않는줄_근거없음_거절() {
        shall();

        assertThatThrownBy(() -> service.saveLineNote(bidRequestId, "REQ-001", SubmissionDisposition.NOT_ANSWERED, "사유", null, "admin"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
        verify(noteRepository, never()).save(any());
    }

    @Test
    @DisplayName("TC-COMP-043 줄처리_동등인정_근거있어야풀림")
    void 동등인정() {
        shall();
        givenVerdict(Verdict.PASS);
        givenLineNote("REQ-001", SubmissionDisposition.EQUIVALENT, ANALYZED_AT);

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.lines().get(0).status()).isEqualTo("EQUIVALENT");
        assertThat(check.blockers()).noneMatch(b -> b.code().startsWith("LINE_"));
    }

    @Test
    @DisplayName("TC-COMP-044 줄처리_공고다시분석_무효")
    void 공고다시분석_처리무효() {
        shall();
        givenLineNote("REQ-001", SubmissionDisposition.EQUIVALENT, ANALYZED_AT.minusDays(1));

        assertThat(statusOfFirstLine()).isEqualTo("UNVERIFIED");
    }

    @Test
    @DisplayName("TC-COMP-045 결정조건_해소근거없음_미해결")
    void 결정조건_미해결() {
        record(shall(), FulfillmentStatus.FULFILLED);
        givenVerdict(Verdict.PASS);
        given(bidAnalysisService.decisionConditions(bidRequestId))
                .willReturn(new BidAnalysisService.DecisionConditions(ANALYSIS_ID, List.of("조건 하나")));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.conditions().get(0).resolved()).isFalse();
        assertThat(check.submittable()).isFalse();
    }

    private static final LocalDateTime CONFIRMED_AT = LocalDateTime.of(2026, 11, 20, 9, 30);
    private static final UUID CONFIRMED_BY = UUID.randomUUID();

    /** 결정 조건 둘. 첫 조건에 승인된 수주 전략의 충족 확인을 둔다 */
    private void givenTwoConditionsFirstConfirmed() {
        givenTwoConditionsFirstConfirmed(ConfirmationResult.MET);
    }

    /** 결정 조건 둘. 첫 조건에 승인된 수주 전략의 고객 확인을 그 결과로 둔다 (CR-221) */
    private void givenTwoConditionsFirstConfirmed(ConfirmationResult result) {
        record(shall(), FulfillmentStatus.FULFILLED);
        givenVerdict(Verdict.PASS);
        given(bidAnalysisService.decisionConditions(bidRequestId))
                .willReturn(new BidAnalysisService.DecisionConditions(ANALYSIS_ID, List.of("보증 확보", "인력 확보")));
        given(winStrategyService.confirmedConditions(bidRequestId)).willReturn(List.of(
                new com.biddingagency.domain.strategy.service.WinStrategyService.ConfirmedCondition(
                        "보증 확보", result, "고객이 이행보증서 발급을 확인함", CONFIRMED_BY, CONFIRMED_AT)));
        given(bidAnalysisService.person(CONFIRMED_BY))
                .willReturn(new com.biddingagency.domain.analysis.dto.BidAnalysisDto.Person(CONFIRMED_BY, "운영자"));
    }

    private SubmissionCheckNote conditionNote(int index) {
        SubmissionCheckNote note = SubmissionCheckNote.builder().bidRequestId(bidRequestId)
                .targetType(SubmissionNoteTarget.DECISION_CONDITION).targetKey(ANALYSIS_ID + ":" + index)
                .disposition(SubmissionDisposition.RESOLVED).reason("관리자 해소 근거")
                .noticeAnalyzedAt(ANALYZED_AT).decidedBy("admin").decidedAt(ANALYZED_AT).build();
        notes.add(note);
        return note;
    }

    private static long unresolvedCount(SubmissionCheckService.Check check) {
        return check.blockers().stream().filter(b -> b.code().equals("CONDITION_UNRESOLVED"))
                .mapToLong(SubmissionCheckService.Blocker::count).sum();
    }

    @Test
    @DisplayName("TC-COMP-073 결정조건_고객확인만있음_해소")
    void 결정조건_고객확인만있음_해소() {
        givenTwoConditionsFirstConfirmed();

        SubmissionCheckService.Check check = service.check(bidRequestId);

        SubmissionCheckService.ConditionRow row = check.conditions().get(0);
        assertThat(List.<Object>of(row.resolved(), row.note() == null, row.confirmation(), unresolvedCount(check)))
                .containsExactly(true, true, new SubmissionCheckService.ConfirmationView(
                        "MET", "고객이 이행보증서 발급을 확인함", "운영자", CONFIRMED_AT), 1L);
    }

    @Test
    @DisplayName("TC-COMP-074 결정조건_근거와고객확인_둘다보임")
    void 결정조건_근거와고객확인_둘다보임() {
        givenTwoConditionsFirstConfirmed();
        conditionNote(0);

        SubmissionCheckService.ConditionRow row = service.check(bidRequestId).conditions().get(0);

        assertThat(List.<Object>of(row.resolved(), row.note().reason(), row.confirmation().note()))
                .containsExactly(true, "관리자 해소 근거", "고객이 이행보증서 발급을 확인함");
    }

    @Test
    @DisplayName("TC-COMP-075 결정조건_근거지워도_고객확인으로해소남음")
    void 결정조건_근거지워도_고객확인으로해소남음() {
        givenTwoConditionsFirstConfirmed();
        SubmissionCheckNote note = conditionNote(0);
        given(noteRepository.findByBidRequestIdAndTargetTypeAndTargetKey(bidRequestId,
                SubmissionNoteTarget.DECISION_CONDITION, ANALYSIS_ID + ":0")).willReturn(Optional.of(note));
        org.mockito.Mockito.doAnswer(inv -> notes.remove(inv.<SubmissionCheckNote>getArgument(0)))
                .when(noteRepository).delete(any(SubmissionCheckNote.class));

        SubmissionCheckService.ConditionRow row = service.clearCondition(bidRequestId, ANALYSIS_ID + ":0").conditions().get(0);

        assertThat(List.<Object>of(row.resolved(), row.note() == null, row.confirmation() != null))
                .containsExactly(true, true, true);
    }

    /** 관리자 근거를 지우면 저장소에서도 빠지게 한다 */
    private SubmissionCheckNote deletableConditionNote(int index) {
        SubmissionCheckNote note = conditionNote(index);
        given(noteRepository.findByBidRequestIdAndTargetTypeAndTargetKey(bidRequestId,
                SubmissionNoteTarget.DECISION_CONDITION, ANALYSIS_ID + ":" + index)).willReturn(Optional.of(note));
        org.mockito.Mockito.doAnswer(inv -> notes.remove(inv.<SubmissionCheckNote>getArgument(0)))
                .when(noteRepository).delete(any(SubmissionCheckNote.class));
        return note;
    }

    @Test
    @DisplayName("IT-10-225 4 TC-COMP-101 결정조건_미충족확인만있음_미해결")
    void 결정조건_미충족확인만있음_미해결() {
        givenTwoConditionsFirstConfirmed(ConfirmationResult.NOT_MET);

        SubmissionCheckService.Check check = service.check(bidRequestId);

        SubmissionCheckService.ConditionRow row = check.conditions().get(0);
        assertThat(List.<Object>of(row.resolved(), row.confirmation().result(), unresolvedCount(check)))
                .containsExactly(false, "NOT_MET", 2L);
    }

    @Test
    @DisplayName("IT-10-225 4 TC-COMP-102 결정조건_미충족확인과근거_해소")
    void 결정조건_미충족확인과근거_해소() {
        givenTwoConditionsFirstConfirmed(ConfirmationResult.NOT_MET);
        conditionNote(0);

        SubmissionCheckService.ConditionRow row = service.check(bidRequestId).conditions().get(0);

        assertThat(List.<Object>of(row.resolved(), row.note().reason(), row.confirmation().result()))
                .containsExactly(true, "관리자 해소 근거", "NOT_MET");
    }

    @Test
    @DisplayName("IT-10-225 4 TC-COMP-103 결정조건_미충족확인_근거지우면_미해결")
    void 결정조건_미충족확인_근거지우면_미해결() {
        givenTwoConditionsFirstConfirmed(ConfirmationResult.NOT_MET);
        deletableConditionNote(0);

        SubmissionCheckService.ConditionRow row = service.clearCondition(bidRequestId, ANALYSIS_ID + ":0").conditions().get(0);

        assertThat(List.<Object>of(row.resolved(), row.note() == null, row.confirmation() != null))
                .containsExactly(false, true, true);
    }

    @Test
    @DisplayName("IT-11-034 4 TC-COMP-076 결정조건_앞입찰분석회차고객확인_미해결")
    void 결정조건_앞입찰분석회차고객확인_미해결() {
        givenTwoConditionsFirstConfirmed();
        // 앞 입찰 분석 회차에 묶인 확인은 수주 전략 쪽 목록에서 빠진다(TC-DOC-584). 제출 검사는 그 목록만 본다
        given(winStrategyService.confirmedConditions(bidRequestId)).willReturn(List.of());

        SubmissionCheckService.Check check = service.check(bidRequestId);

        SubmissionCheckService.ConditionRow row = check.conditions().get(0);
        assertThat(List.<Object>of(row.resolved(), row.confirmation() == null, unresolvedCount(check)))
                .containsExactly(false, true, 2L);
    }

    /** TC-COMP-046 과 같은 준비. 줄, 절, 결정 조건, 가격이 모두 막지 않는다 */
    private void givenAllClear() {
        record(shall(), FulfillmentStatus.FULFILLED);
        line("REQ-002", RequirementLevel.SHALL, "CLIENT_UPLOAD");
        givenLineNote("REQ-002", SubmissionDisposition.NOT_ANSWERED, ANALYZED_AT);
        given(bidAnalysisService.decisionConditions(bidRequestId))
                .willReturn(new BidAnalysisService.DecisionConditions(ANALYSIS_ID, List.of("조건 하나")));
        givenVerdict(Verdict.PASS);
        notes.add(SubmissionCheckNote.builder().bidRequestId(bidRequestId).targetType(SubmissionNoteTarget.DECISION_CONDITION)
                .targetKey(ANALYSIS_ID + ":0").disposition(SubmissionDisposition.RESOLVED).reason("해소")
                .noticeAnalyzedAt(ANALYZED_AT).decidedBy("admin").decidedAt(ANALYZED_AT).build());
    }

    @Test
    @DisplayName("TC-COMP-091 제출검사_11개월과6개월기간_불일치17")
    void 제출검사_11개월과6개월기간_불일치17() {
        givenAllClear();
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 1; i <= 17; i++) {
            items.add(Map.of("clin", String.format("0001%s", (char) ('A' + i - 1)) + "A", "quantity", 11,
                    "unit", "Months", "period", "Base Period"));
        }
        given(notice.getPriceItemsJson()).willReturn(Map.of("items", items, "periods",
                List.of(Map.of("period", "Base Period", "start", "2025-06-15", "end", "2025-12-14"))));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.blockers()).contains(new SubmissionCheckService.Blocker("PRICE_PERIOD_MISMATCH", 17));
        assertThat(check.price().periodMismatches()).hasSize(17).allMatch(m -> m.months() == 6);
    }

    @Test
    @DisplayName("TC-COMP-120 제출검사_머리줄과다른줄_막는이유")
    void 제출검사_머리줄과다른줄_막는이유() {
        givenAllClear();
        given(notice.getPriceItemsJson()).willReturn(Map.of("items", List.of(
                Map.of("clin", "0001", "quantity", 6, "unit", "Month", "period", "Base Period"),
                Map.of("clin", "1003AD", "quantity", 2, "unit", "Lot", "period", "Option Period 1"))));
        given(notice.getPriceSourcesJson()).willReturn(Map.of("lines", List.of(
                Map.of("clin", "0001", "header", true),
                Map.of("clin", "0001AA", "quantity", "6", "unit", "Months", "header", false, "sourceFile", "RFP.pdf", "page", 3),
                Map.of("clin", "1003AD", "quantity", "4", "unit", "Lot", "header", false, "sourceFile", "RFP.pdf", "page", 6)),
                "changes", List.of()));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.blockers()).contains(new SubmissionCheckService.Blocker("PRICE_HEADER_QUANTITY", 1),
                new SubmissionCheckService.Blocker("PRICE_SOURCE_MISMATCH", 2));
        assertThat(check.price().headerMismatches()).extracting(PriceSourceCheck.HeaderMismatch::clin).containsExactly("0001");
        assertThat(check.price().sourceMismatches()).extracting(PriceSourceCheck.SourceMismatch::kind)
                .containsExactly(PriceSourceCheck.Kind.MISSING, PriceSourceCheck.Kind.QUANTITY);
    }

    @Test
    @DisplayName("TC-COMP-120 제출검사_머리줄과다른줄없음_막는이유없음")
    void 제출검사_머리줄과다른줄없음_막는이유없음() {
        givenAllClear();
        given(notice.getPriceItemsJson()).willReturn(Map.of("items", List.of(
                Map.of("clin", "0001AA", "quantity", 6, "unit", "Months", "period", "Base Period"))));
        given(notice.getPriceSourcesJson()).willReturn(Map.of("lines", List.of(
                Map.of("clin", "0001", "header", true),
                Map.of("clin", "0001AA", "quantity", "6", "unit", "Months", "header", false)), "changes", List.of()));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.blockers()).noneMatch(b -> b.code().equals("PRICE_HEADER_QUANTITY") || b.code().equals("PRICE_SOURCE_MISMATCH"));
        assertThat(check.price().headerMismatches()).isEmpty();
        assertThat(check.price().sourceMismatches()).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-097 제출검사_periods없는공고_막는이유없음")
    void 제출검사_periods없는공고_막는이유없음() {
        givenAllClear();
        given(notice.getPriceItemsJson()).willReturn(Map.of("items",
                List.of(Map.of("clin", "0001AA", "quantity", 11, "unit", "Months", "period", "Base Period"))));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.blockers()).noneMatch(b -> b.code().equals("PRICE_PERIOD_MISMATCH"));
    }

    @Test
    @DisplayName("TC-COMP-059 제출검사_검사한적없음_STALE")
    void 제출검사_검사한적없음_STALE() {
        givenAllClear();
        given(finalFileCheckService.latest(bidRequestId)).willReturn(null);

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.blockers()).containsExactly(new SubmissionCheckService.Blocker(
                com.biddingagency.domain.review.service.FinalFileCheckService.FINAL_STALE, 1));
        assertThat(check.submittable()).isFalse();
    }

    @Test
    @DisplayName("TC-COMP-071 제출검사_쪽수제한넘음_막음")
    void 제출검사_쪽수제한넘음_막음() {
        givenAllClear();
        Map<String, Object> technicalPdf = new HashMap<>();
        technicalPdf.put("fileKind", "DOCUMENT_PDF");
        technicalPdf.put("documentType", "TECHNICAL_PROPOSAL");
        technicalPdf.put("counts", Map.of(com.biddingagency.domain.review.service.FinalFileCheckService.FINAL_PAGE_LIMIT, 1L));
        technicalPdf.put("hits", List.of(Map.of("code",
                com.biddingagency.domain.review.service.FinalFileCheckService.FINAL_PAGE_LIMIT,
                "pageCount", 23, "pageLimit", 20)));
        given(finalFileCheckService.latest(bidRequestId)).willReturn(new com.biddingagency.domain.review.dto.FinalFileCheckDto.View(
                UUID.randomUUID(), com.biddingagency.domain.review.entity.FinalCheckStatus.DONE, null, ANALYZED_AT,
                false, null, List.of(technicalPdf)));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.blockers()).containsExactly(new SubmissionCheckService.Blocker(
                com.biddingagency.domain.review.service.FinalFileCheckService.FINAL_PAGE_LIMIT, 1));
        assertThat(check.submittable()).isFalse();
    }

    private com.biddingagency.domain.review.dto.FinalFileCheckDto.View checkView(boolean stale,
                                                                                 Map<String, Long> counts) {
        Map<String, Object> technicalPdf = new HashMap<>();
        technicalPdf.put("fileKind", "DOCUMENT_PDF");
        technicalPdf.put("documentType", "TECHNICAL_PROPOSAL");
        technicalPdf.put("counts", counts);
        technicalPdf.put("hits", List.of());
        return new com.biddingagency.domain.review.dto.FinalFileCheckDto.View(UUID.randomUUID(),
                com.biddingagency.domain.review.entity.FinalCheckStatus.DONE, null, ANALYZED_AT, stale, null,
                List.of(technicalPdf));
    }

    @Test
    @DisplayName("IT-10-132 5 제출검사_서식바뀐검사지남_FINAL_STALE_제출불가")
    void 제출검사_서식바뀐검사지남_FINAL_STALE_제출불가() {
        givenAllClear();
        given(finalFileCheckService.latest(bidRequestId)).willReturn(checkView(true, Map.of()));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(List.of(check.submittable(), check.blockers().stream().anyMatch(b ->
                b.code().equals(com.biddingagency.domain.review.service.FinalFileCheckService.FINAL_STALE))))
                .containsExactly(false, true);
    }

    @Test
    @DisplayName("IT-10-144 4 제출검사_쪽수제한넘은파일_FINAL_PAGE_LIMIT_제출불가")
    void 제출검사_쪽수제한넘은파일_FINAL_PAGE_LIMIT_제출불가() {
        givenAllClear();
        given(finalFileCheckService.latest(bidRequestId)).willReturn(checkView(false,
                Map.of(com.biddingagency.domain.review.service.FinalFileCheckService.FINAL_PAGE_LIMIT, 1L)));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(List.of(check.submittable(), check.blockers().stream().anyMatch(b ->
                b.code().equals(com.biddingagency.domain.review.service.FinalFileCheckService.FINAL_PAGE_LIMIT))))
                .containsExactly(false, true);
    }

    @Test
    @DisplayName("IT-10-134 3 제출검사_파일만들지못한검사_제출불가")
    void 제출검사_파일만들지못한검사_제출불가() {
        givenAllClear();
        Map<String, Object> technicalPdf = new HashMap<>();
        technicalPdf.put("fileKind", "DOCUMENT_PDF");
        technicalPdf.put("documentType", "TECHNICAL_PROPOSAL");
        technicalPdf.put("counts", Map.of());
        technicalPdf.put("hits", List.of());
        technicalPdf.put("failureReason", "font not found");
        given(finalFileCheckService.latest(bidRequestId)).willReturn(new com.biddingagency.domain.review.dto.FinalFileCheckDto.View(
                UUID.randomUUID(), com.biddingagency.domain.review.entity.FinalCheckStatus.FAILED, null, ANALYZED_AT,
                false, "TECHNICAL_PROPOSAL: font not found", List.of(technicalPdf)));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.submittable()).isFalse();
    }

    @Test
    @DisplayName("TC-COMP-063 제출검사_처리전지적_막지않음")
    void 제출검사_처리전지적_막지않음() {
        givenAllClear();
        given(proposalReviewService.submissionNotice(bidRequestId))
                .willReturn(Map.of("done", true, "finishedAt", ANALYZED_AT, "open", 2L, "stale", 0L));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.review().get("open")).isEqualTo(2L);
        assertThat(check.blockers()).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-046 제출검사_전부맞음_제출가능")
    void 전부맞음() {
        record(shall(), FulfillmentStatus.FULFILLED);
        line("REQ-002", RequirementLevel.SHALL, "CLIENT_UPLOAD");
        givenLineNote("REQ-002", SubmissionDisposition.NOT_ANSWERED, ANALYZED_AT);
        given(bidAnalysisService.decisionConditions(bidRequestId))
                .willReturn(new BidAnalysisService.DecisionConditions(ANALYSIS_ID, List.of("조건 하나")));
        givenVerdict(Verdict.PASS);
        notes.add(SubmissionCheckNote.builder().bidRequestId(bidRequestId).targetType(SubmissionNoteTarget.DECISION_CONDITION)
                .targetKey(ANALYSIS_ID + ":0").disposition(SubmissionDisposition.RESOLVED).reason("해소")
                .noticeAnalyzedAt(ANALYZED_AT).decidedBy("admin").decidedAt(ANALYZED_AT).build());

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(check.submittable()).isTrue();
        assertThat(check.blockers()).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-047 제출검사_산출물그대로")
    void 산출물_그대로() {
        record(shall(), FulfillmentStatus.FULFILLED);
        givenVerdict(Verdict.PASS);

        service.check(bidRequestId);
        service.saveLineNote(bidRequestId, "REQ-001", SubmissionDisposition.APPLICABILITY_UNCONFIRMED, null, null, "admin");

        verify(fulfillmentMapRepository, never()).save(any());
        verify(verificationLogService, never()).recordLlm(any(), any(), any(), any(), any(), any(), any(), eq(1));
        verify(proposalService, never()).markDrafting(any());
        verify(noteRepository).findByBidRequestIdAndTargetTypeAndTargetKey(eq(bidRequestId), eq(SubmissionNoteTarget.REQ_LINE), anyString());
    }

    private void givenEvidencePlan(List<Map<String, Object>> evidence, String equivalenceReason) {
        Map<String, Object> row = new java.util.LinkedHashMap<>(Map.of("reqId", "REQ-001", "answerForm", "EVIDENCE",
                "evidence", evidence));
        if (equivalenceReason != null) row.put("equivalenceReason", equivalenceReason);
        if (evidence.isEmpty()) row.put("reason", "no registration on file");
        section.savePlan(Map.of("checklist", List.of(row)), ANALYZED_AT);
    }

    private static List<Map<String, Object>> onePage() {
        return List.of(Map.of("readingId", READING_ID.toString(), "pageFrom", 1, "pageTo", 1));
    }

    @Test
    @DisplayName("TC-DOC-484 제출검사_붙임있음_절판정따름")
    void 붙임있음_절판정따름() {
        shall();
        givenEvidencePlan(onePage(), null);
        givenVerdict(Verdict.PASS);

        assertThat(statusOfFirstLine()).isEqualTo("MET");
    }

    @Test
    @DisplayName("TC-DOC-485 제출검사_다른서류_동등여부확인")
    void 다른서류_동등여부확인() {
        shall();
        givenEvidencePlan(onePage(), "state license instead of federal registration");
        givenVerdict(Verdict.PASS);

        SubmissionCheckService.LineRow row = service.check(bidRequestId).lines().get(0);

        assertThat(List.of(row.status(), row.reason()))
                .containsExactly("EQUIVALENCE_CHECK", "state license instead of federal registration");
    }

    @Test
    @DisplayName("TC-DOC-486 제출검사_빈증빙_미충족")
    void 빈증빙_미충족() {
        shall();
        givenEvidencePlan(List.of(), null);
        givenVerdict(Verdict.PASS);

        SubmissionCheckService.LineRow row = service.check(bidRequestId).lines().get(0);

        assertThat(List.of(row.status(), row.reason())).containsExactly("NOT_MET", "EVIDENCE_NONE");
    }

    @Test
    @DisplayName("TC-DOC-487 제출검사_줄처리먼저")
    void 줄처리먼저() {
        shall();
        givenEvidencePlan(onePage(), "state license instead of federal registration");
        givenVerdict(Verdict.PASS);
        givenLineNote("REQ-001", SubmissionDisposition.EQUIVALENT, ANALYZED_AT);

        assertThat(statusOfFirstLine()).isEqualTo("EQUIVALENT");
    }

    // TC-COMP-080 ~ 086: 정부 양식 문서 절에만 걸린 줄은 그 절의 결과로 가른다 (CR-210 5차, BIZ-105)
    private ProposalSection governmentForm(String title, List<String> refs, Verdict verdict, String... sources) {
        ProposalSection form = ProposalSection.builder().title(title).requirementRefs(refs).build();
        ReflectionTestUtils.setField(form, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(form, "formSourceJson", new HashMap<>(Map.of("sourceFile", "Attachment_1.pdf",
                "pageFrom", 1, "pageTo", 1, "text", title + " Name: ____ Signature: ____")));
        List<Map<String, Object>> fills = new ArrayList<>();
        for (String source : sources) {
            fills.add(Map.of("anchor", "Name:", "kind", "TEXT", "value", "", "source", source));
        }
        ReflectionTestUtils.setField(form, "formFillsJson", fills);
        given(verificationLogService.findLatest(VerificationTargetType.PROPOSAL_SECTION, form.getId()))
                .willReturn(Optional.of(VerificationLog.builder().method(VerificationMethod.RULE).verdict(verdict).build()));
        given(formFillService.currentReasons(form)).willReturn(List.of());
        return form;
    }

    private void givenFormsDocument(ProposalSection... forms) {
        BidDocument document = BidDocument.builder().bidRequest(bidRequest).documentType(DocumentType.GOVERNMENT_FORMS).build();
        ReflectionTestUtils.setField(document, "id", UUID.randomUUID());
        ProposalChapter chapter = ProposalChapter.builder().documentId(document.getId()).build();
        ReflectionTestUtils.setField(chapter, "id", UUID.randomUUID());
        for (ProposalSection form : forms) {
            ReflectionTestUtils.setField(form, "chapterId", chapter.getId());
        }
        documents.add(document);
        given(proposalService.getTree(document.getId()))
                .willReturn(List.of(new ProposalService.ChapterWithSections(chapter, List.of(forms))));
    }

    private SubmissionCheckService.LineRow lineOf(SubmissionCheckService.Check check, String reqId) {
        return check.lines().stream().filter(l -> l.reqId().equals(reqId)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("IT-11-036 5 TC-COMP-080 제출검사_정부양식줄_양식절통과_고객칸없음_충족")
    void 정부양식줄_고객칸없음_충족() {
        line("REQ-030", RequirementLevel.SHALL, "SYSTEM_FORM");
        givenFormsDocument(governmentForm("SF 1449", List.of("REQ-030"), Verdict.PASS, "COMPANY", "NOTICE"));
        givenVerdict(Verdict.PASS);

        SubmissionCheckService.LineRow row = lineOf(service.check(bidRequestId), "REQ-030");

        assertThat(row.status()).isEqualTo("MET");
        assertThat(row.reason()).isNull();
    }

    @Test
    @DisplayName("TC-COMP-081 제출검사_정부양식줄_고객칸남음_고객작성필요_막지않음")
    void 정부양식줄_고객칸남음_고객작성필요() {
        givenAllClear();
        line("REQ-030", RequirementLevel.SHALL, "SYSTEM_FORM");
        givenFormsDocument(governmentForm("SF 1449", List.of("REQ-030"), Verdict.PASS, "COMPANY", "CLIENT"));

        SubmissionCheckService.Check check = service.check(bidRequestId);
        SubmissionCheckService.LineRow row = lineOf(check, "REQ-030");

        assertThat(row.status()).isEqualTo("CLIENT_INPUT");
        assertThat(row.reason()).isEqualTo("CLIENT_FIELDS_OPEN");
        assertThat(check.blockers()).extracting(SubmissionCheckService.Blocker::code).doesNotContain("LINE_CLIENT_INPUT");
        assertThat(check.submittable()).isTrue();
    }

    @Test
    @DisplayName("IT-11-037 2 TC-COMP-082 제출검사_정부양식줄_채움탈락_미충족")
    void 정부양식줄_채움탈락_미충족() {
        line("REQ-030", RequirementLevel.SHALL, "SYSTEM_FORM");
        givenFormsDocument(governmentForm("SF 1449", List.of("REQ-030"), Verdict.FAIL, "COMPANY"));
        givenVerdict(Verdict.PASS);

        SubmissionCheckService.LineRow row = lineOf(service.check(bidRequestId), "REQ-030");

        assertThat(row.status()).isEqualTo("NOT_MET");
        assertThat(row.reason()).isEqualTo("SECTION_FAILED");
    }

    @Test
    @DisplayName("IT-11-037 1 TC-COMP-083 제출검사_정부양식줄_지금출처로떨어짐_검증못함")
    void 정부양식줄_지금출처로떨어짐_검증못함() {
        line("REQ-030", RequirementLevel.SHALL, "SYSTEM_FORM");
        ProposalSection form = governmentForm("SF 1449", List.of("REQ-030"), Verdict.PASS, "COMPANY");
        given(formFillService.currentReasons(form)).willReturn(List.of("\"Name:\" 의 value 가 출처 COMPANY uei 의 값에 글자 그대로 없습니다"));
        givenFormsDocument(form);
        givenVerdict(Verdict.PASS);

        SubmissionCheckService.Check check = service.check(bidRequestId);
        SubmissionCheckService.LineRow row = lineOf(check, "REQ-030");

        assertThat(check.sections()).filteredOn(r -> r.sectionId().equals(form.getId()))
                .extracting(SubmissionCheckService.SectionRow::inputChanged).containsExactly(true);
        assertThat(row.status()).isEqualTo("UNVERIFIED");
        assertThat(row.reason()).isEqualTo("INPUT_CHANGED");
        assertThat(check.blockers()).extracting(SubmissionCheckService.Blocker::code).contains("INPUT_CHANGED");
    }

    @Test
    @DisplayName("TC-COMP-084 제출검사_정부양식줄_두절중하나고객칸_고객작성필요")
    void 정부양식줄_두절중하나고객칸() {
        line("REQ-030", RequirementLevel.SHALL, "SYSTEM_FORM");
        givenFormsDocument(governmentForm("FAR 52.204-24", List.of("REQ-030"), Verdict.PASS, "COMPANY"),
                governmentForm("FAR 52.204-26", List.of("REQ-030"), Verdict.PASS, "CLIENT"));
        givenVerdict(Verdict.PASS);

        assertThat(lineOf(service.check(bidRequestId), "REQ-030").status()).isEqualTo("CLIENT_INPUT");
    }

    @Test
    @DisplayName("IT-11-037 4 TC-COMP-085 제출검사_정부양식줄_관리자처리먼저")
    void 정부양식줄_관리자처리먼저() {
        line("REQ-030", RequirementLevel.SHALL, "SYSTEM_FORM");
        givenFormsDocument(governmentForm("SF 1449", List.of("REQ-030"), Verdict.PASS, "CLIENT"));
        givenVerdict(Verdict.PASS);
        givenLineNote("REQ-030", SubmissionDisposition.NOT_ANSWERED, ANALYZED_AT);

        assertThat(lineOf(service.check(bidRequestId), "REQ-030").status()).isEqualTo("NOT_ANSWERED");
    }

    @Test
    @DisplayName("IT-11-037 3 TC-COMP-086 제출검사_정부양식절과평가받는절함께_기록없음_확인안됨")
    void 정부양식절과평가받는절함께_확인안됨() {
        line("REQ-001", RequirementLevel.SHALL, "SYSTEM_FORM");
        givenFormsDocument(governmentForm("SF 1449", List.of("REQ-001"), Verdict.PASS, "COMPANY"));
        givenVerdict(Verdict.PASS);

        assertThat(lineOf(service.check(bidRequestId), "REQ-001").status()).isEqualTo("NOT_CHECKED");
    }

    @Test
    @DisplayName("TC-DOC-766 고객작성필요_답하지않은칸만셈")
    void 고객작성필요_답하지않은칸만셈() {
        line("REQ-030", RequirementLevel.SHALL, "SYSTEM_FORM");
        line("REQ-031", RequirementLevel.SHALL, "SYSTEM_FORM");
        String text = "Place: ____\nOwner: ____\nSignature: ____";
        ProposalSection answeredForm = clientForm("REQ-030", text, "Place:", "Owner:", "Signature:");
        ProposalSection openForm = clientForm("REQ-031", text + "\nPhone: ____", "Place:", "Owner:", "Signature:", "Phone:");
        givenFormsDocument(answeredForm, openForm);
        givenVerdict(Verdict.PASS);
        // 두 절의 첫 세 칸은 같은 파일의 같은 자리라 답 하나가 두 절에 모두 들어간다
        given(formFillService.answers(bidRequestId)).willReturn(Map.of(
                fieldKey(1, 6), answered(false), fieldKey(1, 16), answered(true)));

        SubmissionCheckService.Check check = service.check(bidRequestId);

        assertThat(lineOf(check, "REQ-030").status()).isEqualTo("MET");
        assertThat(lineOf(check, "REQ-031").status()).isEqualTo("CLIENT_INPUT");
    }

    private ProposalSection clientForm(String ref, String text, String... anchors) {
        ProposalSection form = governmentForm("SF 1449", List.of(ref), Verdict.PASS);
        ReflectionTestUtils.setField(form, "formSourceJson", new HashMap<>(Map.of("sourceFile", "Attachment_1.pdf",
                "pageFrom", 1, "pageTo", 1, "text", text)));
        List<Map<String, Object>> fills = new ArrayList<>();
        for (String anchor : anchors) {
            fills.add(Map.of("anchor", anchor, "kind", "TEXT", "value", "", "source", "CLIENT", "reason", "The offeror decides this"));
        }
        ReflectionTestUtils.setField(form, "formFillsJson", fills);
        return form;
    }

    /** 칸의 열쇠: 공고 파일 이름, 쪽, 그 쪽에서 값이 들어갈 자리 앞의 공백 아닌 글자 수 */
    private static String fieldKey(int page, int ahead) {
        return com.biddingagency.common.ContentHash.of(("Attachment_1.pdf\n" + page + "\n" + ahead)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static com.biddingagency.domain.bid.entity.BidFormInput answered(boolean leftBlank) {
        return com.biddingagency.domain.bid.entity.BidFormInput.builder()
                .inputType(com.biddingagency.domain.proposal.entity.FormInputType.BLANKS).slotCount(1)
                .leftBlank(leftBlank).valuesJson(leftBlank ? null : List.of("Osan")).build();
    }
}
