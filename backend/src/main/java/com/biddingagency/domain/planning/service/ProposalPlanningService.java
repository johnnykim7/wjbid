package com.biddingagency.domain.planning.service;

import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.AIWorkflowService;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.planning.ProposalPlanningException;
import com.biddingagency.domain.planning.ProposalPlanningException.BlockerReason;
import com.biddingagency.domain.planning.ProposalPlanningException.Reason;
import com.biddingagency.domain.planning.dto.ProposalPlanningDto.Chapter;
import com.biddingagency.domain.planning.dto.ProposalPlanningDto.ConfirmBlocker;
import com.biddingagency.domain.planning.dto.ProposalPlanningDto.Document;
import com.biddingagency.domain.planning.dto.ProposalPlanningDto.Overview;
import com.biddingagency.domain.planning.dto.ProposalPlanningDto.Planning;
import com.biddingagency.domain.planning.dto.ProposalPlanningDto.Section;
import com.biddingagency.domain.planning.entity.AnswerForm;
import com.biddingagency.domain.planning.entity.GraphicType;
import com.biddingagency.domain.planning.entity.PlanningStatus;
import com.biddingagency.domain.planning.entity.ProposalPlanning;
import com.biddingagency.domain.planning.repository.ProposalPlanningRepository;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.EvidenceAttachService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.biddingagency.domain.reading.service.DocumentPagesService.PageInfo;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 목차와 절 기획 (CR-172, BID-DOC-011, BIZ-125~131).
 *
 * 문서 작성 중에 들어가면 기획 회차를 시작하고, 워크플로우가 문서마다 목차 전략표와 섹션 기획서를 저장한다.
 * 관리자가 목차를 확정해야 절 작성을 시작한다. 수정은 다시 기획 지시로 새 회차를 실행한다.
 * Aimbase 호출과 기다림은 {@link AIWorkflowService} 가 맡는다.
 */
@Slf4j
@Service
public class ProposalPlanningService {

    public static final String RESTART_REASON = "서버가 다시 시작되어 기획이 멈췄습니다";
    /** 섹션 기획서는 절 세 개씩 쓴다(스킬 05 의 작성 단위) */
    public static final int SECTIONS_PER_RUN = 3;
    private static final String NOT_RUNNING = "입찰 건의 지금 기획 회차가 기획 중이 아닙니다. 저장하지 않았습니다";

    private final ProposalPlanningRepository planningRepository;
    private final BidRequestRepository bidRequestRepository;
    private final BidDocumentService bidDocumentService;
    private final ProposalService proposalService;
    private final ComplianceService complianceService;
    private final DocumentCompositionService documentCompositionService;
    private final WinStrategyService winStrategyService;
    private final BidAnalysisService analysisService;
    private final AIWorkflowService aiWorkflowService;
    private final DocumentPagesService documentPagesService;
    private final DocumentReadingService documentReadingService;
    private final Clock clock;

    public ProposalPlanningService(ProposalPlanningRepository planningRepository,
                                   BidRequestRepository bidRequestRepository,
                                   BidDocumentService bidDocumentService,
                                   ProposalService proposalService,
                                   ComplianceService complianceService,
                                   DocumentCompositionService documentCompositionService,
                                   WinStrategyService winStrategyService,
                                   BidAnalysisService analysisService,
                                   @Lazy AIWorkflowService aiWorkflowService,
                                   DocumentPagesService documentPagesService,
                                   DocumentReadingService documentReadingService,
                                   Clock clock) {
        this.planningRepository = planningRepository;
        this.bidRequestRepository = bidRequestRepository;
        this.bidDocumentService = bidDocumentService;
        this.proposalService = proposalService;
        this.complianceService = complianceService;
        this.documentCompositionService = documentCompositionService;
        this.winStrategyService = winStrategyService;
        this.analysisService = analysisService;
        this.aiWorkflowService = aiWorkflowService;
        this.documentPagesService = documentPagesService;
        this.documentReadingService = documentReadingService;
        this.clock = clock;
    }

    // ─── 문서 작성 중 진입 ───────────────────────────────────────────────

    /** BIZ-125: 문서 작성 중으로 전환한 트랜잭션 안에서 불린다. 커밋 뒤에 목차 설계와 절 기획을 시작한다 */
    @Transactional
    public ProposalPlanning startForGenerating(UUID bidRequestId, UUID adminId) {
        ProposalPlanning started = start(bidRequestId, adminId, null);
        log.info("[CR-172] 문서 작성 중 진입, 기획 시작: bidRequest={}, planning={}", bidRequestId, started.getId());
        return started;
    }

    // ─── 관리자 화면 ─────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Overview overview(UUID bidRequestId) {
        return overviewOf(bidRequest(bidRequestId));
    }

    /** BIZ-129: 확정 조건이 모두 맞아야 확정하고, 커밋 뒤에 문서마다 절 작성, 절 검증, 묶기를 시작한다 */
    @Transactional
    public Overview confirm(UUID bidRequestId, String note, UUID adminId) {
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        ProposalPlanning current = current(bidRequestId);
        List<ConfirmBlocker> blockers = confirmBlockers(bidRequest, current);
        if (!blockers.isEmpty()) {
            throw ProposalPlanningException.notConfirmable(blockers);
        }
        current.confirm(adminId, blankToNull(note), now());
        afterCommit(() -> aiWorkflowService.writeDocumentsAsync(bidRequestId));
        log.info("[CR-172] 목차 확정: bidRequest={}, planning={}, admin={}", bidRequestId, current.getId(), adminId);
        return overviewOf(bidRequest);
    }

    /** BIZ-130: 문서 작성 중이고 지금 회차가 없거나 확정 대기, 기획 실패일 때만 새 회차를 시작한다 */
    @Transactional
    public Overview rerun(UUID bidRequestId, String instruction, UUID adminId) {
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        List<Reason> blockers = rerunBlockers(bidRequest, current(bidRequestId));
        if (!blockers.isEmpty()) {
            throw ProposalPlanningException.notAllowed(blockers.get(0));
        }
        ProposalPlanning started = start(bidRequestId, adminId, blankToNull(instruction));
        log.info("[CR-172] 다시 기획: bidRequest={}, planning={}", bidRequestId, started.getId());
        return overviewOf(bidRequest);
    }

    // ─── 워크플로우 진행 ─────────────────────────────────────────────────

    @Transactional
    public void markWaiting(UUID planningId) {
        planningRepository.findById(planningId).filter(ProposalPlanning::isRunning).ifPresent(p -> {
            p.markWaiting(now());
            log.info("[CR-172] 기획 끝, 확정 대기: planning={}", planningId);
        });
    }

    @Transactional
    public void markFailed(UUID planningId, String reason) {
        planningRepository.findById(planningId).filter(ProposalPlanning::isRunning).ifPresent(p -> {
            p.markFailed(reason, now());
            log.warn("[CR-172] 기획 실패: planning={}, 사유={}", planningId, reason);
        });
    }

    /** 회차가 아직 기획 중인지. 비동기 작업이 단계마다 본다 */
    @Transactional(readOnly = true)
    public boolean isRunning(UUID planningId) {
        return planningRepository.findById(planningId).map(ProposalPlanning::isRunning).orElse(false);
    }

    /** BIZ-125: 서버가 뜰 때 기획 중인 회차는 이어 갈 작업이 없으므로 기획 실패로 둔다 */
    @Transactional
    public int failInterrupted() {
        List<ProposalPlanning> running = planningRepository.findByStatus(PlanningStatus.RUNNING);
        running.forEach(p -> p.markFailed(RESTART_REASON, now()));
        return running.size();
    }

    // ─── 서버 도구 ───────────────────────────────────────────────────────

    /** BIZ-130: 목차 설계와 절 기획 입력의 instruction. 지금 회차의 다시 기획 지시이고 없으면 null 이다 */
    @Transactional(readOnly = true)
    public String currentInstruction(UUID bidRequestId) {
        return planningRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bidRequestId)
                .map(ProposalPlanning::getInstruction).orElse(null);
    }

    /** 목차 저장과 섹션 기획서 저장은 기획 중인 지금 회차의 문서에만 된다(BIZ-125, 128) */
    @Transactional(readOnly = true)
    public void requireRunning(UUID bidRequestId) {
        if (!currentRunning(bidRequestId)) {
            throw new IllegalArgumentException(NOT_RUNNING);
        }
    }

    /** 승인된 지금 수주 전략의 Hot Button id. 승인된 전략이 없으면 비어 있다 */
    @Transactional(readOnly = true)
    public List<String> hotButtonIds(UUID bidRequestId) {
        Map<String, Object> strategy = winStrategyService.approvedForDesign(bidRequestId);
        List<String> ids = new ArrayList<>();
        if (strategy != null && strategy.get("hotButtons") instanceof List<?> rows) {
            for (Object row : rows) {
                if (row instanceof Map<?, ?> h && h.get("id") != null) {
                    ids.add(h.get("id").toString());
                }
            }
        }
        return ids;
    }

    /** BIZ-126: 승인된 전략의 Hot Button 가운데 입찰 건의 어느 평가받는 문서의 목차 전략표에도 없는 것 */
    @Transactional(readOnly = true)
    public List<String> unassignedHotButtonIds(UUID bidRequestId) {
        Set<String> assigned = new HashSet<>();
        for (BidDocument document : bidDocumentService.findByBidRequest(bidRequestId)) {
            if (!document.getDocumentType().isEvaluated()) {
                continue;
            }
            for (ProposalSection section : proposalService.getAllSections(document.getId())) {
                assigned.addAll(outlineHotButtons(section.getOutlineJson()));
            }
        }
        return hotButtonIds(bidRequestId).stream().filter(id -> !assigned.contains(id)).toList();
    }

    /** 문서의 절, 장 순서와 절 순서 */
    @Transactional(readOnly = true)
    public List<ProposalSection> orderedSections(UUID documentId) {
        List<ProposalSection> sections = new ArrayList<>();
        for (ProposalChapter chapter : proposalService.getChapters(documentId)) {
            sections.addAll(proposalService.getSections(chapter.getId()));
        }
        return sections;
    }

    /**
     * BIZ-128: 절마다 저장 검사를 하고 통과한 절만 저장한다. 기획 중인 지금 회차가 아니면 전부 거부한다.
     *
     * @param plans 절마다 {sectionId, plan}
     * @return saved[sectionId], rejected[{sectionId, reasons[]}], remaining[sectionId]
     */
    @Transactional
    public Map<String, Object> saveSectionPlans(UUID documentId, List<Map<String, Object>> plans) {
        BidDocument document = bidDocumentService.findById(documentId);
        UUID bidRequestId = document.getBidRequest().getId();
        boolean running = currentRunning(bidRequestId);
        String notEvaluated = document.getDocumentType().isEvaluated() ? null
                : "평가받지 않는 문서(" + document.getDocumentType().name() + ")는 섹션 기획서를 두지 않습니다";
        List<ProposalSection> sections = orderedSections(documentId);
        Map<String, ProposalSection> byId = new HashMap<>();
        sections.forEach(s -> byId.put(s.getId().toString(), s));

        Map<String, String> doneReadings = notEvaluated != null ? Map.of()
                : documentReadingService.doneReadingNames(bidRequestId);
        // BIZ-178: 기획 중인 회차가 아니면 절을 쓰기 전 확인이 다시 기획하는 절만 받는다
        List<String> refusals = new ArrayList<>();
        List<Map<String, Object>> accepted = new ArrayList<>();
        for (Map<String, Object> entry : plans) {
            ProposalSection section = byId.get(sectionIdOf(entry));
            boolean replanning = section != null && isReplanning(section, doneReadings.keySet());
            String refusal = !running && !replanning ? NOT_RUNNING : notEvaluated;
            refusals.add(refusal);
            if (refusal == null) {
                accepted.add(entry);
            }
        }
        Map<String, PageInfo> files = accepted.isEmpty() ? Map.of()
                : documentPagesService.pageInfo(bidRequestId, evidenceReadingIds(accepted));

        List<String> saved = new ArrayList<>();
        List<Map<String, Object>> rejected = new ArrayList<>();
        for (int i = 0; i < plans.size(); i++) {
            Map<String, Object> entry = plans.get(i);
            String sectionId = sectionIdOf(entry);
            ProposalSection section = byId.get(sectionId);
            String refusal = refusals.get(i);
            List<String> reasons;
            if (refusal != null) {
                reasons = List.of(refusal);
            } else if (section == null) {
                reasons = List.of("이 문서의 절이 아닙니다");
            } else if (section.isLocked()) {
                reasons = List.of("잠긴 절입니다");
            } else {
                reasons = SectionPlanValidator.validate(map(entry.get("plan")), section.getRequirementRefs(),
                        answerFormDefaults(documentId, section), section.getSourceReadingIds(), doneReadings,
                        pagesOf(section.getOutlineJson()), files);
            }
            if (reasons.isEmpty()) {
                Map<String, Object> plan = map(entry.get("plan"));
                section.savePlan(normalized(plan, files), now());
                // BIZ-160, 178: 새 기획의 붙일 서류는 지금 서류라 여기서 빠지는 것은 바뀌거나 지워진 근거 서류뿐이다
                section.removeSourceReadings(missingReadings(section, doneReadings.keySet()));
                section.addSourceReadings(SectionPlanValidator.executionReadingIds(plan));
                saved.add(sectionId);
            } else {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("sectionId", sectionId);
                r.put("reasons", reasons);
                rejected.add(r);
            }
        }
        Set<String> savedNow = new HashSet<>(saved);
        List<String> remaining = sections.stream()
                .filter(s -> !s.hasPlan() && !savedNow.contains(s.getId().toString()))
                .map(s -> s.getId().toString())
                .toList();
        log.info("[CR-172] 섹션 기획서 저장: document={}, saved={}, rejected={}, remaining={}",
                documentId, saved.size(), rejected.size(), remaining.size());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documentId", documentId.toString());
        result.put("saved", saved);
        result.put("rejected", rejected);
        result.put("remaining", remaining);
        return result;
    }

    private static String sectionIdOf(Map<String, Object> entry) {
        return entry.get("sectionId") == null ? null : entry.get("sectionId").toString();
    }

    /** BIZ-178: 절의 근거 서류와 섹션 기획서 증빙 줄의 붙일 서류 readingId */
    public static Set<String> referencedReadings(ProposalSection section) {
        Set<String> ids = new LinkedHashSet<>();
        if (section.getSourceReadingIds() != null) {
            ids.addAll(section.getSourceReadingIds());
        }
        Map<String, Map<String, Object>> lines = EvidenceAttachService.evidenceLines(section.getPlanJson());
        if (lines != null) {
            lines.values().forEach(line -> EvidenceAttachService.items(line).forEach(item -> {
                if (item.get("readingId") != null) {
                    ids.add(item.get("readingId").toString());
                }
            }));
        }
        return ids;
    }

    /** BIZ-178: 절이 가리키는 서류 가운데 지금 이 건의 읽음 서류(current)에 없는 것. 고객이 바꾸거나 지웠거나 만료된 서류다 */
    public static Set<String> missingReadings(ProposalSection section, Set<String> current) {
        Set<String> missing = new LinkedHashSet<>(referencedReadings(section));
        missing.removeAll(current);
        return missing;
    }

    /** BIZ-178: 기획 중인 회차가 아니어도 섹션 기획서를 받는 절. 절을 쓰기 전 확인이 작성 중으로 두고 다시 기획하는 절이다 */
    static boolean isReplanning(ProposalSection section, Set<String> current) {
        return section.getStatus() == SectionStatus.DRAFTING && !missingReadings(section, current).isEmpty();
    }

    /** 증빙 줄이 붙일 서류로 가리킨 readingId. 저장 검사가 그 서류의 꼴과 쪽수를 본다(BIZ-136) */
    static Set<String> evidenceReadingIds(List<Map<String, Object>> plans) {
        Set<String> ids = new LinkedHashSet<>();
        for (Map<String, Object> entry : plans) {
            if (!(map(entry.get("plan")).get("checklist") instanceof List<?> rows)) {
                continue;
            }
            for (Object row : rows) {
                if (!(map(row).get("evidence") instanceof List<?> items)) {
                    continue;
                }
                for (Object item : items) {
                    Object id = map(item).get("readingId");
                    if (id != null) {
                        ids.add(id.toString());
                    }
                }
            }
        }
        return ids;
    }

    /** 대응 REQ ID 별 답의 형태 기본값. 매트릭스에 없는 번호는 들지 않는다 */
    @Transactional(readOnly = true)
    public Map<String, AnswerForm> answerFormDefaults(UUID documentId, ProposalSection section) {
        Map<String, AnswerForm> defaults = new LinkedHashMap<>();
        for (Map<String, Object> req : complianceService.sectionRequirements(documentId, section)) {
            defaults.put(req.get("reqId").toString(), AnswerForm.valueOf(req.get("answerFormDefault").toString()));
        }
        return defaults;
    }

    // ─── 확정 조건과 조회 ────────────────────────────────────────────────

    private Overview overviewOf(BidRequest bidRequest) {
        UUID bidRequestId = bidRequest.getId();
        ProposalPlanning current = current(bidRequestId);
        List<ConfirmBlocker> confirmBlockers = confirmBlockers(bidRequest, current);
        List<Reason> rerunBlockers = rerunBlockers(bidRequest, current);
        boolean show = current != null || bidRequest.getState() == BidRequestState.GENERATING;
        return new Overview(current != null ? toDto(current) : null, show ? documents(bidRequest) : List.of(),
                confirmBlockers.isEmpty(), confirmBlockers, rerunBlockers.isEmpty(), rerunBlockers);
    }

    private List<Document> documents(BidRequest bidRequest) {
        List<Document> documents = new ArrayList<>();
        for (DocumentType type : composition(bidRequest)) {
            Optional<BidDocument> document = bidDocumentService.findOptionalByBidRequestAndType(bidRequest.getId(), type);
            List<Chapter> chapters = new ArrayList<>();
            document.ifPresent(d -> proposalService.getChapters(d.getId()).forEach(ch -> chapters.add(new Chapter(
                    ch.getId(), ch.getFactorLabel(), ch.getFactorTitle(),
                    proposalService.getSections(ch.getId()).stream().map(s -> new Section(
                            s.getId(), s.getSubfactorLabel(), s.getTitle(), s.getRequirementRefs(),
                            s.getOutlineJson(), s.getPlanJson(), s.getPlannedAt())).toList()))));
            documents.add(new Document(document.map(BidDocument::getId).orElse(null), type, type.isEvaluated(), chapters));
        }
        return documents;
    }

    /** BIZ-129. 상태가 맞지 않으면 그 사유만 내고, 맞으면 문서마다 구조 사유를 모두 낸다 */
    private List<ConfirmBlocker> confirmBlockers(BidRequest bidRequest, ProposalPlanning current) {
        List<ConfirmBlocker> blockers = new ArrayList<>();
        if (bidRequest.getState() != BidRequestState.GENERATING) {
            blockers.add(new ConfirmBlocker(BlockerReason.NOT_GENERATING, null, List.of()));
        }
        if (current == null || !current.isWaiting()) {
            blockers.add(new ConfirmBlocker(BlockerReason.NOT_WAITING, null, List.of()));
        }
        if (!noticeReady(bidRequest)) {
            blockers.add(new ConfirmBlocker(BlockerReason.NOTICE_NOT_READY, null, List.of()));
        }
        if (!blockers.isEmpty()) {
            return blockers;
        }
        for (DocumentType type : composition(bidRequest)) {
            Optional<BidDocument> document = bidDocumentService.findOptionalByBidRequestAndType(bidRequest.getId(), type);
            List<ProposalSection> sections = document.map(d -> orderedSections(d.getId())).orElse(List.of());
            if (sections.isEmpty()) {
                blockers.add(new ConfirmBlocker(BlockerReason.DOCUMENT_EMPTY, type, List.of()));
                continue;
            }
            // BIZ-129: 정부 양식 줄은 정부 양식 문서만 맡으므로 그 문서의 걸리지 않은 양식 줄도 확정을 막는다
            if (type.isEvaluated() || type == DocumentType.GOVERNMENT_FORMS) {
                List<String> unassigned = complianceService.unassignedReqIds(document.get().getId());
                if (!unassigned.isEmpty()) {
                    blockers.add(new ConfirmBlocker(BlockerReason.REQ_UNASSIGNED, type, unassigned));
                }
            }
            if (!type.isEvaluated()) {
                continue;
            }
            List<String> noOutline = sections.stream().filter(s -> !s.hasOutline()).map(ProposalPlanningService::label).toList();
            if (!noOutline.isEmpty()) {
                blockers.add(new ConfirmBlocker(BlockerReason.OUTLINE_MISSING, type, noOutline));
            }
            List<String> noPlan = sections.stream().filter(s -> !s.hasPlan()).map(ProposalPlanningService::label).toList();
            if (!noPlan.isEmpty()) {
                blockers.add(new ConfirmBlocker(BlockerReason.PLAN_MISSING, type, noPlan));
            }
        }
        List<String> hotButtons = unassignedHotButtonIds(bidRequest.getId());
        if (!hotButtons.isEmpty()) {
            blockers.add(new ConfirmBlocker(BlockerReason.HOT_BUTTON_UNASSIGNED, null, hotButtons));
        }
        return blockers;
    }

    private List<Reason> rerunBlockers(BidRequest bidRequest, ProposalPlanning current) {
        List<Reason> blockers = new ArrayList<>();
        if (bidRequest.getState() != BidRequestState.GENERATING) {
            blockers.add(Reason.NOT_GENERATING);
        }
        if (current != null && current.isRunning()) {
            blockers.add(Reason.RUNNING);
        }
        if (current != null && current.isConfirmed()) {
            blockers.add(Reason.CONFIRMED);
        }
        if (!noticeReady(bidRequest)) {
            blockers.add(Reason.NOTICE_NOT_READY);
        }
        return blockers;
    }

    /** BIZ-162: 입찰 건이 쓸 분석이 끝난 공고문이 있는지. 공개 여부는 보지 않는다 */
    private boolean noticeReady(BidRequest bidRequest) {
        return documentCompositionService.noticeReady(bidRequest.getOpportunity().getId());
    }

    private List<DocumentType> composition(BidRequest bidRequest) {
        return documentCompositionService.compose(bidRequest.getOpportunity().getId()).documents();
    }

    private ProposalPlanning start(UUID bidRequestId, UUID startedBy, String instruction) {
        ProposalPlanning planning = planningRepository.save(ProposalPlanning.builder()
                .bidRequestId(bidRequestId)
                .status(PlanningStatus.RUNNING)
                .instruction(instruction)
                .startedBy(startedBy)
                .startedAt(now())
                .build());
        UUID planningId = planning.getId();
        afterCommit(() -> aiWorkflowService.planDocumentsAsync(bidRequestId, planningId));
        return planning;
    }

    private boolean currentRunning(UUID bidRequestId) {
        return planningRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bidRequestId)
                .map(ProposalPlanning::isRunning).orElse(false);
    }

    private ProposalPlanning current(UUID bidRequestId) {
        return planningRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bidRequestId).orElse(null);
    }

    private Planning toDto(ProposalPlanning p) {
        return new Planning(p.getId(), p.getStatus(), p.getInstruction(), analysisService.person(p.getStartedBy()),
                p.getStartedAt(), p.getFinishedAt(), p.getFailureReason(), analysisService.person(p.getConfirmedBy()),
                p.getConfirmedAt(), p.getConfirmNote());
    }

    /** 답의 형태와 그래픽 유형을 정한 이름으로 맞춘다. 검사를 거친 값이라 parse 가 null 을 내지 않는다 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> normalized(Map<String, Object> plan, Map<String, PageInfo> files) {
        Map<String, Object> copy = new LinkedHashMap<>(plan);
        if (copy.get("checklist") instanceof List<?> rows) {
            List<Object> lines = new ArrayList<>();
            for (Object row : rows) {
                Map<String, Object> line = new LinkedHashMap<>((Map<String, Object>) row);
                line.put("answerForm", AnswerForm.parse(line.get("answerForm")).name());
                if (line.get("evidence") instanceof List<?> items) {
                    line.put("evidence", items.stream().map(item -> withFileName(map(item), files)).toList());
                }
                lines.add(line);
            }
            copy.put("checklist", lines);
        }
        if (copy.get("graphic") instanceof Map<?, ?> g) {
            Map<String, Object> graphic = new LinkedHashMap<>((Map<String, Object>) g);
            graphic.put("type", GraphicType.parse(graphic.get("type")).name());
            copy.put("graphic", graphic);
        }
        return copy;
    }

    /** 기획 확정 화면과 작성이 붙일 서류를 이름으로 보도록 서버가 파일 이름을 싣는다. AI 가 적은 이름은 쓰지 않는다 */
    private static Map<String, Object> withFileName(Map<String, Object> item, Map<String, PageInfo> files) {
        Map<String, Object> out = new LinkedHashMap<>();
        Object readingId = item.get("readingId");
        PageInfo file = readingId == null ? null : files.get(readingId.toString());
        out.put("readingId", readingId);
        out.put("fileName", file == null ? null : file.fileName());
        out.put("pageFrom", item.get("pageFrom"));
        out.put("pageTo", item.get("pageTo"));
        return out;
    }

    static Integer pagesOf(Map<String, Object> outline) {
        return outline != null && outline.get("pages") instanceof Number n ? n.intValue() : null;
    }

    static List<String> outlineHotButtons(Map<String, Object> outline) {
        if (outline == null || !(outline.get("hotButtonIds") instanceof List<?> ids)) {
            return List.of();
        }
        return ids.stream().filter(Objects::nonNull).map(Object::toString).toList();
    }

    private static String label(ProposalSection section) {
        String label = section.getSubfactorLabel();
        return label == null || label.isBlank() ? section.getTitle() : label + " " + section.getTitle();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object raw) {
        return raw instanceof Map ? (Map<String, Object>) raw : Map.of();
    }

    private BidRequest bidRequest(UUID bidRequestId) {
        return bidRequestRepository.findByIdWithDetails(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId));
    }

    private BidRequest lockedBidRequest(UUID bidRequestId) {
        return bidRequestRepository.findByIdForUpdate(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private void afterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
