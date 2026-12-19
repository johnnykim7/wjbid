package com.biddingagency.domain.bid.service;

import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.strategy.service.WinStrategyService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.entity.StateTransition;
import com.biddingagency.domain.bid.entity.ClientDocument;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.repository.ClientDocumentRepository;
import com.biddingagency.domain.planning.service.ProposalPlanningService;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.document.service.DocumentVersionService;
import com.biddingagency.domain.notice.repository.NoticeRepository;
import com.biddingagency.domain.proposal.entity.GenerationTargetType;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.VerificationLog;
import com.biddingagency.domain.proposal.entity.VerificationTargetType;
import com.biddingagency.domain.proposal.entity.Verdict;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.FormFillService;
import com.biddingagency.domain.proposal.service.GenerationLogService;
import com.biddingagency.domain.proposal.service.ProposalAssembleService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.proposal.service.VerificationLogService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.repository.OpportunityRequirementItemRepository;
import com.biddingagency.domain.rfp.entity.IndustryType;
import com.biddingagency.domain.rfp.repository.PatternGuideRepository;
import com.biddingagency.domain.rfp.service.ReferenceSampleService;
import com.biddingagency.integration.ai.client.dto.*;
import com.biddingagency.integration.llmplatform.LLMPlatformClient;
import com.biddingagency.integration.llmplatform.LLMPlatformException;
import com.biddingagency.integration.llmplatform.dto.WorkflowRunResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * LLM Platform 워크플로우 비동기 실행 서비스
 *
 * BidFSMService에서 상태 전환 후 호출됩니다.
 * - DOCUMENT_DRAFTING 진입    → 문서 자동 생성
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AIWorkflowService {

    private final LLMPlatformClient llmPlatformClient;
    private final OpportunityRequirementItemRepository requirementItemRepository;
    private final NoticeRepository noticeRepository;
    private final ClientDocumentRepository clientDocumentRepository;
    private final PatternGuideRepository patternGuideRepository;
    private final ReferenceSampleService referenceSampleService;
    // CR-028: 제안서 파이프라인 3단계
    private final BidDocumentService bidDocumentService;
    private final DocumentVersionService documentVersionService;
    private final ProposalService proposalService;
    private final ProposalAssembleService proposalAssembleService;
    private final BidFSMService bidFSMService;
    // CR-029: 단계별 비용 추적
    private final GenerationLogService generationLogService;
    // CR-031: 충실성·분량 검증
    private final VerificationLogService verificationLogService;
    // CR-169: 고객 서류 읽기
    private final DocumentReadingService documentReadingService;
    // CR-170: 입찰 분석
    private final BidAnalysisService bidAnalysisService;

    // CR-171: 수주 전략
    private final WinStrategyService winStrategyService;

    // CR-180: 공고가 요구하는 문서 구성
    private final DocumentCompositionService documentCompositionService;

    // CR-172: 목차와 절 기획
    private final ProposalPlanningService planningService;
    private final BidRequestRepository bidRequestRepository;

    // CR-173: 정부 양식 채움 검사
    private final FormFillService formFillService;

    // ─────────────────────────────────────────────────────────────────────────
    // 고객 서류 읽기 (CR-169, ANALYZING 진입과 다시 읽기)
    // ─────────────────────────────────────────────────────────────────────────

    private static final String NO_RESULT_REASON = "읽기 결과가 오지 않음";

    /**
     * ANALYZING 진입과 관리자 다시 읽기. 대상 줄은 요청 트랜잭션에서 이미 대기 중이고, 그 트랜잭션이 저장된 뒤 불린다.
     * 워크플로우가 실패해도 대상 줄만 읽지 못함으로 두고 입찰 건 상태는 건드리지 않는다.
     */
    @Async("llmTaskExecutor")
    public void readClientDocumentsAsync(UUID bidRequestId, List<UUID> readingIds) {
        readClientDocuments(bidRequestId, readingIds);
    }

    /** 읽기 워크플로우를 부르고 끝나기를 기다린다. 절을 쓰기 전 확인(BIZ-178)은 이 흐름 안에서 부른다 */
    @SuppressWarnings("unchecked")
    private void readClientDocuments(UUID bidRequestId, List<UUID> readingIds) {
        if (readingIds.isEmpty()) {
            return;
        }
        Map<String, Object> input = documentReadingService.beginReading(bidRequestId, readingIds);
        List<UUID> reading = ((List<Map<String, Object>>) input.get("targets")).stream()
                .map(t -> UUID.fromString((String) t.get("readingId")))
                .toList();
        if (reading.isEmpty()) {
            return;
        }
        try {
            llmPlatformClient.runClientDocumentRead(input, runId -> documentReadingService.recordRun(reading, runId));
            documentReadingService.closeUnfinished(reading, NO_RESULT_REASON);
        } catch (Exception e) {
            log.error("[CR-169] 고객 서류 읽기 실패: bidRequestId={}, 서류={}건", bidRequestId, reading.size(), e);
            documentReadingService.closeUnfinished(reading, e.getMessage() != null ? e.getMessage() : NO_RESULT_REASON);
        }
        startPendingBidAnalyses(reading);
    }

    /**
     * 읽기 회차가 끝난 뒤(결과 마감 뒤) 그 회차가 읽은 내용을 쓰는 분석 단계 건 가운데 회차가 없는 건마다 입찰 분석을 시작한다(CR-170, BIZ-090).
     * 같은 내용을 다른 건의 회차가 읽은 경우도 이것으로 잡힌다. 건마다 따로 저장해 한 건의 실패가 다른 건을 막지 않는다.
     */
    private void startPendingBidAnalyses(List<UUID> readingIds) {
        for (UUID id : bidAnalysisService.pendingBidRequestIds(readingIds)) {
            try {
                bidAnalysisService.startIfReady(id);
            } catch (Exception e) {
                log.error("[CR-170] 입찰 분석 시작 실패: bidRequestId={}", id, e);
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 입찰 분석 (CR-170, 고객 서류를 다 읽은 분석 단계 건과 다시 분석)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * 회차는 요청 트랜잭션에서 이미 분석 중이고, 그 트랜잭션이 저장된 뒤 불린다.
     * 워크플로우가 실패하거나 Bid/No-Bid 결정 없이 끝나면 회차만 분석 실패로 두고 입찰 건 상태는 건드리지 않는다.
     */
    @Async("llmTaskExecutor")
    public void runBidAnalysisAsync(UUID bidRequestId, UUID analysisId) {
        Map<String, Object> input = Map.of(
                "bidRequestId", bidRequestId.toString(),
                "analysisId", analysisId.toString());
        try {
            llmPlatformClient.runBidAnalysis(input, runId -> bidAnalysisService.recordRun(analysisId, runId));
        } catch (Exception e) {
            log.error("[CR-170] 입찰 분석 워크플로우 실패: bidRequestId={}, analysis={}", bidRequestId, analysisId, e);
        }
        bidAnalysisService.closeUnfinished(analysisId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 수주 전략 (CR-171, Go 나 조건부 Go 결정과 다시 쓰기, 평가 방식 보완, 평가 방식 선택)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * 회차는 요청 트랜잭션에서 이미 작성 중이고, 그 트랜잭션이 저장된 뒤 불린다.
     * 워크플로우가 실패하거나 전략서 없이 끝나면 회차만 작성 실패로 두고 입찰 건 상태는 건드리지 않는다.
     */
    @Async("llmTaskExecutor")
    public void runWinStrategyAsync(UUID bidRequestId, UUID strategyId) {
        Map<String, Object> input = Map.of(
                "bidRequestId", bidRequestId.toString(),
                "strategyId", strategyId.toString());
        try {
            llmPlatformClient.runWinStrategy(input, runId -> winStrategyService.recordRun(strategyId, runId));
        } catch (Exception e) {
            log.error("[CR-171] 수주 전략 워크플로우 실패: bidRequestId={}, strategy={}", bidRequestId, strategyId, e);
        }
        winStrategyService.closeUnfinished(strategyId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 문서 생성 (DOCUMENT_DRAFTING 진입 시)
    // ─────────────────────────────────────────────────────────────────────────


    /**
     * CR-172 목차와 절 기획 (BIZ-125). 회차는 요청 트랜잭션에서 이미 기획 중이고, 그 트랜잭션이 저장된 뒤 불린다.
     * 공고가 요구하는 문서 구성(BIZ-096)의 문서마다 목차 설계를 실행하고, 평가받는 문서는 절 세 개씩 절 기획을 실행한다.
     * 모든 문서를 마치면 확정 대기, 워크플로우가 실패하거나 장과 절이 없는 문서가 있으면 기획 실패와 사유다.
     * 절 작성은 관리자가 목차를 확정한 뒤 {@link #writeDocumentsAsync} 가 한다.
     */
    @Async("llmTaskExecutor")
    public void planDocumentsAsync(UUID bidRequestId, UUID planningId) {
        String failure;
        try {
            failure = planDocuments(bidRequestId);
        } catch (Exception e) {
            log.error("[CR-172] 기획 중 오류: bidRequestId={}, planning={}", bidRequestId, planningId, e);
            failure = "기획 중 오류: " + e.getMessage();
        }
        if (failure == null) {
            planningService.markWaiting(planningId);
        } else {
            planningService.markFailed(planningId, failure);
        }
    }

    /** 문서마다 목차 설계와 절 기획. 실패하면 문서 종류가 든 사유를, 다 마치면 null 을 돌려준다 */
    private String planDocuments(UUID bidRequestId) {
        BidRequest bidRequest = bidRequestRepository.findByIdWithDetails(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId));
        Opportunity opp = bidRequest.getOpportunity();
        List<DocumentType> documentTypes = documentCompositionService.compose(opp.getId()).documents();
        log.info("[CR-172] 기획 시작: bidRequestId={}, documents={}", bidRequestId, documentTypes);

        for (DocumentType documentType : documentTypes) {
            UUID documentId = ensureDocument(bidRequest, documentType);
            if (proposalService.getAllSections(documentId).stream().anyMatch(ProposalSection::isLocked)) {
                return documentType.name() + " 문서에 잠긴 절이 있어 장과 절을 다시 짤 수 없습니다";
            }
            Set<UUID> before = chapterIds(documentId);
            try {
                Map<String, Object> designInput = new HashMap<>();
                designInput.put("documentId", documentId.toString());
                designInput.put("bidRequestId", bidRequestId.toString());
                designInput.put("documentType", documentType.name());
                designInput.put("opportunityText", buildOpportunityText(opp));
                WorkflowRunResponse designRun = llmPlatformClient.runProposalDesign(designInput);
                logGeneration(GenerationTargetType.DESIGN, documentId, designRun);
            } catch (Exception e) {
                log.error("[CR-172] 목차 설계 실패: documentId={}, documentType={}", documentId, documentType, e);
                return documentType.name() + " 목차 설계 실패: " + e.getMessage();
            }
            // 목차 설계가 저장하면 장을 다시 만들어 id 가 바뀐다. 그대로면 이번 회차가 장과 절을 짜지 못한 것이다
            Set<UUID> after = chapterIds(documentId);
            List<ProposalSection> sections = planningService.orderedSections(documentId);
            if (sections.isEmpty() || after.equals(before)) {
                return documentType.name() + " 문서에 장과 절이 없습니다";
            }
            log.info("[CR-172] 목차 설계 끝: documentId={}, sections={}", documentId, sections.size());
            if (!documentType.isEvaluated()) {
                continue;
            }
            try {
                planSections(bidRequestId, documentId, sections.stream().map(ProposalSection::getId).toList());
                List<UUID> missing = planningService.orderedSections(documentId).stream()
                        .filter(s -> !s.hasPlan()).map(ProposalSection::getId).toList();
                if (!missing.isEmpty()) {
                    log.warn("[CR-172] 섹션 기획서 없는 절 한 번 더: documentId={}, sections={}", documentId, missing.size());
                    planSections(bidRequestId, documentId, missing);
                }
            } catch (Exception e) {
                log.error("[CR-172] 절 기획 실패: documentId={}, documentType={}", documentId, documentType, e);
                return documentType.name() + " 절 기획 실패: " + e.getMessage();
            }
        }
        return null;
    }

    /** 장 순서, 절 순서대로 절 세 개씩 절 기획을 실행한다 */
    private void planSections(UUID bidRequestId, UUID documentId, List<UUID> sectionIds) {
        for (int from = 0; from < sectionIds.size(); from += ProposalPlanningService.SECTIONS_PER_RUN) {
            List<String> batch = sectionIds.subList(from, Math.min(from + ProposalPlanningService.SECTIONS_PER_RUN, sectionIds.size()))
                    .stream().map(UUID::toString).toList();
            Map<String, Object> input = new HashMap<>();
            input.put("documentId", documentId.toString());
            input.put("bidRequestId", bidRequestId.toString());
            input.put("sectionIds", batch);
            llmPlatformClient.runProposalSectionPlan(input);
        }
    }

    private Set<UUID> chapterIds(UUID documentId) {
        Set<UUID> ids = new HashSet<>();
        proposalService.getChapters(documentId).forEach(ch -> ids.add(ch.getId()));
        return ids;
    }

    /**
     * CR-028 제안서 작성 (write-section, 절 검증, assemble). CR-172 부터 목차 확정 트랜잭션이 저장된 뒤 불린다.
     * 문서 구성(BIZ-096)의 문서마다 기획에서 짠 절을 쓰고 묶는다. 묶기는 서버가 한다(CR-169).
     * 하나라도 묶였으면 REVIEW 로 넘기고, 전환한 사람은 문서 작성 중으로 전환한 관리자다.
     */
    @Async("llmTaskExecutor")
    public void writeDocumentsAsync(UUID bidRequestId) {
        BidRequest bidRequest = bidRequestRepository.findByIdWithDetails(bidRequestId).orElse(null);
        if (bidRequest == null) {
            log.error("[AI] 제안서 작성 대상 입찰 건 없음: bidRequestId={}", bidRequestId);
            return;
        }
        List<DocumentType> documentTypes = documentCompositionService.compose(bidRequest.getOpportunity().getId()).documents();
        log.info("[AI] 제안서 작성 시작: bidRequestId={}, documents={}", bidRequestId, documentTypes);

        int assembled = 0;
        for (DocumentType documentType : documentTypes) {
            try {
                if (writeDocument(bidRequest, documentType)) assembled++;
            } catch (Exception e) {
                log.error("[AI] 제안서 작성 실패: bidRequestId={}, documentType={}", bidRequestId, documentType, e);
            }
        }

        log.info("[AI] 제안서 작성 완료: bidRequestId={}, 문서={}종, 묶음={}종", bidRequestId, documentTypes.size(), assembled);
        if (assembled == 0) {
            log.error("[AI] 묶인 문서가 없어 문서 작성 중에 머문다: bidRequestId={}", bidRequestId);
            return;
        }
        StateTransition trigger = bidRequest.lastGeneratingTransition();
        try {
            bidFSMService.transition(bidRequestId, BidRequestState.REVIEW, trigger.getUserId(), trigger.getUsername(), null);
        } catch (Exception e) {
            log.error("[AI] 관리자 검토 전환 실패: bidRequestId={}", bidRequestId, e);
        }
    }

    /** 한 문서의 절 작성(전 절)과 묶기. 동기 실행(폴링)이라 호출부에서 @Async 로 감싼다. 묶어 저장했으면 true */
    private boolean writeDocument(BidRequest bidRequest, DocumentType documentType) {
        Optional<BidDocument> document = bidDocumentService.findOptionalByBidRequestAndType(bidRequest.getId(), documentType);
        if (document.isEmpty()) {
            log.warn("[AI] 기획한 문서가 없어 작성하지 않음: bidRequestId={}, documentType={}", bidRequest.getId(), documentType);
            return false;
        }
        UUID documentId = document.get().getId();
        List<ProposalSection> sections = proposalService.getAllSections(documentId);
        if (sections.isEmpty()) {
            log.warn("[AI] 절이 없어 작성과 묶기를 하지 않음: documentId={}", documentId);
            return false;
        }
        for (ProposalSection section : sections) {
            try {
                writeSection(section.getId(), null);
            } catch (Exception e) {
                log.error("[AI] write-section 실패(계속 진행): sectionId={}", section.getId(), e);
                releaseDrafting(section.getId());
            }
        }

        // 장, 절, 블록 순서로 이어 새 버전으로 저장 (CR-169)
        proposalAssembleService.assemble(documentId, bidRequest.lastGeneratingTriggerUserId());

        log.info("[AI] 문서 작성과 묶기 완료: documentId={}, documentType={}", documentId, documentType);
        return true;
    }

    /**
     * CR-028/CR-030: section 1개 본문 재작성 (write-section WF 호출).
     * 관리자 콘솔 "이 섹션만 다시" 버튼이 호출. LOCKED 검증은 save_section_blocks 콜백 시점에서 강제.
     * CR-174 BIZ-146: 작성과 검증 뒤 그 문서를 다시 묶어 새 판으로 저장한다. 검증이 FAIL 이어도 묶는다.
     */
    @Async("llmTaskExecutor")
    public void writeSectionAsync(UUID sectionId, UUID editorId) {
        log.info("[AI] 개별 section 재작성 시작: sectionId={}", sectionId);
        UUID documentId = proposalService.getChapter(proposalService.getSection(sectionId).getChapterId()).getDocumentId();
        try {
            writeSection(sectionId, null);
        } catch (Exception e) {
            log.error("[AI] 개별 section 재작성 실패: sectionId={}", sectionId, e);
            releaseDrafting(sectionId);
        }
        reassemble(documentId, editorId);
    }

    /** 반영으로 다시 쓸 절 하나와 그 절의 고칠 것 (CR-174) */
    public record SectionRewrite(UUID documentId, UUID sectionId, Map<String, Object> fixNotes) {
    }

    /**
     * CR-174 BIZ-146: 리뷰 지적 반영. 받은 차례(문서 순서, 절 순서)대로 한 번씩 다시 쓰고
     * 한 문서의 절을 다 마치면 그 문서를 한 번 묶는다. 워크플로우는 한 번에 하나만 부른다.
     */
    @Async("llmTaskExecutor")
    public void rewriteSectionsAsync(List<SectionRewrite> rewrites, UUID editorId) {
        Map<UUID, List<SectionRewrite>> byDocument = new LinkedHashMap<>();
        rewrites.forEach(r -> byDocument.computeIfAbsent(r.documentId(), d -> new ArrayList<>()).add(r));
        for (Map.Entry<UUID, List<SectionRewrite>> entry : byDocument.entrySet()) {
            for (SectionRewrite rewrite : entry.getValue()) {
                try {
                    writeSection(rewrite.sectionId(), rewrite.fixNotes());
                } catch (Exception e) {
                    log.error("[CR-174] 반영 다시 쓰기 실패(계속 진행): sectionId={}", rewrite.sectionId(), e);
                    releaseDrafting(rewrite.sectionId());
                }
            }
            reassemble(entry.getKey(), editorId);
        }
    }

    /** 작성이 도중에 끊긴 절이 작성 중으로 남으면 리뷰 시작과 반영이 막히므로 다시 작성 대상으로 둔다 */
    private void releaseDrafting(UUID sectionId) {
        try {
            if (isDrafting(sectionId)) {
                proposalService.markNeedsRegen(sectionId);
            }
        } catch (Exception e) {
            log.error("[CR-174] 끊긴 절을 다시 작성 대상으로 두지 못함: sectionId={}", sectionId, e);
        }
    }

    private void reassemble(UUID documentId, UUID editorId) {
        try {
            proposalAssembleService.assemble(documentId, editorId);
        } catch (Exception e) {
            log.error("[CR-174] 절 다시 쓰기 뒤 다시 묶기 실패: documentId={}", documentId, e);
        }
    }

    /**
     * write-section WF 동기 호출 (Aimbase 가 get_section_context → save_section_blocks 콜백).
     * save_section_blocks 콜백 시점에 ProposalService.replaceBlocks 가 BE 정형 룰(RULE) 을 적재한다.
     * 이어서 CR-031 LLM 충실성 검증을 1회 돌리고, FAIL 이면 1회만 자동 재작성+재검증한다.
     */
    private void writeSection(UUID sectionId, Map<String, Object> fixNotes) {
        // BIZ-146: 고칠 것은 작성 직전마다 정한다. 반영이 아니면 비워 앞 작성의 것이 남지 않게 한다
        proposalService.setFixNotes(sectionId, fixNotes);
        proposalService.markDrafting(sectionId);
        if (!prepareSources(sectionId)) {
            return;
        }
        Map<String, Object> input = new HashMap<>();
        input.put("sectionId", sectionId.toString());
        WorkflowRunResponse run = llmPlatformClient.runWriteSection(input);
        logGeneration(GenerationTargetType.WRITE_SECTION, sectionId, run);

        // BIZ-132: 양식 원문이 있는 절은 채움 검사가 검증이라 충실성 검증을 부르지 않는다
        if (proposalService.getSection(sectionId).hasFormSource()) {
            finishFormSection(sectionId);
            return;
        }
        if (!ensureBodySaved(sectionId)) {
            return;
        }
        // CR-031: 충실성 검증 + 1회 자동 재시도
        verifySectionWithRetry(sectionId, fixNotes);
    }

    /**
     * 작성 실행은 본문을 저장하지 않고도 정상으로 끝난다. 그대로 두면 절이 작성 중으로 남아 전체 리뷰가 막히고,
     * 빈 본문은 지어낸 내용이 없어 충실성 검증을 통과한다. 한 번 더 쓰고 그래도 저장이 없으면 검증하지 않고 다시 작성 대상으로 둔다 (CR-225)
     */
    private boolean ensureBodySaved(UUID sectionId) {
        if (!isDrafting(sectionId)) {
            return true;
        }
        log.warn("[CR-225] 절 본문 저장 안 됨, 1회 다시 작성: sectionId={}", sectionId);
        Map<String, Object> retryInput = new HashMap<>();
        retryInput.put("sectionId", sectionId.toString());
        WorkflowRunResponse retryRun = llmPlatformClient.runWriteSection(retryInput);
        logGeneration(GenerationTargetType.WRITE_SECTION, sectionId, retryRun);
        if (!isDrafting(sectionId)) {
            return true;
        }
        log.warn("[CR-225] 다시 작성 뒤에도 절 본문 저장 안 됨, NEEDS_REGEN: sectionId={}", sectionId);
        int attempt = verificationLogService.nextAttempt(VerificationTargetType.PROPOSAL_SECTION, sectionId);
        verificationLogService.recordRule(VerificationTargetType.PROPOSAL_SECTION, sectionId,
                List.of(SECTION_BODY_NOT_SAVED), null, attempt);
        proposalService.markNeedsRegen(sectionId);
        return false;
    }

    private static final String SECTION_BODY_NOT_SAVED = "절 본문이 저장되지 않았습니다";

    private static final String SECTION_REPLAN_NOT_SAVED = "근거 서류가 바뀐 절의 섹션 기획서를 다시 저장하지 못했습니다";
    /** 다시 기획은 한 번 하고, 저장되지 않으면 한 번 더 한다 */
    private static final int REPLAN_ATTEMPTS = 2;

    @Value("${app.aimbase.polling.interval-ms:3000}")
    private long readingWaitMs;

    /**
     * BIZ-178: 절을 쓰기 전에 그 절의 근거 서류와 붙일 서류가 지금 이 건의 읽음 서류에 있는지 본다. 고객이 서류를 다른 파일로
     * 바꾸거나 지웠거나 서류함 서류가 만료되면 없다. 그대로 쓰면 지워진 파일을 가리킨 기획 때문에 본문 저장이 거부되므로
     * 읽지 않은 지금 서류를 먼저 읽고, 섹션 기획서가 있는 절은 그 절만 지금 서류로 다시 기획한다. 기획서가 없는 절은
     * 없는 서류를 근거 서류에서 뺀다. 다시 기획을 끝내 저장하지 못하면 작성을 부르지 않고 다시 작성 대상으로 둔 뒤 false 다
     */
    private boolean prepareSources(UUID sectionId) {
        ProposalSection section = proposalService.getSection(sectionId);
        if (section.isLocked() || ProposalPlanningService.referencedReadings(section).isEmpty()) {
            return true;
        }
        UUID documentId = proposalService.getChapter(section.getChapterId()).getDocumentId();
        UUID bidRequestId = bidDocumentService.findById(documentId).getBidRequest().getId();
        Set<String> missing = ProposalPlanningService.missingReadings(section,
                documentReadingService.doneReadingNames(bidRequestId).keySet());
        if (missing.isEmpty()) {
            return true;
        }
        log.warn("[CR-233] 지금 서류에 없는 근거 서류: sectionId={}, readings={}", sectionId, missing);
        List<UUID> unread = documentReadingService.queueUnread(bidRequestId);
        if (!unread.isEmpty()) {
            readClientDocuments(bidRequestId, unread);
        }
        waitForReadings(bidRequestId);
        if (!section.hasPlan()) {
            proposalService.removeSourceReadings(sectionId, missing);
            return true;
        }
        for (int attempt = 1; attempt <= REPLAN_ATTEMPTS; attempt++) {
            java.time.LocalDateTime before = proposalService.getSection(sectionId).getPlannedAt();
            try {
                planSections(bidRequestId, documentId, List.of(sectionId));
            } catch (Exception e) {
                log.error("[CR-233] 절 다시 기획 실패: sectionId={}, attempt={}", sectionId, attempt, e);
            }
            if (!Objects.equals(before, proposalService.getSection(sectionId).getPlannedAt())) {
                log.info("[CR-233] 절 다시 기획 저장: sectionId={}, attempt={}", sectionId, attempt);
                return true;
            }
        }
        log.warn("[CR-233] 다시 기획이 저장되지 않아 작성하지 않음, NEEDS_REGEN: sectionId={}", sectionId);
        int attempt = verificationLogService.nextAttempt(VerificationTargetType.PROPOSAL_SECTION, sectionId);
        verificationLogService.recordRule(VerificationTargetType.PROPOSAL_SECTION, sectionId,
                List.of(SECTION_REPLAN_NOT_SAVED), null, attempt);
        proposalService.markNeedsRegen(sectionId);
        return false;
    }

    /** 다른 요청이 읽는 중인 서류는 끝나거나 읽기 기한(BIZ-087)을 넘길 때까지 기다린다. 기한을 넘긴 읽기는 확인할 때 읽지 못함이 된다 */
    private void waitForReadings(UUID bidRequestId) {
        while (documentReadingService.hasReadingInProgress(bidRequestId)) {
            try {
                Thread.sleep(readingWaitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private boolean isDrafting(UUID sectionId) {
        return proposalService.getSection(sectionId).getStatus() == SectionStatus.DRAFTING;
    }

    /**
     * 채움 검사에 떨어졌거나 채움을 저장하지 않았으면 한 번 더 쓴다. 탈락 사유는 save_form_fills 응답으로 그 실행이 받는다.
     * 그래도 작성 끝이 아니면 다시 작성 대상으로 둔다 (BIZ-132)
     */
    private void finishFormSection(UUID sectionId) {
        if (proposalService.getSection(sectionId).getStatus() == SectionStatus.DRAFTED) {
            return;
        }
        log.warn("[CR-173] 양식 채움 저장 안 됨, 1회 다시 작성: sectionId={}", sectionId);
        Map<String, Object> retryInput = new HashMap<>();
        retryInput.put("sectionId", sectionId.toString());
        int attempt = verificationLogService.nextAttempt(VerificationTargetType.PROPOSAL_SECTION, sectionId);
        proposalService.markDrafting(sectionId);
        WorkflowRunResponse retryRun = llmPlatformClient.runWriteSection(retryInput);
        logGeneration(GenerationTargetType.WRITE_SECTION, sectionId, retryRun);
        if (proposalService.getSection(sectionId).getStatus() == SectionStatus.DRAFTED) {
            return;
        }
        // 채움을 한 번도 보내지 않았으면 검사 기록이 없어 제출 검사가 앞 회차 기록을 읽는다
        if (verificationLogService.nextAttempt(VerificationTargetType.PROPOSAL_SECTION, sectionId) == attempt) {
            verificationLogService.recordRule(VerificationTargetType.PROPOSAL_SECTION, sectionId,
                    List.of(FORM_FILL_NOT_SAVED), null, attempt);
        }
        log.warn("[CR-173] 다시 작성 뒤에도 양식 채움 저장 안 됨, NEEDS_REGEN: sectionId={}", sectionId);
        proposalService.markNeedsRegen(sectionId);
    }

    private static final String FORM_FILL_NOT_SAVED = "양식 채움이 저장되지 않았습니다";

    /**
     * CR-031: section 충실성 검증 (verify-fidelity WF). 환각 ≥1(FAIL) 이면 1회만 자동 재작성 후 재검증.
     * 2회째도 FAIL 이면 NEEDS_REGEN 으로 두고 사람을 호출한다(자동 재시도 종료).
     * verify-fidelity WF 가 MCP save_verification_result 로 verification_log 를 직접 저장하므로,
     * BE 는 WF 완료 후 최신 LLM 검증 결과를 읽어 PASS/FAIL 분기만 한다.
     */
    /**
     * CR-031: 관리자 수동 재검증 — section 본문을 재작성하지 않고 충실성 검증만 1회 재실행.
     * "재생성"(writeSectionAsync) 과 분리 — 본문은 그대로 두고 검증 결과만 갱신.
     */
    @Async("llmTaskExecutor")
    public void verifySectionAsync(UUID sectionId) {
        log.info("[CR-031] 수동 재검증 시작: sectionId={}", sectionId);
        // BIZ-132: 양식 원문이 있는 절의 검증은 저장된 채움을 지금 출처 값으로 다시 검사하는 것이다
        if (proposalService.getSection(sectionId).hasFormSource()) {
            formFillService.recheck(sectionId);
            return;
        }
        Verdict verdict = runVerifyFidelity(sectionId);
        if (verdict == Verdict.FAIL) {
            proposalService.markNeedsRegen(sectionId);
        }
    }

    private void verifySectionWithRetry(UUID sectionId, Map<String, Object> fixNotes) {
        Verdict verdict = runVerifyFidelity(sectionId);
        if (verdict == Verdict.FAIL) {
            log.warn("[CR-031] section 충실성 FAIL — 1회 자동 재작성: sectionId={}", sectionId);
            // BIZ-146: 앞 검증의 지적은 워크플로우 입력이 아니라 고칠 것으로 싣는다. 지시문이 입력을 보지 않아 모델에 닿지 않았다
            Map<String, Object> retryInput = new HashMap<>();
            retryInput.put("sectionId", sectionId.toString());
            proposalService.setFixNotes(sectionId, verifyFixNotes(latestHallucinations(sectionId), fixNotes));
            proposalService.markDrafting(sectionId);
            WorkflowRunResponse retryRun = llmPlatformClient.runWriteSection(retryInput);
            logGeneration(GenerationTargetType.WRITE_SECTION, sectionId, retryRun);
            if (isDrafting(sectionId)) {
                log.warn("[CR-225] 자동 다시 쓰기가 본문을 저장하지 않음, NEEDS_REGEN: sectionId={}", sectionId);
                proposalService.markNeedsRegen(sectionId);
                return;
            }

            Verdict retryVerdict = runVerifyFidelity(sectionId);
            if (retryVerdict == Verdict.FAIL) {
                log.warn("[CR-031] 재작성 후도 FAIL — NEEDS_REGEN(사람 호출): sectionId={}", sectionId);
                proposalService.markNeedsRegen(sectionId);
            }
        }
    }

    /**
     * verify-fidelity WF 1회 실행 후 이번 시도의 LLM 검증 결과를 돌려준다.
     * WF 가 실패하거나 이번 시도 결과가 없으면 검증 못 함을 남긴다. 통과가 아니고, 실패가 아니라 자동 다시 쓰기도 돌지 않는다 (BIZ-104).
     */
    private Verdict runVerifyFidelity(UUID sectionId) {
        int attempt = verificationLogService.nextAttempt(VerificationTargetType.PROPOSAL_SECTION, sectionId);
        try {
            Map<String, Object> input = new HashMap<>();
            input.put("targetType", VerificationTargetType.PROPOSAL_SECTION.name());
            input.put("targetId", sectionId.toString());
            input.put("attempt", attempt);
            WorkflowRunResponse run = llmPlatformClient.runVerifyFidelity(input);
            logGeneration(GenerationTargetType.VERIFY, sectionId, run);

            // WF 가 save_verification_result 콜백으로 이미 저장했다
            Optional<VerificationLog> result = verificationLogService.findLlmOfAttempt(
                    VerificationTargetType.PROPOSAL_SECTION, sectionId, attempt);
            if (result.isPresent()) {
                return result.get().getVerdict();
            }
            log.warn("[CR-194] 이번 시도의 검증 결과 없음: sectionId={}, attempt={}", sectionId, attempt);
        } catch (Exception e) {
            log.warn("[CR-194] section 충실성 검증 실패: sectionId={}", sectionId, e);
        }
        verificationLogService.recordUnverified(VerificationTargetType.PROPOSAL_SECTION, sectionId, attempt);
        return Verdict.UNVERIFIED;
    }

    /** 반영으로 쓴 절이면 반영한 지적도 함께 실어 다시 쓰기가 반영을 되돌리지 않게 한다 */
    static Map<String, Object> verifyFixNotes(List<Map<String, Object>> hallucinations, Map<String, Object> previous) {
        Map<String, Object> notes = new LinkedHashMap<>();
        notes.put("source", "VERIFY");
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> h : hallucinations) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sentence", h.get("sentence"));
            item.put("reason", h.get("reason"));
            items.add(item);
        }
        notes.put("items", items);
        if (previous != null && "REVIEW".equals(previous.get("source"))) {
            notes.put("reviewItems", previous.get("items"));
        }
        return notes;
    }

    private List<Map<String, Object>> latestHallucinations(UUID sectionId) {
        return verificationLogService.findLatest(VerificationTargetType.PROPOSAL_SECTION, sectionId)
                .map(VerificationLog::getHallucinations)
                .orElse(List.of());
    }

    /**
     * CR-029 — 단계 1회 결과를 generation_log 에 적재. 비용 추적용 보조 작업이므로
     * 실패해도 본 파이프라인을 막지 않는다(append-only, best-effort).
     * 모델은 워크플로우 connection 에서 실측 조회(캐싱) — 정책 추정 아님.
     */
    private void logGeneration(GenerationTargetType stage, UUID targetId, WorkflowRunResponse run) {
        try {
            String model = switch (stage) {
                case DESIGN -> llmPlatformClient.resolveDesignModel();
                case WRITE_SECTION -> llmPlatformClient.resolveWriteSectionModel();
                case VERIFY -> llmPlatformClient.resolveVerifyModel();
                default -> null;
            };
            generationLogService.recordStage(stage, targetId, run, model);
        } catch (Exception e) {
            log.warn("[CR-029] generation_log 적재 실패(무시): stage={}, target={}", stage, targetId, e);
        }
    }

    /** 빈 BidDocument 확보 — 이미 있으면 재사용, 없으면 빈 본문으로 생성. 편집자는 MCP 본문 저장과 같은 책임자다. */
    private UUID ensureDocument(BidRequest bidRequest, DocumentType documentType) {
        UUID bidRequestId = bidRequest.getId();
        try {
            BidDocument existing = bidDocumentService.findByBidRequestAndType(bidRequestId, documentType);
            return existing.getId();
        } catch (Exception e) {
            BidDocument created = documentVersionService.createDocument(
                    bidRequestId, documentType, Map.of(), bidRequest.lastGeneratingTriggerUserId());
            log.info("[AI] design 용 빈 문서 생성: documentId={}, type={}", created.getId(), documentType);
            return created.getId();
        }
    }

    /**
     * CR-017 ②: 개별 문서 타입 1건만 재생성 (전체 재생성과 분리).
     * REVIEW 상태에서 관리자가 특정 문서만 다시 생성. 결과는 새 버전으로 누적(Aimbase MCP save_document_version 콜백).
     * 상태/LOCKED 검증은 호출부(컨트롤러)에서 선행.
     */
    @Async("llmTaskExecutor")
    public void regenerateSingleDocumentAsync(BidRequest bidRequest, DocumentType documentType) {
        Opportunity opp = bidRequest.getOpportunity();
        log.info("[AI] 개별 문서 재생성 시작: bidRequestId={}, documentType={}", bidRequest.getId(), documentType);

        List<RequirementDTO> requirements = loadRequirementsAsDto(opp.getId());
        generateSingleDocument(bidRequest, opp, documentType, requirements);

        log.info("[AI] 개별 문서 재생성 완료(요청 발행): bidRequestId={}, documentType={}", bidRequest.getId(), documentType);
    }

    @Transactional
    protected void generateSingleDocument(BidRequest bidRequest, Opportunity opp,
                                          DocumentType documentType, List<RequirementDTO> requirements) {
        UUID bidRequestId = bidRequest.getId();
        log.info("[AI] {} 문서 생성 중: bidRequestId={}", documentType, bidRequestId);

        try {
            // CR-003: 3파이프라인 context 조합
            Map<String, Object> context = build3PipelineContext(bidRequest, opp);

            DocumentGenerationRequest request = DocumentGenerationRequest.builder()
                .bidRequestId(bidRequestId)
                .documentType(documentType.name())
                .opportunityText(buildOpportunityText(opp))
                .requirements(requirements)
                .context(context)
                .build();

            DocumentGenerationResponse response = llmPlatformClient.generateDocument(request);

            if (!"success".equalsIgnoreCase(response.getStatus())) {
                log.error("[AI] {} 문서 생성 실패: bidRequestId={}, error={}", documentType, bidRequestId, response.getErrorMessage());
                return;
            }

            // CR-002: Aimbase 워크플로우가 MCP save_document_version을 직접 호출하여 DB에 저장.
            // documentVersionService.createDocument() 호출 불필요.
            log.info("[AI] {} 문서 생성 완료 (Aimbase MCP 콜백으로 저장됨): bidRequestId={}", documentType, bidRequestId);

        } catch (LLMPlatformException e) {
            log.error("[AI] Aimbase 오류 ({} 생성): bidRequestId={}", documentType, bidRequestId, e);
        } catch (Exception e) {
            log.error("[AI] 예상치 못한 오류 ({} 생성): bidRequestId={}", documentType, bidRequestId, e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 내부 유틸
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * CR-003: 3파이프라인 context 조합
     * ①공고 사전 분석 캐시 + ②사용자 제출 서류 + ③과거 제출 이력
     * 조건 분기 없음 — 조회해서 넘기면 끝. 비어있으면 빈 배열/null.
     */
    private Map<String, Object> build3PipelineContext(BidRequest bidRequest, Opportunity opp) {
        Map<String, Object> context = new HashMap<>();
        context.put("opportunityId", opp.getId().toString());
        context.put("organizationName", opp.getOrganizationName() != null ? opp.getOrganizationName() : "");

        // Pipeline 1: 입찰 건이 쓰는 공고문의 한글화/요약 결과 (BIZ-162)
        noticeRepository.findBidNotice(opp.getId())
            .ifPresent(notice -> context.put("opportunityAnalysis", Map.of(
                "summary", notice.getSummaryJson() != null ? notice.getSummaryJson() : Map.of(),
                "documentFormats", notice.getDocumentFormatsJson() != null ? notice.getDocumentFormatsJson() : Map.of(),
                "requiredDocuments", notice.getRequiredDocumentsJson() != null ? notice.getRequiredDocumentsJson() : Map.of(),
                "llmPromptPreset", notice.getLlmPromptPresetJson() != null ? notice.getLlmPromptPresetJson() : Map.of()
            )));

        // Pipeline 2: 사용자 제출 서류
        List<ClientDocument> clientDocs = clientDocumentRepository.findByBidRequestId(bidRequest.getId());
        context.put("clientDocuments", clientDocs.stream().map(cd -> Map.of(
            "fileName", cd.getFileName(),
            "category", cd.getDocumentCategory() != null ? cd.getDocumentCategory() : "",
            "storageUrl", cd.getStorageUrl() != null ? cd.getStorageUrl() : ""
        )).toList());

        // Pipeline 3 (CR-014): 성공 제안서 자산 — 신규 공고 유형으로 매칭.
        // 기존 "사용자 본인 과거 이력"을 대체. ⓐ공고유형 가이드(어떻게 쓸지) + ⓑ성공 원본 메타(이렇게 썼다).
        // industry_type=null(미분류)이면 빈 처리. 원본은 형식·전략 참고용, 사실 복붙 금지(BIZ-019).
        IndustryType industryType = opp.getIndustryType();
        Map<String, Object> successGuide = (industryType == null) ? null
                : patternGuideRepository.findByIndustryType(industryType)
                    .map(guide -> guide.getGuideJson())
                    .orElse(null);
        context.put("successGuide", successGuide);
        context.put("referenceSamples", referenceSampleService.collect(industryType));
        context.put("referenceUsagePolicy",
                "성공 제안서 원본은 형식·구성·전략 참고용입니다. 회사명·실적·수치 등 사실(fact)은 "
                + "사용자 제출 정보(clientDocuments)에서만 가져오세요. 원본의 사실을 그대로 복사하지 마세요(교차오염 방지).");

        return context;
    }

    private List<RequirementDTO> loadRequirementsAsDto(UUID opportunityId) {
        return requirementItemRepository.findByOpportunityIdAndReqIdIsNullOrderBySortOrderAsc(opportunityId).stream() // CR-159 BIZ-075
            .map(req -> RequirementDTO.builder()
                .id(req.getId())
                .category(req.getCategory().name())
                .title(req.getTitle())
                .description(req.getDescription())
                .isBlocker(Boolean.TRUE.equals(req.getIsBlocker()))
                .metadata(req.getRequirementJson())
                .build())
            .collect(Collectors.toList());
    }

    private String buildOpportunityText(Opportunity opp) {
        StringBuilder sb = new StringBuilder();
        sb.append("공고 제목: ").append(opp.getTitle()).append("\n");
        if (opp.getOrganizationName() != null)
            sb.append("기관: ").append(opp.getOrganizationName()).append("\n");
        if (opp.getType() != null)
            sb.append("유형: ").append(opp.getType()).append("\n");
        if (opp.getResponseDeadline() != null)
            sb.append("마감일: ").append(opp.getResponseDeadline()).append("\n");
        if (opp.getSolicitationNumber() != null)
            sb.append("공고번호: ").append(opp.getSolicitationNumber()).append("\n");
        if (opp.getUiLink() != null)
            sb.append("링크: ").append(opp.getUiLink()).append("\n");

        // CR-038: 실본문(descriptionBody) 우선, 없으면 rawJson.description 폴백.
        String body = opp.getDescriptionBody();
        if (body != null && !body.isBlank()) {
            sb.append("\n상세 설명(원문 본문):\n").append(body);
        } else if (opp.getRawJson() != null && !opp.getRawJson().isEmpty()) {
            Object description = opp.getRawJson().get("description");
            if (description != null) {
                sb.append("\n상세 설명:\n").append(description);
            }
        }
        return sb.toString();
    }
}
