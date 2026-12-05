package com.biddingagency.domain.strategy.service;

import com.biddingagency.common.ContentHash;
import com.biddingagency.domain.analysis.entity.BidAnalysis;
import com.biddingagency.domain.analysis.entity.BidDecision;
import com.biddingagency.domain.analysis.repository.BidAnalysisRepository;
import com.biddingagency.domain.analysis.service.BidAnalysisBodyValidator;
import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.AIWorkflowService;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.strategy.WinStrategyException;
import com.biddingagency.domain.strategy.WinStrategyException.ApproveBlocker;
import com.biddingagency.domain.strategy.WinStrategyException.Reason;
import com.biddingagency.domain.strategy.dto.WinStrategyDto.Confirmation;
import com.biddingagency.domain.strategy.dto.WinStrategyDto.Overview;
import com.biddingagency.domain.strategy.dto.WinStrategyDto.Strategy;
import com.biddingagency.domain.strategy.entity.ConfirmationResult;
import com.biddingagency.domain.strategy.entity.EvaluationMethod;
import com.biddingagency.domain.strategy.entity.EvaluationRating;
import com.biddingagency.domain.strategy.entity.MethodChoice;
import com.biddingagency.domain.strategy.entity.WinStrategy;
import com.biddingagency.domain.strategy.entity.WinStrategyConfirmation;
import com.biddingagency.domain.strategy.entity.WinStrategyStatus;
import com.biddingagency.domain.strategy.repository.WinStrategyConfirmationRepository;
import com.biddingagency.domain.strategy.repository.WinStrategyRepository;
import com.biddingagency.domain.strategy.service.WinStrategyBodyValidator.Part;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 수주 전략과 관리자 승인 관문 (CR-171, BID-DOC-010, BIZ-117~121).
 *
 * Go 나 조건부 Go 결정을 저장하면 회차를 시작하고, 워크플로우가 두 단계로 저장한 판정과 전략서에 서버 계산을 붙인다.
 * 승인은 회차가 기댄 결정과 지금 결정이 같을 때만 쓰이고, 승인된 지금 전략이 있어야 문서 작성 중으로 전환된다.
 * Aimbase 호출과 기다림은 {@link AIWorkflowService} 가 맡는다.
 */
@Slf4j
@Service
public class WinStrategyService {

    public static final String TIMEOUT_REASON = "작성 시간 초과";
    public static final String NO_STRATEGY_REASON = "수주 전략서가 저장되지 않음";
    static final String QUESTION_PART = "part";
    private static final TypeReference<List<Map<String, Object>>> QUESTION_LIST = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };
    /** 목차 설계가 받는 전략서 칸(BIZ-121). 경쟁 분석과 포지셔닝은 전략 단계 안에서만 쓴다 */
    private static final List<String> DESIGN_KEYS =
            List.of("hotButtons", "winningTheme", "whyUs", "delivery", "gateEvidence", "conditionResolutions");

    private final WinStrategyRepository strategyRepository;
    private final WinStrategyConfirmationRepository confirmationRepository;
    private final BidAnalysisRepository analysisRepository;
    private final BidAnalysisService analysisService;
    private final BidRequestRepository bidRequestRepository;
    private final ComplianceService complianceService;
    private final AIWorkflowService aiWorkflowService;
    private final DocumentCompositionService documentCompositionService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    /** 작성 중 기한. 워크플로우를 기다리는 상한(폴링 간격 x 횟수)과 같게 둔다 */
    private final Duration strategyLimit;

    public WinStrategyService(WinStrategyRepository strategyRepository,
                              WinStrategyConfirmationRepository confirmationRepository,
                              BidAnalysisRepository analysisRepository,
                              BidAnalysisService analysisService,
                              BidRequestRepository bidRequestRepository,
                              ComplianceService complianceService,
                              @Lazy AIWorkflowService aiWorkflowService,
                              DocumentCompositionService documentCompositionService,
                              ObjectMapper objectMapper,
                              Clock clock,
                              @Value("${app.aimbase.polling.interval-ms:3000}") long pollingIntervalMs,
                              @Value("${app.aimbase.polling.max-attempts:60}") int maxPollingAttempts) {
        this.strategyRepository = strategyRepository;
        this.confirmationRepository = confirmationRepository;
        this.analysisRepository = analysisRepository;
        this.analysisService = analysisService;
        this.bidRequestRepository = bidRequestRepository;
        this.complianceService = complianceService;
        this.aiWorkflowService = aiWorkflowService;
        this.documentCompositionService = documentCompositionService;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.strategyLimit = Duration.ofMillis(pollingIntervalMs * maxPollingAttempts);
    }

    // ─── 관리자 화면 ─────────────────────────────────────────────────────

    @Transactional
    public Overview overview(UUID bidRequestId) {
        return overviewOf(bidRequest(bidRequestId));
    }

    /** 수주 전략 작성과 다시 쓰기. 같은 입찰 분석 회차의 앞 회차가 고정한 평가 방식은 이어진다 */
    @Transactional
    public Overview rerun(UUID bidRequestId, String instruction, UUID adminId) {
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        BidAnalysis analysis = currentAnalysis(bidRequestId);
        WinStrategy current = current(bidRequestId);
        requireStartable(bidRequest, analysis, current);
        WinStrategy started = start(bidRequestId, analysis, current, adminId, false, blankToNull(instruction), null, null);
        log.info("[CR-171] 수주 전략 다시 쓰기: bidRequest={}, strategy={}", bidRequestId, started.getId());
        return overviewOf(bidRequest);
    }

    /** 평가 방식 보완. 공고 사실 전부와 원문까지 다시 읽고, 앞 회차의 선택은 잇지 않는다(BIZ-118) */
    @Transactional
    public Overview supplement(UUID bidRequestId, UUID adminId) {
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        BidAnalysis analysis = currentAnalysis(bidRequestId);
        WinStrategy current = current(bidRequestId);
        requireStartable(bidRequest, analysis, current);
        WinStrategy started = start(bidRequestId, analysis, current, adminId, true, null, null, null);
        log.info("[CR-171] 평가 방식 보완: bidRequest={}, strategy={}", bidRequestId, started.getId());
        return overviewOf(bidRequest);
    }

    /**
     * 평가 방식 선택(BIZ-119). 계산값이 미상인 작성 완료 회차에서만 된다.
     * LPTA, TRADEOFF 는 그 선택으로 신규 회차를 작성하고 PROCEED_UNKNOWN 은 지금 회차에 기록한다
     */
    @Transactional
    public Overview chooseMethod(UUID bidRequestId, MethodChoice choice, String reason, UUID adminId) {
        String trimmed = blankToNull(reason);
        if (trimmed == null) {
            throw WinStrategyException.reasonRequired();
        }
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        if (bidRequest.getState() != BidRequestState.ANALYZING) {
            throw WinStrategyException.notAllowed(Reason.NOT_ANALYZING);
        }
        WinStrategy current = current(bidRequestId);
        if (current == null || !current.isDone()) {
            throw WinStrategyException.notAllowed(Reason.NOT_DONE);
        }
        if (current.getEvaluationMethod() != EvaluationMethod.UNKNOWN) {
            throw WinStrategyException.notAllowed(Reason.NOT_UNKNOWN);
        }
        if (!choice.startsRun()) {
            current.chooseMethod(choice, trimmed, adminId, now());
            log.info("[CR-171] 미상인 채 진행: bidRequest={}, strategy={}", bidRequestId, current.getId());
            return overviewOf(bidRequest);
        }
        BidAnalysis analysis = currentAnalysis(bidRequestId);
        requireStartable(bidRequest, analysis, current);
        WinStrategy started = start(bidRequestId, analysis, current, adminId, false, null, choice, trimmed);
        log.info("[CR-171] 평가 방식 선택 {}: bidRequest={}, strategy={}", choice, bidRequestId, started.getId());
        return overviewOf(bidRequest);
    }

    /** 승인(BIZ-119). 막는 사유가 하나라도 있으면 그 목록으로 거부한다 */
    @Transactional
    public Overview approve(UUID bidRequestId, String note, UUID adminId) {
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        WinStrategy current = current(bidRequestId);
        List<ApproveBlocker> blockers = approveBlockers(current, currentAnalysis(bidRequestId));
        if (!blockers.isEmpty()) {
            throw WinStrategyException.notApprovable(blockers);
        }
        current.approve(adminId, blankToNull(note), now());
        log.info("[CR-171] 수주 전략 승인: bidRequest={}, strategy={}", bidRequestId, current.getId());
        return overviewOf(bidRequest);
    }

    /**
     * 고객 확인 기록(BIZ-124). 지금 회차가 그 결정으로 작성 완료되고 승인 전일 때, 그 회차의 조건마다 결과와 내용을 남긴다.
     * 기록은 회차의 입력 결정에 묶이고 같은 조건을 다시 기록하면 바뀐다. 승인 조건은 바뀌지 않아 다시 쓰기로 반영한다
     */
    @Transactional
    public Overview confirm(UUID bidRequestId, String condition, ConfirmationResult result, String note, UUID adminId) {
        if (result == null) {
            throw WinStrategyException.confirmationResultRequired();
        }
        String trimmed = blankToNull(note);
        if (trimmed == null) {
            throw WinStrategyException.confirmationNoteRequired();
        }
        BidRequest bidRequest = lockedBidRequest(bidRequestId);
        if (bidRequest.getState() != BidRequestState.ANALYZING) {
            throw WinStrategyException.notAllowed(Reason.NOT_ANALYZING);
        }
        BidAnalysis analysis = currentAnalysis(bidRequestId);
        if (analysis == null || analysis.getAdminDecision() == null || !analysis.getAdminDecision().allowsGeneration()) {
            throw WinStrategyException.notAllowed(Reason.NOT_GO);
        }
        WinStrategy current = current(bidRequestId);
        if (current == null || !current.isDone()) {
            throw WinStrategyException.notAllowed(Reason.NOT_DONE);
        }
        if (current.isApproved()) {
            throw WinStrategyException.notAllowed(Reason.ALREADY_APPROVED);
        }
        if (!linked(current, analysis)) {
            throw WinStrategyException.notAllowed(Reason.DECISION_CHANGED);
        }
        if (condition == null || !goConditions(current).contains(condition)) {
            throw WinStrategyException.conditionUnknown();
        }
        String hash = ContentHash.of(condition.getBytes(StandardCharsets.UTF_8));
        LocalDateTime now = now();
        confirmationRepository.findByBidAnalysisIdAndInputDecidedAtAndConditionHash(
                        current.getBidAnalysisId(), current.getInputDecidedAt(), hash)
                .ifPresentOrElse(c -> c.rewrite(result, trimmed, adminId, now),
                        () -> confirmationRepository.save(WinStrategyConfirmation.builder()
                                .bidRequestId(bidRequestId)
                                .bidAnalysisId(current.getBidAnalysisId())
                                .inputDecidedAt(current.getInputDecidedAt())
                                .conditionText(condition)
                                .conditionHash(hash)
                                .result(result)
                                .note(trimmed)
                                .confirmedBy(adminId)
                                .confirmedAt(now)
                                .build()));
        log.info("[CR-171] 고객 확인 기록: bidRequest={}, strategy={}, result={}", bidRequestId, current.getId(), result);
        return overviewOf(bidRequest);
    }

    /** 수주 전략 입력의 conditionConfirmations. 그 회차의 입력 결정에 묶이고 회차 시작 전에 기록한 것이다(BIZ-124) */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> conditionConfirmations(WinStrategy strategy) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (WinStrategyConfirmation c : appliedConfirmations(strategy)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("condition", c.getConditionText());
            m.put("result", c.getResult().name());
            m.put("note", c.getNote());
            out.add(m);
        }
        return out;
    }

    /**
     * BIZ-109: 절 작성, 절 검증, 제출 검사가 같은 목록을 쓴다. 승인된 지금 전략이 지금 입찰 분석 결정에 연결되고,
     * 그 회차를 시작하기 전에 기록했으며, 조건 글이 지금 결정 조건에 그대로 있는 것만이다.
     * 관리자 기재 조건은 결정 조건이 아니라서 제출 검사 조건과 맞지 않으므로 넘기지 않는다
     */
    @Transactional(readOnly = true)
    public List<ConfirmedCondition> confirmedConditions(UUID bidRequestId) {
        WinStrategy current = strategyRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bidRequestId).orElse(null);
        if (current == null || !current.isApproved() || !linked(current, currentAnalysis(bidRequestId))) {
            return List.of();
        }
        BidAnalysisService.DecisionConditions dc = analysisService.decisionConditions(bidRequestId);
        if (!current.getBidAnalysisId().equals(dc.analysisId())) {
            return List.of();
        }
        Set<String> texts = Set.copyOf(dc.texts());
        return appliedConfirmations(current).stream()
                .filter(c -> texts.contains(c.getConditionText()))
                .map(c -> new ConfirmedCondition(c.getConditionText(), c.getResult(), c.getNote(), c.getConfirmedBy(),
                        c.getConfirmedAt()))
                .toList();
    }

    /** result 가 MET 인 것만 해소와 절 작성 근거가 된다(BIZ-109 CR-221) */
    public record ConfirmedCondition(String condition, ConfirmationResult result, String note, UUID confirmedBy,
                                     LocalDateTime confirmedAt) {
        public boolean met() {
            return result.met();
        }
    }

    // ─── 입찰 분석 결정과 상태 전이 ─────────────────────────────────────

    /**
     * BIZ-117: 관리자 결정 저장 트랜잭션 안에서 부른다. Go 나 조건부 Go 면 회차를 만들고 커밋 뒤 워크플로우를 시작한다.
     * 지금 회차가 작성 중이거나 이 결정으로 이미 시작한 회차가 있으면 시작하지 않는다
     */
    @Transactional
    public boolean startForDecision(UUID bidRequestId, BidAnalysis analysis, UUID adminId) {
        BidDecision decision = analysis.getAdminDecision();
        if (decision == null || !decision.allowsGeneration()) {
            return false;
        }
        WinStrategy current = current(bidRequestId);
        if (current != null && (current.isRunning() || startedFrom(current, analysis))) {
            return false;
        }
        if (!noticeReady(bidRequest(bidRequestId))) {
            log.info("[CR-210] 분석이 끝난 공고문이 없어 수주 전략을 시작하지 않음: bidRequest={}", bidRequestId);
            return false;
        }
        WinStrategy started = start(bidRequestId, analysis, current, adminId, false, null, null, null);
        log.info("[CR-171] 수주 전략 시작: bidRequest={}, strategy={}, decision={}", bidRequestId, started.getId(), decision);
        return true;
    }

    /** BIZ-120: 분석에서 문서 작성 중으로 갈 때 지금 결정에 연결된 승인 전략이 있어야 한다 */
    @Transactional
    public void requireApproved(UUID bidRequestId) {
        WinStrategy current = current(bidRequestId);
        if (current == null || !current.isApproved() || !linked(current, currentAnalysis(bidRequestId))) {
            throw WinStrategyException.required();
        }
    }

    /** BIZ-121: 목차 설계 입력의 winStrategy. 승인된 지금 전략이 없으면 null 이다 */
    @Transactional(readOnly = true)
    public Map<String, Object> approvedForDesign(UUID bidRequestId) {
        WinStrategy current = strategyRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bidRequestId).orElse(null);
        if (current == null || !current.isApproved()) {
            return null;
        }
        Map<String, Object> body = parseMap(current.getStrategyJson());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("method", current.effectiveMethod() != null ? current.effectiveMethod().name() : null);
        for (String key : DESIGN_KEYS) {
            out.put(key, body.get(key));
        }
        return out;
    }

    // ─── 워크플로우 입력과 결과 ──────────────────────────────────────────

    @Transactional
    public void recordRun(UUID strategyId, String workflowRunId) {
        strategyRepository.findById(strategyId).ifPresent(s -> s.recordRun(workflowRunId));
    }

    /** 워크플로우가 끝났는데 작성 중이면 전략서가 저장되지 않은 것이다. 저장된 판정은 그대로 둔다 */
    @Transactional
    public void closeUnfinished(UUID strategyId) {
        strategyRepository.findById(strategyId).filter(WinStrategy::isRunning).ifPresent(s -> {
            s.markFailed(NO_STRATEGY_REASON, now());
            log.warn("[CR-171] 수주 전략 작성 실패: strategy={}, 사유={}", strategyId, NO_STRATEGY_REASON);
        });
    }

    /** 회차가 이 입찰 건의 것인지 확인한다. 입력 도구와 저장 도구가 쓴다 */
    @Transactional(readOnly = true)
    public WinStrategy strategyOf(UUID bidRequestId, UUID strategyId) {
        return strategyRepository.findById(strategyId)
                .filter(s -> s.getBidRequestId().equals(bidRequestId))
                .orElseThrow(() -> new IllegalArgumentException("이 입찰 건의 수주 전략 회차가 아닙니다: " + strategyId));
    }

    /** 회차를 시작할 때 고정한 조건부 Go 조건. 전략서의 조건 해소는 이 글자 그대로여야 한다 */
    public List<String> goConditions(WinStrategy strategy) {
        String json = strategy.getInputConditionsJson();
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, STRING_LIST);
        } catch (Exception e) {
            log.warn("[CR-171] 회차 조건 목록을 읽지 못함: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * save_win_strategy. 작성 중인 지금 회차에 EVALUATION, STRATEGY 순서로 저장한다.
     * 꼴이 틀리면 아무것도 바꾸지 않고 틀린 곳을 IllegalArgumentException 으로 알린다.
     * 같은 단계를 다시 저장하면 본문과 그 단계의 확인 필요를 바꾼다.
     */
    @Transactional
    public Map<String, Object> save(UUID bidRequestId, UUID strategyId, Part part, Map<String, Object> body,
                                    List<Object> questions) {
        WinStrategy s = strategyOf(bidRequestId, strategyId);
        if (!s.isRunning()) {
            throw new IllegalArgumentException("작성 중인 회차가 아니라 저장하지 않습니다: status=" + s.getStatus());
        }
        WinStrategy current = current(bidRequestId);
        if (current == null || !current.getId().equals(strategyId)) {
            throw new IllegalArgumentException("지금 수주 전략 회차가 아니라 저장하지 않습니다");
        }
        BidAnalysisBodyValidator.validateQuestions(questions);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("strategyId", strategyId.toString());
        out.put("part", part.name());
        switch (part) {
            case EVALUATION -> {
                List<EvaluationRating> ratings = WinStrategyBodyValidator.evaluation(body);
                s.saveEvaluation(toJson(body), EvaluationMethod.of(ratings));
                out.put("evaluationMethod", s.getEvaluationMethod().name());
                out.put("effectiveMethod", s.effectiveMethod().name());
            }
            case STRATEGY -> {
                if (s.getEvaluationJson() == null) {
                    throw new IllegalArgumentException("평가 방식 판정(EVALUATION)을 먼저 저장해야 합니다");
                }
                Map<String, ConfirmationResult> confirmed = appliedConfirmations(s).stream()
                        .collect(Collectors.toMap(WinStrategyConfirmation::getConditionText,
                                WinStrategyConfirmation::getResult, (a, b) -> b));
                WinStrategyBodyValidator.strategy(body, s.effectiveMethod(), goConditions(s), matrixReqIds(bidRequestId),
                        confirmed);
                s.markDone(toJson(body), now());
            }
        }
        List<Map<String, Object>> merged = mergeQuestions(s.getQuestionsJson(), part, questions);
        s.saveQuestions(toJson(merged));
        out.put("questions", merged.size());
        out.put("status", s.getStatus().name());
        log.info("[CR-171] 수주 전략 저장: strategy={}, part={}, 확인 필요={}건", strategyId, part, merged.size());
        return out;
    }

    // ─── 내부 ───────────────────────────────────────────────────────────

    private WinStrategy start(UUID bidRequestId, BidAnalysis analysis, WinStrategy previous, UUID startedBy,
                              boolean supplement, String instruction, MethodChoice choice, String choiceReason) {
        LocalDateTime now = now();
        WinStrategy.WinStrategyBuilder b = WinStrategy.builder()
                .bidRequestId(bidRequestId)
                .bidAnalysisId(analysis.getId())
                .status(WinStrategyStatus.RUNNING)
                .startedAt(now)
                .startedBy(startedBy)
                .inputDecision(analysis.getAdminDecision())
                .inputDecidedAt(analysis.getDecidedAt())
                .inputConditionsJson(toJson(conditionsFor(bidRequestId, analysis)))
                .supplement(supplement)
                .instruction(instruction);
        if (choice != null) {
            b.methodChoice(choice).methodChoiceReason(choiceReason).methodChosenBy(startedBy).methodChosenAt(now);
        } else if (!supplement && inheritsChoice(previous, analysis)) {
            b.methodChoice(previous.getMethodChoice())
                    .methodChoiceReason(previous.getMethodChoiceReason())
                    .methodChosenBy(previous.getMethodChosenBy())
                    .methodChosenAt(previous.getMethodChosenAt());
        }
        WinStrategy started = strategyRepository.save(b.build());
        UUID strategyId = started.getId();
        afterCommit(() -> aiWorkflowService.runWinStrategyAsync(bidRequestId, strategyId));
        return started;
    }

    /** 앞 회차가 같은 입찰 분석 회차에서 LPTA, TRADEOFF 로 고정했으면 잇는다. 미상인 채 진행은 그 회차에만 쓴다 */
    private static boolean inheritsChoice(WinStrategy previous, BidAnalysis analysis) {
        return previous != null && previous.getBidAnalysisId().equals(analysis.getId())
                && previous.getMethodChoice() != null && previous.getMethodChoice().startsRun();
    }

    /** 결정 조건(BID-DOC-009)과, 조건부 Go 면 관리자가 기재한 조건 */
    private List<String> conditionsFor(UUID bidRequestId, BidAnalysis analysis) {
        List<String> out = new ArrayList<>();
        BidAnalysisService.DecisionConditions dc = analysisService.decisionConditions(bidRequestId);
        if (analysis.getId().equals(dc.analysisId())) {
            out.addAll(dc.texts());
        }
        String note = blankToNull(analysis.getAdminNote());
        if (analysis.getAdminDecision() == BidDecision.CONDITIONAL_GO && note != null && !out.contains(note)) {
            out.add(note);
        }
        return out;
    }

    private void requireStartable(BidRequest bidRequest, BidAnalysis analysis, WinStrategy current) {
        List<Reason> blockers = startBlockers(bidRequest, analysis, current);
        if (!blockers.isEmpty()) {
            throw WinStrategyException.notAllowed(blockers.get(0));
        }
    }

    private List<Reason> startBlockers(BidRequest bidRequest, BidAnalysis analysis, WinStrategy current) {
        List<Reason> out = new ArrayList<>();
        if (bidRequest.getState() != BidRequestState.ANALYZING) out.add(Reason.NOT_ANALYZING);
        if (analysis == null || analysis.getAdminDecision() == null || !analysis.getAdminDecision().allowsGeneration()) {
            out.add(Reason.NOT_GO);
        }
        if (current != null && current.isRunning()) out.add(Reason.RUNNING);
        if (!noticeReady(bidRequest)) out.add(Reason.NOTICE_NOT_READY);
        return out;
    }

    /** BIZ-162: 입찰 건이 쓸 분석이 끝난 공고문이 있는지. 공개 여부는 보지 않는다 */
    private boolean noticeReady(BidRequest bidRequest) {
        return bidRequest.getOpportunity() != null
                && documentCompositionService.noticeReady(bidRequest.getOpportunity().getId());
    }

    private List<ApproveBlocker> approveBlockers(WinStrategy current, BidAnalysis analysis) {
        if (current == null) return List.of(ApproveBlocker.NOT_DONE);
        if (current.isApproved()) return List.of(ApproveBlocker.ALREADY_APPROVED);
        List<ApproveBlocker> out = new ArrayList<>();
        if (!current.isDone()) out.add(ApproveBlocker.NOT_DONE);
        if (!linked(current, analysis)) out.add(ApproveBlocker.DECISION_CHANGED);
        if (current.isDone() && current.getMethodChoice() == null
                && current.getEvaluationMethod() != EvaluationMethod.LPTA
                && current.getEvaluationMethod() != EvaluationMethod.TRADEOFF) {
            out.add(ApproveBlocker.METHOD_UNKNOWN);
        }
        if (current.isDone() && WinStrategyBodyValidator.hasOpenCondition(parse(current.getStrategyJson()))) {
            out.add(ApproveBlocker.CONDITION_OPEN);
        }
        return out;
    }

    /** 회차가 기댄 입찰 분석이 지금 분석이고, 그 결정이 Go 나 조건부 Go 이며 결정 시각이 회차 입력과 같다 */
    private static boolean linked(WinStrategy s, BidAnalysis analysis) {
        return analysis != null && s.getBidAnalysisId().equals(analysis.getId()) && startedFrom(s, analysis)
                && analysis.getAdminDecision() != null && analysis.getAdminDecision().allowsGeneration();
    }

    private static boolean startedFrom(WinStrategy s, BidAnalysis analysis) {
        return s.getBidAnalysisId().equals(analysis.getId())
                && s.getInputDecision() == analysis.getAdminDecision()
                && Objects.equals(s.getInputDecidedAt(), analysis.getDecidedAt());
    }

    private Overview overviewOf(BidRequest bidRequest) {
        UUID bidRequestId = bidRequest.getId();
        WinStrategy current = current(bidRequestId);
        BidAnalysis analysis = currentAnalysis(bidRequestId);
        List<Reason> startBlockers = startBlockers(bidRequest, analysis, current);
        List<ApproveBlocker> approveBlockers = approveBlockers(current, analysis);
        return new Overview(current != null ? toDto(current) : null, startBlockers.isEmpty(), startBlockers,
                approveBlockers.isEmpty(), approveBlockers);
    }

    /** 지금 전략. 작성 중이 대기 한도를 넘었으면 작성 실패로 바꾼다 */
    private WinStrategy current(UUID bidRequestId) {
        WinStrategy current = strategyRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bidRequestId).orElse(null);
        if (current != null && current.isStale(now(), strategyLimit)) {
            current.markFailed(TIMEOUT_REASON, now());
            log.warn("[CR-171] 수주 전략 시간 초과: strategy={}", current.getId());
        }
        return current;
    }

    private BidAnalysis currentAnalysis(UUID bidRequestId) {
        return analysisRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bidRequestId).orElse(null);
    }

    private Set<String> matrixReqIds(UUID bidRequestId) {
        BidRequest bidRequest = bidRequest(bidRequestId);
        return complianceService.designInputLines(bidRequest.getOpportunity().getId()).stream()
                .map(line -> line.get("reqId"))
                .filter(Objects::nonNull)
                .map(Object::toString)
                .collect(Collectors.toSet());
    }

    private List<Map<String, Object>> mergeQuestions(String existingJson, Part part, List<Object> questions) {
        List<Map<String, Object>> merged = new ArrayList<>();
        for (Map<String, Object> q : parseQuestions(existingJson)) {
            if (!part.name().equals(q.get(QUESTION_PART))) merged.add(q);
        }
        for (Object raw : questions) {
            @SuppressWarnings("unchecked")
            Map<String, Object> q = new LinkedHashMap<>((Map<String, Object>) raw);
            q.put(QUESTION_PART, part.name());
            merged.add(q);
        }
        return merged;
    }

    private List<WinStrategyConfirmation> confirmationsOf(WinStrategy s) {
        return confirmationRepository.findByBidAnalysisIdAndInputDecidedAtOrderByConfirmedAtAsc(
                s.getBidAnalysisId(), s.getInputDecidedAt());
    }

    private List<WinStrategyConfirmation> appliedConfirmations(WinStrategy s) {
        return confirmationsOf(s).stream().filter(c -> !c.getConfirmedAt().isAfter(s.getStartedAt())).toList();
    }

    private Strategy toDto(WinStrategy s) {
        List<WinStrategyConfirmation> confirmations = confirmationsOf(s);
        int unapplied = (int) confirmations.stream().filter(c -> c.getConfirmedAt().isAfter(s.getStartedAt())).count();
        return new Strategy(
                s.getId(), s.getStatus(), s.getStartedAt(), s.getFinishedAt(), s.getFailureReason(),
                s.isSupplement(), s.getInstruction(),
                s.getInputDecision(), s.getInputDecidedAt(), goConditions(s),
                parse(s.getEvaluationJson()), s.getEvaluationMethod(),
                s.getMethodChoice(), s.getMethodChoiceReason(), analysisService.person(s.getMethodChosenBy()),
                s.getMethodChosenAt(), s.effectiveMethod(),
                parse(s.getStrategyJson()), parseQuestions(s.getQuestionsJson()),
                analysisService.person(s.getApprovedBy()), s.getApprovedAt(), s.getApprovalNote(),
                analysisService.person(s.getStartedBy()),
                confirmations.stream().map(c -> new Confirmation(c.getConditionText(), c.getResult(), c.getNote(),
                        analysisService.person(c.getConfirmedBy()), c.getConfirmedAt())).toList(),
                unapplied);
    }

    private BidRequest bidRequest(UUID bidRequestId) {
        return bidRequestRepository.findById(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId));
    }

    private BidRequest lockedBidRequest(UUID bidRequestId) {
        return bidRequestRepository.findByIdForUpdate(bidRequestId)
                .orElseThrow(() -> new IllegalArgumentException("Bid request not found: " + bidRequestId));
    }

    private List<Map<String, Object>> parseQuestions(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            return objectMapper.readValue(json, QUESTION_LIST);
        } catch (Exception e) {
            log.warn("[CR-171] 확인 필요 목록을 읽지 못함: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMap(String json) {
        Object parsed = parse(json);
        return parsed instanceof Map ? (Map<String, Object>) parsed : Map.of();
    }

    private Object parse(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception e) {
            log.warn("[CR-171] 저장된 수주 전략 JSON 을 읽지 못함: {}", e.getMessage());
            return null;
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON 으로 바꾸지 못했습니다: " + e.getMessage());
        }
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
