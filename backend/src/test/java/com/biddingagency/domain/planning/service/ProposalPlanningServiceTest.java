package com.biddingagency.domain.planning.service;

import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.TestHelper;
import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.AIWorkflowService;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.planning.ProposalPlanningException;
import com.biddingagency.domain.planning.ProposalPlanningException.BlockerReason;
import com.biddingagency.domain.planning.ProposalPlanningException.Reason;
import com.biddingagency.domain.planning.dto.ProposalPlanningDto.ConfirmBlocker;
import com.biddingagency.domain.planning.dto.ProposalPlanningDto.Overview;
import com.biddingagency.domain.planning.entity.PlanningStatus;
import com.biddingagency.domain.planning.entity.ProposalPlanning;
import com.biddingagency.domain.planning.repository.ProposalPlanningRepository;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.DocumentComposition;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;

/**
 * TC-DOC-372, 373, 379, 381 ~ 388, 390 ~ 394, 403, 413, 414, 423:
 * 기획 회차, 목차 확정 관문, 다시 기획, 섹션 기획서 저장 (CR-172, BID-DOC-011, BIZ-125 ~ 130)
 * TC-DOC-592: 정부 양식 문서의 걸리지 않은 양식 줄도 목차 확정을 막는다 (CR-210, BIZ-129)
 * TC-DOC-593, 594: 섹션 기획서의 execution.readingIds 를 절의 근거 서류에 더한다 (CR-210 3차, BIZ-160)
 */
@ExtendWith(MockitoExtension.class)
class ProposalPlanningServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    @Mock private ProposalPlanningRepository planningRepository;
    @Mock private BidRequestRepository bidRequestRepository;
    @Mock private BidDocumentService bidDocumentService;
    @Mock private ProposalService proposalService;
    @Mock private ComplianceService complianceService;
    @Mock private DocumentCompositionService documentCompositionService;
    @Mock private WinStrategyService winStrategyService;
    @Mock private BidAnalysisService analysisService;
    @Mock private AIWorkflowService aiWorkflowService;
    @Mock private DocumentPagesService documentPagesService;
    @Mock private DocumentReadingService documentReadingService;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-11T00:00:00Z"), SEOUL);
    private final LocalDateTime now = LocalDateTime.now(clock);
    private final List<ProposalPlanning> store = new ArrayList<>();
    private final UUID adminId = UUID.randomUUID();

    private ProposalPlanningService service;
    private BidRequest bid;
    private BidDocument cover;
    private BidDocument technical;
    private final List<ProposalSection> coverSections = new ArrayList<>();
    private final List<ProposalSection> technicalSections = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new ProposalPlanningService(planningRepository, bidRequestRepository, bidDocumentService, proposalService,
                complianceService, documentCompositionService, winStrategyService, analysisService, aiWorkflowService,
                documentPagesService, documentReadingService, clock);
        lenient().when(documentPagesService.pageInfo(any(), any())).thenReturn(SectionPlanValidatorTest.FILES);
        Opportunity opp = TestHelper.withId(Opportunity.builder().build());
        bid = TestHelper.withId(BidRequest.builder().opportunity(opp).state(BidRequestState.GENERATING)
                .stateHistory(new ArrayList<>()).build());
        cover = TestHelper.withId(BidDocument.builder().bidRequest(bid).documentType(DocumentType.COVER_LETTER).build());
        technical = TestHelper.withId(BidDocument.builder().bidRequest(bid).documentType(DocumentType.TECHNICAL_PROPOSAL).build());

        lenient().when(planningRepository.save(any(ProposalPlanning.class))).thenAnswer(inv -> {
            ProposalPlanning p = inv.getArgument(0);
            if (p.getId() == null) TestHelper.withId(p);
            store.add(p);
            return p;
        });
        lenient().when(planningRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bid.getId()))
                .thenAnswer(inv -> store.stream().max(Comparator.comparing(ProposalPlanning::getStartedAt)));
        lenient().when(planningRepository.findById(any()))
                .thenAnswer(inv -> store.stream().filter(p -> p.getId().equals(inv.getArgument(0))).findFirst());
        lenient().when(planningRepository.findByStatus(PlanningStatus.RUNNING))
                .thenAnswer(inv -> store.stream().filter(ProposalPlanning::isRunning).toList());
        lenient().when(bidRequestRepository.findByIdWithDetails(bid.getId())).thenReturn(Optional.of(bid));
        lenient().when(bidRequestRepository.findByIdForUpdate(bid.getId())).thenReturn(Optional.of(bid));
        lenient().when(documentCompositionService.compose(opp.getId()))
                .thenReturn(DocumentComposition.of(null, List.of(DocumentType.COVER_LETTER, DocumentType.TECHNICAL_PROPOSAL), false));
        lenient().when(documentCompositionService.noticeReady(any())).thenReturn(true);
        givenDocument(cover, coverSections);
        givenDocument(technical, technicalSections);
        lenient().when(bidDocumentService.findByBidRequest(bid.getId())).thenReturn(List.of(cover, technical));
    }

    // ─── 준비 ───────────────────────────────────────────────────────────

    private void givenDocument(BidDocument document, List<ProposalSection> sections) {
        ProposalChapter chapter = TestHelper.withId(ProposalChapter.builder().documentId(document.getId())
                .factorLabel("1").factorTitle("Technical").build());
        lenient().when(bidDocumentService.findOptionalByBidRequestAndType(bid.getId(), document.getDocumentType()))
                .thenReturn(Optional.of(document));
        lenient().when(bidDocumentService.findById(document.getId())).thenReturn(document);
        lenient().when(proposalService.getChapters(document.getId())).thenReturn(List.of(chapter));
        lenient().when(proposalService.getSections(chapter.getId())).thenReturn(sections);
        lenient().when(proposalService.getAllSections(document.getId())).thenReturn(sections);
    }

    private ProposalPlanning round(PlanningStatus status) {
        ProposalPlanning p = TestHelper.withId(ProposalPlanning.builder().bidRequestId(bid.getId()).status(status)
                .startedBy(adminId).startedAt(now.minusHours(1)).build());
        store.add(p);
        return p;
    }

    private BidRequest in(BidRequestState state) {
        bid.transitionTo(state, adminId, "admin@example.com", null);
        return bid;
    }

    private static Map<String, Object> outline(String... hotButtonIds) {
        Map<String, Object> outline = new LinkedHashMap<>();
        outline.put("pages", 2);
        outline.put("hotButtonIds", List.of(hotButtonIds));
        return outline;
    }

    /** 목차 전략표와 섹션 기획서를 다 갖춘 기술 제안서 절 */
    private ProposalSection completeSection(String label, String... hotButtonIds) {
        ProposalSection s = TestHelper.withId(ProposalSection.builder().subfactorLabel(label).title("Quality " + label)
                .outlineJson(outline(hotButtonIds)).build());
        s.savePlan(Map.of("topic", Map.of("sentence", "주제문")), now);
        technicalSections.add(s);
        return s;
    }

    private ProposalSection coverSection() {
        ProposalSection s = TestHelper.withId(ProposalSection.builder().title("Cover").build());
        coverSections.add(s);
        return s;
    }

    private void givenHotButtons(String... ids) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String id : ids) rows.add(Map.of("id", id, "title", "Hot Button " + id));
        lenient().when(winStrategyService.approvedForDesign(bid.getId())).thenReturn(Map.of("hotButtons", rows));
    }

    /** 확정 조건이 모두 맞는 확정 대기 회차 */
    private ProposalPlanning confirmable() {
        coverSection();
        completeSection("1.1", "HB-1");
        givenHotButtons("HB-1");
        return round(PlanningStatus.WAITING);
    }

    private List<ConfirmBlocker> blockers() {
        return service.overview(bid.getId()).confirmBlockers();
    }

    private ProposalPlanningException conflict(Runnable call) {
        try {
            call.run();
        } catch (ProposalPlanningException e) {
            return e;
        }
        throw new AssertionError("ProposalPlanningException 이 나지 않았습니다");
    }

    // ─── 기획 회차 ──────────────────────────────────────────────────────

    @Test
    @DisplayName("TC-DOC-372 문서작성중진입_기획회차시작_목차설계호출_절작성호출0")
    void 문서작성중진입_기획회차시작() {
        ProposalPlanning started = service.startForGenerating(bid.getId(), adminId);

        assertThat(List.<Object>of(store.size(), started.getStatus(), started.getStartedBy()))
                .containsExactly(1, PlanningStatus.RUNNING, adminId);
        then(aiWorkflowService).should().planDocumentsAsync(bid.getId(), started.getId());
        then(aiWorkflowService).should(never()).writeDocumentsAsync(any());
    }

    @Test
    @DisplayName("TC-DOC-373 기획끝_확정대기_끝난시각기록")
    void 기획끝_확정대기() {
        ProposalPlanning p = round(PlanningStatus.RUNNING);

        service.markWaiting(p.getId());

        assertThat(List.<Object>of(p.getStatus(), p.getFinishedAt())).containsExactly(PlanningStatus.WAITING, now);
    }

    @Test
    @DisplayName("TC-DOC-379 서버시작_기획중회차_기획실패")
    void 서버시작_기획중회차_기획실패() {
        ProposalPlanning p = round(PlanningStatus.RUNNING);

        service.failInterrupted();

        assertThat(List.<Object>of(p.getStatus(), p.getFailureReason()))
                .containsExactly(PlanningStatus.FAILED, "서버가 다시 시작되어 기획이 멈췄습니다");
    }

    // ─── 목차 확정 (BIZ-129) ────────────────────────────────────────────

    @Test
    @DisplayName("TC-DOC-381 확정대기_막는사유없음_확정_커밋뒤절작성시작")
    void 확정대기_막는사유없음_확정() {
        ProposalPlanning p = confirmable();

        service.confirm(bid.getId(), "목차 확인", adminId);

        assertThat(List.<Object>of(p.getStatus(), p.getConfirmedBy(), p.getConfirmedAt(), p.getConfirmNote()))
                .containsExactly(PlanningStatus.CONFIRMED, adminId, now, "목차 확인");
        then(aiWorkflowService).should().writeDocumentsAsync(bid.getId());
    }

    @Test
    @DisplayName("TC-DOC-382 확정_문서작성중아님_409_NOT_GENERATING")
    void 확정_문서작성중아님_409() {
        confirmable();
        in(BidRequestState.REVIEW);

        ProposalPlanningException e = conflict(() -> service.confirm(bid.getId(), null, adminId));

        assertThat(List.<Object>of(e.getStatus().value(), e.getCode(), e.getConfirmBlockers().get(0).reason()))
                .containsExactly(409, "PROPOSAL_PLANNING_NOT_CONFIRMABLE", BlockerReason.NOT_GENERATING);
        then(aiWorkflowService).should(never()).writeDocumentsAsync(any());
    }

    @Test
    @DisplayName("TC-DOC-383 확정_기획중_409_NOT_WAITING")
    void 확정_기획중_409() {
        round(PlanningStatus.RUNNING);

        ProposalPlanningException e = conflict(() -> service.confirm(bid.getId(), null, adminId));

        assertThat(e.getConfirmBlockers()).extracting(ConfirmBlocker::reason).containsExactly(BlockerReason.NOT_WAITING);
    }

    @Test
    @DisplayName("TC-DOC-384 확정_걸리지않은요구항목_막힘")
    void 확정_걸리지않은요구항목_막힘() {
        confirmable();
        given(complianceService.unassignedReqIds(technical.getId())).willReturn(List.of("REQ-005"));

        assertThat(blockers()).extracting(ConfirmBlocker::reason, ConfirmBlocker::documentType, ConfirmBlocker::targets)
                .containsExactly(tuple(BlockerReason.REQ_UNASSIGNED, DocumentType.TECHNICAL_PROPOSAL, List.of("REQ-005")));
    }

    @Test
    @DisplayName("TC-DOC-385 확정_배정안된HotButton_막힘")
    void 확정_배정안된HotButton_막힘() {
        coverSection();
        completeSection("1.1", "HB-1");
        completeSection("1.2", "HB-2");
        givenHotButtons("HB-1", "HB-2", "HB-3");
        round(PlanningStatus.WAITING);

        assertThat(blockers()).extracting(ConfirmBlocker::reason, ConfirmBlocker::targets)
                .containsExactly(tuple(BlockerReason.HOT_BUTTON_UNASSIGNED, List.of("HB-3")));
    }

    @Test
    @DisplayName("TC-DOC-386 확정_목차전략표없는절_막힘")
    void 확정_목차전략표없는절_막힘() {
        confirmable();
        ProposalSection noOutline = TestHelper.withId(ProposalSection.builder().subfactorLabel("1.2").title("Staffing").build());
        noOutline.savePlan(Map.of("topic", Map.of("sentence", "주제문")), now);
        technicalSections.add(noOutline);

        assertThat(blockers()).extracting(ConfirmBlocker::reason, ConfirmBlocker::targets)
                .containsExactly(tuple(BlockerReason.OUTLINE_MISSING, List.of("1.2 Staffing")));
    }

    @Test
    @DisplayName("TC-DOC-387 확정_섹션기획서없는절_막힘")
    void 확정_섹션기획서없는절_막힘() {
        confirmable();
        technicalSections.add(TestHelper.withId(ProposalSection.builder().subfactorLabel("1.2").title("Staffing")
                .outlineJson(outline("HB-1")).build()));

        assertThat(blockers()).extracting(ConfirmBlocker::reason, ConfirmBlocker::targets)
                .containsExactly(tuple(BlockerReason.PLAN_MISSING, List.of("1.2 Staffing")));
    }

    @Test
    @DisplayName("TC-DOC-388 확정_평가받지않는문서_기획서없어도됨")
    void 확정_평가받지않는문서_기획서없어도됨() {
        confirmable();

        Overview overview = service.overview(bid.getId());

        assertThat(List.<Object>of(overview.confirmable(), overview.confirmBlockers())).containsExactly(true, List.of());
    }

    @Test
    @DisplayName("TC-DOC-592 목차확정_정부양식문서걸리지않은양식줄_막음")
    void 목차확정_정부양식문서걸리지않은양식줄_막음() {
        BidDocument forms = TestHelper.withId(BidDocument.builder().bidRequest(bid).documentType(DocumentType.GOVERNMENT_FORMS).build());
        givenDocument(forms, List.of(TestHelper.withId(ProposalSection.builder().title("52.204-24").build())));
        lenient().when(documentCompositionService.compose(bid.getOpportunity().getId())).thenReturn(DocumentComposition.of(
                null, List.of(DocumentType.COVER_LETTER, DocumentType.TECHNICAL_PROPOSAL), true));
        given(complianceService.unassignedReqIds(forms.getId())).willReturn(List.of("REQ-016"));
        given(complianceService.unassignedReqIds(technical.getId())).willReturn(List.of());
        confirmable();

        assertThat(blockers()).extracting(ConfirmBlocker::reason, ConfirmBlocker::documentType, ConfirmBlocker::targets)
                .containsExactly(tuple(BlockerReason.REQ_UNASSIGNED, DocumentType.GOVERNMENT_FORMS, List.of("REQ-016")));
    }

    // ─── 다시 기획 (BIZ-130) ────────────────────────────────────────────

    @Test
    @DisplayName("TC-DOC-390 다시기획_확정대기_새회차_지시저장_커밋뒤목차설계")
    void 다시기획_확정대기_새회차() {
        round(PlanningStatus.WAITING);

        Overview overview = service.rerun(bid.getId(), "  기술 제안서 2장을 더 짧게  ", adminId);

        assertThat(List.<Object>of(store.size(), overview.planning().status(), overview.planning().instruction()))
                .containsExactly(2, PlanningStatus.RUNNING, "기술 제안서 2장을 더 짧게");
        then(aiWorkflowService).should().planDocumentsAsync(bid.getId(), overview.planning().planningId());
    }

    @Test
    @DisplayName("TC-DOC-391 다시기획_기획중_409_RUNNING")
    void 다시기획_기획중_409() {
        round(PlanningStatus.RUNNING);

        ProposalPlanningException e = conflict(() -> service.rerun(bid.getId(), null, adminId));

        assertThat(List.<Object>of(e.getStatus().value(), e.getCode(), e.getReason()))
                .containsExactly(409, "PROPOSAL_PLANNING_NOT_ALLOWED", Reason.RUNNING);
    }

    @Test
    @DisplayName("TC-DOC-392 다시기획_확정됨_409_CONFIRMED")
    void 다시기획_확정됨_409() {
        round(PlanningStatus.CONFIRMED);

        assertThat(conflict(() -> service.rerun(bid.getId(), null, adminId)).getReason()).isEqualTo(Reason.CONFIRMED);
    }

    @Test
    @DisplayName("TC-DOC-393 다시기획_회차없는문서작성중건_시작")
    void 다시기획_회차없는문서작성중건_시작() {
        Overview overview = service.rerun(bid.getId(), null, adminId);

        assertThat(List.<Object>of(store.size(), overview.planning().status())).containsExactly(1, PlanningStatus.RUNNING);
    }

    @Test
    @DisplayName("IT-10-155 3 TC-DOC-605 목차_분석끝난공고문없음_다시기획과확정막음_절작성시작안함")
    void 목차_분석끝난공고문없음_다시기획과확정막음() {
        ProposalPlanning p = confirmable();
        given(documentCompositionService.noticeReady(bid.getOpportunity().getId())).willReturn(false);

        Overview overview = service.overview(bid.getId());
        ProposalPlanningException confirm = conflict(() -> service.confirm(bid.getId(), null, adminId));
        ProposalPlanningException rerun = conflict(() -> service.rerun(bid.getId(), null, adminId));

        assertThat(overview.rerunBlockers()).containsExactly(Reason.NOTICE_NOT_READY);
        assertThat(overview.confirmBlockers()).extracting(ConfirmBlocker::reason).containsExactly(BlockerReason.NOTICE_NOT_READY);
        assertThat(confirm.getConfirmBlockers()).extracting(ConfirmBlocker::reason).containsExactly(BlockerReason.NOTICE_NOT_READY);
        assertThat(rerun.getReason()).isEqualTo(Reason.NOTICE_NOT_READY);
        assertThat(p.getStatus()).isEqualTo(PlanningStatus.WAITING);
        then(aiWorkflowService).should(never()).writeDocumentsAsync(any());
        then(aiWorkflowService).should(never()).planDocumentsAsync(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-394 다시기획_문서작성중아님_409_NOT_GENERATING")
    void 다시기획_문서작성중아님_409() {
        in(BidRequestState.ANALYZING);

        assertThat(conflict(() -> service.rerun(bid.getId(), null, adminId)).getReason()).isEqualTo(Reason.NOT_GENERATING);
        then(aiWorkflowService).should(never()).planDocumentsAsync(any(), any());
    }

    // ─── 섹션 기획서 저장 (BIZ-128) ─────────────────────────────────────

    private ProposalSection plannable(String label) {
        return plannable(label, SectionPlanValidatorTest.READINGS);
    }

    private ProposalSection plannable(String label, List<String> sourceReadingIds) {
        ProposalSection s = TestHelper.withId(ProposalSection.builder().subfactorLabel(label).title("Quality " + label)
                .requirementRefs(SectionPlanValidatorTest.REFS).sourceReadingIds(sourceReadingIds)
                .outlineJson(outline()).build());
        technicalSections.add(s);
        List<Map<String, Object>> requirements = new ArrayList<>();
        SectionPlanValidatorTest.DEFAULTS.forEach((reqId, form) -> requirements.add(Map.of("reqId", reqId, "answerFormDefault", form.name())));
        lenient().when(complianceService.sectionRequirements(technical.getId(), s)).thenReturn(requirements);
        return s;
    }

    private static Map<String, Object> entry(ProposalSection section, Map<String, Object> plan) {
        return Map.of("sectionId", section.getId().toString(), "plan", plan);
    }

    @Test
    @DisplayName("TC-DOC-403 기획서저장_검사통과_저장")
    @SuppressWarnings("unchecked")
    void 기획서저장_검사통과_저장() {
        round(PlanningStatus.RUNNING);
        ProposalSection s = plannable("1.1");

        Map<String, Object> result = service.saveSectionPlans(technical.getId(), List.of(entry(s, SectionPlanValidatorTest.fullPlan())));

        assertThat(List.<Object>of(result.get("saved"), s.hasPlan(), s.getPlannedAt()))
                .containsExactly(List.of(s.getId().toString()), true, now);
    }

    @Test
    @DisplayName("TC-DOC-488 기획서저장_증빙줄_서버가파일이름실음")
    @SuppressWarnings("unchecked")
    void 기획서저장_증빙줄_서버가파일이름실음() {
        round(PlanningStatus.RUNNING);
        ProposalSection s = plannable("1.1");
        Map<String, Object> plan = SectionPlanValidatorTest.fullPlan();
        Map<String, Object> evidence = SectionPlanValidatorTest.evidence("R-1", 2, 3);
        evidence.put("fileName", "written-by-ai.pdf");
        ((Map<String, Object>) ((List<?>) plan.get("checklist")).get(2)).put("evidence", List.of(evidence));

        service.saveSectionPlans(technical.getId(), List.of(entry(s, plan)));

        assertThat(((Map<String, Object>) ((List<?>) s.getPlanJson().get("checklist")).get(2)).get("evidence"))
                .isEqualTo(List.of(Map.of("readingId", "R-1", "fileName", "registration.pdf", "pageFrom", 2, "pageTo", 3)));
    }

    @Test
    @DisplayName("IT-10-149 1 TC-DOC-593 섹션기획_다른읽은서류_저장하고절근거서류에더함")
    void 섹션기획_다른읽은서류_저장하고절근거서류에더함() {
        round(PlanningStatus.RUNNING);
        ProposalSection s = plannable("1.1", List.of());
        given(documentReadingService.doneReadingNames(bid.getId())).willReturn(SectionPlanValidatorTest.DONE);

        Map<String, Object> result = service.saveSectionPlans(technical.getId(), List.of(entry(s, SectionPlanValidatorTest.fullPlan())));

        assertThat(List.<Object>of(result.get("saved"), s.getSourceReadingIds()))
                .containsExactly(List.of(s.getId().toString()), List.of("R-1"));
    }

    @Test
    @DisplayName("IT-10-149 2 TC-DOC-594 섹션기획_읽지않은서류다른건서류_거부")
    @SuppressWarnings("unchecked")
    void 섹션기획_읽지않은서류다른건서류_거부() {
        round(PlanningStatus.RUNNING);
        ProposalSection reading = plannable("1.1", List.of());
        ProposalSection other = plannable("1.2", List.of());
        given(documentReadingService.doneReadingNames(bid.getId())).willReturn(SectionPlanValidatorTest.DONE);
        Map<String, Object> readingPlan = SectionPlanValidatorTest.fullPlan();
        ((Map<String, Object>) readingPlan.get("execution")).put("readingIds", List.of("R-1", "R-READING"));
        Map<String, Object> otherPlan = SectionPlanValidatorTest.fullPlan();
        ((Map<String, Object>) otherPlan.get("execution")).put("readingIds", List.of("R-1", "X-OTHER-BID"));

        Map<String, Object> result = service.saveSectionPlans(technical.getId(),
                List.of(entry(reading, readingPlan), entry(other, otherPlan)));

        assertThat(List.<Object>of(((List<Map<String, Object>>) result.get("rejected")).stream().map(r -> r.get("reasons")).toList(),
                reading.getSourceReadingIds(), other.getSourceReadingIds(), reading.hasPlan()))
                .containsExactly(List.of(List.of("execution.readingIds: 이 건의 읽은 고객 서류가 아닙니다: R-READING"),
                        List.of("execution.readingIds: 이 건의 읽은 고객 서류가 아닙니다: X-OTHER-BID")), List.of(), List.of(), false);
    }

    @Test
    @DisplayName("TC-DOC-413 기획서저장_일부거부_통과한절만저장")
    @SuppressWarnings("unchecked")
    void 기획서저장_일부거부_통과한절만저장() {
        round(PlanningStatus.RUNNING);
        ProposalSection a = plannable("1.1");
        ProposalSection b = plannable("1.2");
        ProposalSection c = plannable("1.3");
        Map<String, Object> broken = SectionPlanValidatorTest.fullPlan();
        broken.put("topic", Map.of("sentence", ""));

        Map<String, Object> result = service.saveSectionPlans(technical.getId(), List.of(
                entry(a, SectionPlanValidatorTest.fullPlan()), entry(b, broken), entry(c, SectionPlanValidatorTest.fullPlan())));

        assertThat(List.<Object>of(((List<?>) result.get("saved")).size(),
                ((List<Map<String, Object>>) result.get("rejected")).get(0).get("sectionId"), result.get("remaining")))
                .containsExactly(2, b.getId().toString(), List.of(b.getId().toString()));
    }

    @Test
    @DisplayName("TC-DOC-414 기획서저장_기획중아님_전부거부")
    void 기획서저장_기획중아님_전부거부() {
        round(PlanningStatus.WAITING);
        ProposalSection s = plannable("1.1");

        Map<String, Object> result = service.saveSectionPlans(technical.getId(), List.of(entry(s, SectionPlanValidatorTest.fullPlan())));

        assertThat(List.<Object>of(result.get("saved"), ((List<?>) result.get("rejected")).size(), s.hasPlan()))
                .containsExactly(List.of(), 1, false);
    }

    // TC-DOC-782, 784, 786, 787: 절을 쓰기 전 확인이 다시 기획하는 절 (CR-233, BIZ-128, BIZ-160, BIZ-178)

    private static final String NOT_RUNNING = "입찰 건의 지금 기획 회차가 기획 중이 아닙니다. 저장하지 않았습니다";

    @Test
    @DisplayName("TC-DOC-782 기획서저장_근거서류에서없는서류빠짐")
    @SuppressWarnings("unchecked")
    void 기획서저장_근거서류에서없는서류빠짐() {
        round(PlanningStatus.RUNNING);
        ProposalSection s = plannable("1.1", List.of("R-OLD", "R-1", "R-2"));
        given(documentReadingService.doneReadingNames(bid.getId())).willReturn(SectionPlanValidatorTest.DONE);
        Map<String, Object> plan = SectionPlanValidatorTest.fullPlan();
        ((Map<String, Object>) plan.get("execution")).put("readingIds", List.of("R-9"));

        service.saveSectionPlans(technical.getId(), List.of(entry(s, plan)));

        assertThat(s.getSourceReadingIds()).containsExactly("R-1", "R-2", "R-9");
    }

    @Test
    @DisplayName("TC-DOC-784 기획서저장_확정회차_작성중이고없는서류_저장")
    void 기획서저장_확정회차_작성중이고없는서류_저장() {
        ProposalPlanning confirmed = round(PlanningStatus.CONFIRMED);
        ProposalSection s = plannable("1.1", List.of("R-OLD", "R-1", "R-2"));
        s.markDrafting();
        given(documentReadingService.doneReadingNames(bid.getId())).willReturn(SectionPlanValidatorTest.DONE);

        Map<String, Object> result = service.saveSectionPlans(technical.getId(), List.of(entry(s, SectionPlanValidatorTest.fullPlan())));

        assertThat(List.<Object>of(result.get("saved"), confirmed.getStatus()))
                .containsExactly(List.of(s.getId().toString()), PlanningStatus.CONFIRMED);
    }

    @Test
    @DisplayName("TC-DOC-786 기획서저장_확정회차_작성중아님_거부")
    @SuppressWarnings("unchecked")
    void 기획서저장_확정회차_작성중아님_거부() {
        round(PlanningStatus.CONFIRMED);
        ProposalSection s = plannable("1.1", List.of("R-OLD", "R-1", "R-2"));
        s.markDrafting();
        s.markDrafted();
        given(documentReadingService.doneReadingNames(bid.getId())).willReturn(SectionPlanValidatorTest.DONE);

        Map<String, Object> result = service.saveSectionPlans(technical.getId(), List.of(entry(s, SectionPlanValidatorTest.fullPlan())));

        assertThat(((List<Map<String, Object>>) result.get("rejected")).get(0).get("reasons")).isEqualTo(List.of(NOT_RUNNING));
    }

    @Test
    @DisplayName("TC-DOC-787 기획서저장_확정회차_없는서류없음_거부")
    @SuppressWarnings("unchecked")
    void 기획서저장_확정회차_없는서류없음_거부() {
        round(PlanningStatus.CONFIRMED);
        ProposalSection s = plannable("1.1", List.of("R-1", "R-2"));
        s.markDrafting();
        given(documentReadingService.doneReadingNames(bid.getId())).willReturn(SectionPlanValidatorTest.DONE);

        Map<String, Object> result = service.saveSectionPlans(technical.getId(), List.of(entry(s, SectionPlanValidatorTest.fullPlan())));

        assertThat(((List<Map<String, Object>>) result.get("rejected")).get(0).get("reasons")).isEqualTo(List.of(NOT_RUNNING));
    }

    // ─── 조회 ───────────────────────────────────────────────────────────

    @Test
    @DisplayName("TC-DOC-423 조회_회차없음_문서작성중_문서구성")
    void 조회_회차없음_문서작성중_문서구성() {
        Overview overview = service.overview(bid.getId());

        assertThat(List.<Object>of(overview.planning() == null,
                overview.documents().stream().map(d -> d.documentType()).toList(), overview.canRerun()))
                .containsExactly(true, List.of(DocumentType.COVER_LETTER, DocumentType.TECHNICAL_PROPOSAL), true);
    }
}
