package com.biddingagency.domain.strategy.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.analysis.entity.BidAnalysis;
import com.biddingagency.domain.analysis.entity.BidDecision;
import com.biddingagency.domain.analysis.entity.BidVerdict;
import com.biddingagency.domain.analysis.repository.BidAnalysisRepository;
import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.analysis.service.BidAnalysisService.DecisionConditions;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.AIWorkflowService;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.strategy.WinStrategyException;
import com.biddingagency.domain.strategy.WinStrategyException.ApproveBlocker;
import com.biddingagency.domain.strategy.WinStrategyException.Reason;
import com.biddingagency.domain.strategy.dto.WinStrategyDto.Overview;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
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

import static com.biddingagency.domain.strategy.entity.EvaluationRating.COMPARATIVE;
import static com.biddingagency.domain.strategy.entity.EvaluationRating.PASS_FAIL;
import static com.biddingagency.domain.strategy.entity.EvaluationRating.PRICE;
import static com.biddingagency.domain.strategy.entity.EvaluationRating.UNKNOWN;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.REQ_1;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.REQ_2;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.evaluation;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.gateStrategy;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.tradeoffStrategy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

/** TC-DOC-325~333, 339, 345~352: 수주 전략 회차와 승인 관문 (CR-171, BID-DOC-010, BIZ-117~121) */
@ExtendWith(MockitoExtension.class)
class WinStrategyServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    /** 폴링 5000ms x 360회 = 30분 */
    private static final Duration LIMIT = Duration.ofMinutes(30);

    @Mock private WinStrategyRepository strategyRepository;
    @Mock private WinStrategyConfirmationRepository confirmationRepository;
    @Mock private BidAnalysisRepository analysisRepository;
    @Mock private BidAnalysisService analysisService;
    @Mock private BidRequestRepository bidRequestRepository;
    @Mock private ComplianceService complianceService;
    @Mock private AIWorkflowService aiWorkflowService;
    @Mock private com.biddingagency.domain.proposal.service.DocumentCompositionService documentCompositionService;

    private final MovableClock clock = new MovableClock(Instant.parse("2026-11-10T01:00:00Z"));
    private final Map<UUID, WinStrategy> store = new LinkedHashMap<>();
    private final List<WinStrategyConfirmation> confirmations = new ArrayList<>();
    private final UUID adminId = UUID.randomUUID();

    private WinStrategyService service;
    private BidRequest bid;
    private BidAnalysis analysis;

    @BeforeEach
    void setUp() {
        service = new WinStrategyService(strategyRepository, confirmationRepository, analysisRepository, analysisService, bidRequestRepository,
                complianceService, aiWorkflowService, documentCompositionService, new ObjectMapper(), clock, 5000, 360);
        bid = bidIn(BidRequestState.ANALYZING);
        analysis = analysisDone();

        lenient().when(strategyRepository.save(any(WinStrategy.class))).thenAnswer(inv -> {
            WinStrategy s = inv.getArgument(0);
            if (s.getId() == null) TestHelper.withId(s);
            store.put(s.getId(), s);
            return s;
        });
        lenient().when(confirmationRepository.save(any(WinStrategyConfirmation.class))).thenAnswer(inv -> {
            WinStrategyConfirmation c = inv.getArgument(0);
            if (c.getId() == null) TestHelper.withId(c);
            confirmations.add(c);
            return c;
        });
        lenient().when(confirmationRepository.findByBidAnalysisIdAndInputDecidedAtOrderByConfirmedAtAsc(any(), any()))
                .thenAnswer(inv -> confirmations.stream()
                        .filter(c -> c.getBidAnalysisId().equals(inv.getArgument(0))
                                && c.getInputDecidedAt().equals(inv.getArgument(1)))
                        .sorted(Comparator.comparing(WinStrategyConfirmation::getConfirmedAt))
                        .toList());
        lenient().when(confirmationRepository.findByBidAnalysisIdAndInputDecidedAtAndConditionHash(any(), any(), any()))
                .thenAnswer(inv -> confirmations.stream()
                        .filter(c -> c.getBidAnalysisId().equals(inv.getArgument(0))
                                && c.getInputDecidedAt().equals(inv.getArgument(1))
                                && c.getConditionHash().equals(inv.getArgument(2)))
                        .findFirst());
        lenient().when(strategyRepository.findById(any()))
                .thenAnswer(inv -> Optional.ofNullable(store.get(inv.<UUID>getArgument(0))));
        lenient().when(strategyRepository.findFirstByBidRequestIdOrderByStartedAtDesc(any()))
                .thenAnswer(inv -> store.values().stream()
                        .filter(s -> s.getBidRequestId().equals(inv.getArgument(0)))
                        .max(Comparator.comparing(WinStrategy::getStartedAt)));
        lenient().when(analysisRepository.findFirstByBidRequestIdOrderByStartedAtDesc(bid.getId()))
                .thenAnswer(inv -> Optional.of(analysis));
        lenient().when(analysisService.decisionConditions(bid.getId()))
                .thenAnswer(inv -> new DecisionConditions(analysis.getId(), List.of()));
        lenient().when(documentCompositionService.noticeReady(any())).thenReturn(true);
        lenient().when(complianceService.designInputLines(bid.getOpportunity().getId()))
                .thenReturn(List.of(Map.of("reqId", REQ_1), Map.of("reqId", REQ_2)));
    }

    // ─── 준비 ───────────────────────────────────────────────────────────

    private BidRequest bidIn(BidRequestState state) {
        Opportunity opp = TestHelper.withId(Opportunity.builder().noticeId("N-1").title("견본 공고").build());
        BidRequest b = TestHelper.withId(BidRequest.builder().state(state).opportunity(opp)
                .stateHistory(new ArrayList<>()).build());
        lenient().when(bidRequestRepository.findByIdForUpdate(b.getId())).thenReturn(Optional.of(b));
        lenient().when(bidRequestRepository.findById(b.getId())).thenReturn(Optional.of(b));
        return b;
    }

    private BidAnalysis analysisDone() {
        LocalDateTime t = now().minusHours(1);
        BidAnalysis a = TestHelper.withId(BidAnalysis.running(bid.getId(), adminId, t));
        a.markDone("{}", null, BidVerdict.STRONG_GO, "견본", "[]", "[]", "[]", "[]", t.plusMinutes(10));
        return a;
    }

    /** 관리자가 결정을 저장하고 그 결정으로 회차를 시작한다. 시각을 1분 밀어 앞 결정, 앞 회차와 가른다 */
    private WinStrategy decide(BidDecision decision, String note) {
        clock.advance(Duration.ofMinutes(1));
        analysis.decide(decision, note, adminId, now());
        service.startForDecision(bid.getId(), analysis, adminId);
        return latest();
    }

    /** 판정과 전략서를 저장해 작성 완료로 만든다 */
    private WinStrategy done(EvaluationRating[] ratings, Map<String, Object> strategy) {
        WinStrategy s = decide(BidDecision.GO, null);
        service.save(bid.getId(), s.getId(), Part.EVALUATION, evaluation(ratings), List.of());
        service.save(bid.getId(), s.getId(), Part.STRATEGY, strategy, List.of());
        return s;
    }

    private WinStrategy doneLpta() {
        return done(new EvaluationRating[]{PASS_FAIL, PRICE}, gateStrategy("LPTA", List.of(), "RESOLVED"));
    }

    private WinStrategy doneUnknown() {
        return done(new EvaluationRating[]{COMPARATIVE, UNKNOWN}, gateStrategy("UNKNOWN", List.of(), "RESOLVED"));
    }

    private WinStrategy latest() {
        return store.values().stream().max(Comparator.comparing(WinStrategy::getStartedAt)).orElseThrow();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static Reason reasonOf(Runnable call) {
        try {
            call.run();
        } catch (WinStrategyException e) {
            return e.getReason();
        }
        return null;
    }

    private static List<ApproveBlocker> blockersOf(Runnable call) {
        try {
            call.run();
        } catch (WinStrategyException e) {
            return e.getApproveBlockers();
        }
        return null;
    }

    // ─── 시작 (BIZ-117) ──────────────────────────────────────────────────

    @Test
    @DisplayName("TC-DOC-325 Go결정저장_수주전략회차시작")
    void Go결정저장_수주전략회차시작() {
        WinStrategy s = decide(BidDecision.GO, null);

        then(aiWorkflowService).should(times(1)).runWinStrategyAsync(bid.getId(), s.getId());
        assertThat(List.<Object>of(store.size(), s.getStatus(), s.getInputDecision(), s.getInputDecidedAt()))
                .containsExactly(1, WinStrategyStatus.RUNNING, BidDecision.GO, analysis.getDecidedAt());
    }

    @Test
    @DisplayName("TC-DOC-326 NoGo결정저장_시작안함")
    void NoGo결정저장_시작안함() {
        analysis.decide(BidDecision.NO_GO, "사유", adminId, now());

        service.startForDecision(bid.getId(), analysis, adminId);

        assertThat(store).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-327 같은결정시각회차있음_다시시작안함")
    void 같은결정시각회차있음_다시시작안함() {
        WinStrategy s = decide(BidDecision.GO, null);
        s.markFailed("견본", now());

        service.startForDecision(bid.getId(), analysis, adminId);

        assertThat(store).hasSize(1);
    }

    @Test
    @DisplayName("IT-10-154 1 TC-DOC-603 Go결정저장_분석끝난공고문없음_시작안함")
    void Go결정저장_분석끝난공고문없음_시작안함() {
        given(documentCompositionService.noticeReady(bid.getOpportunity().getId())).willReturn(false);

        analysis.decide(BidDecision.GO, null, adminId, now());
        boolean started = service.startForDecision(bid.getId(), analysis, adminId);

        assertThat(started).isFalse();
        assertThat(analysis.getAdminDecision()).isEqualTo(BidDecision.GO);
        assertThat(store).isEmpty();
        then(aiWorkflowService).should(never()).runWinStrategyAsync(any(), any());
    }

    @Test
    @DisplayName("IT-10-154 2 TC-DOC-603 개요_분석끝난공고문없음_시작막는사유")
    void 개요_분석끝난공고문없음_시작막는사유() {
        given(documentCompositionService.noticeReady(bid.getOpportunity().getId())).willReturn(false);
        analysis.decide(BidDecision.GO, null, adminId, now());

        Overview overview = service.overview(bid.getId());

        assertThat(overview.canStart()).isFalse();
        assertThat(overview.startBlockers()).containsExactly(Reason.NOTICE_NOT_READY);
    }

    @Test
    @DisplayName("IT-10-154 3 TC-DOC-603 다시쓰기와보완_분석끝난공고문없음_409")
    void 다시쓰기와보완_분석끝난공고문없음_409() {
        given(documentCompositionService.noticeReady(bid.getOpportunity().getId())).willReturn(false);
        analysis.decide(BidDecision.GO, null, adminId, now());

        assertThat(reasonOf(() -> service.rerun(bid.getId(), null, adminId))).isEqualTo(Reason.NOTICE_NOT_READY);
        assertThat(reasonOf(() -> service.supplement(bid.getId(), adminId))).isEqualTo(Reason.NOTICE_NOT_READY);
        assertThat(store).isEmpty();
        then(aiWorkflowService).should(never()).runWinStrategyAsync(any(), any());
    }

    @Test
    @DisplayName("TC-DOC-328 작성중_다시쓰기_409")
    void 작성중_다시쓰기_409() {
        decide(BidDecision.GO, null);

        assertThat(reasonOf(() -> service.rerun(bid.getId(), null, adminId))).isEqualTo(Reason.RUNNING);
    }

    @Test
    @DisplayName("TC-DOC-329 분석단계아님_다시쓰기_409")
    void 분석단계아님_다시쓰기_409() {
        analysis.decide(BidDecision.GO, null, adminId, now());
        bid.transitionTo(BidRequestState.GENERATING, adminId, "admin", "");

        assertThat(reasonOf(() -> service.rerun(bid.getId(), null, adminId))).isEqualTo(Reason.NOT_ANALYZING);
    }

    @Test
    @DisplayName("TC-DOC-330 조건부Go_조건목록_결정조건과관리자메모")
    void 조건부Go_조건목록_결정조건과관리자메모() {
        given(analysisService.decisionConditions(bid.getId()))
                .willAnswer(inv -> new DecisionConditions(analysis.getId(), List.of("보증 확보", "인력 확인")));

        WinStrategy s = decide(BidDecision.CONDITIONAL_GO, "현장 방문 확인");

        assertThat(service.goConditions(s)).containsExactly("보증 확보", "인력 확인", "현장 방문 확인");
    }

    @Test
    @DisplayName("TC-DOC-331 대기한도초과_작성실패")
    void 대기한도초과_작성실패() {
        decide(BidDecision.GO, null);
        clock.advance(LIMIT.plusMinutes(1));

        Overview overview = service.overview(bid.getId());

        assertThat(List.<Object>of(overview.strategy().status(), overview.strategy().failureReason()))
                .containsExactly(WinStrategyStatus.FAILED, WinStrategyService.TIMEOUT_REASON);
    }

    @Test
    @DisplayName("TC-DOC-332 다시쓰기_앞회차선택이어받음")
    void 다시쓰기_앞회차선택이어받음() {
        doneUnknown();
        clock.advance(Duration.ofMinutes(1));
        service.chooseMethod(bid.getId(), MethodChoice.TRADEOFF, "평가단 구성으로 판단", adminId);
        WinStrategy chosen = latest();
        service.save(bid.getId(), chosen.getId(), Part.EVALUATION, evaluation(COMPARATIVE, UNKNOWN), List.of());
        service.save(bid.getId(), chosen.getId(), Part.STRATEGY, tradeoffStrategy(List.of()), List.of());
        clock.advance(Duration.ofMinutes(1));

        service.rerun(bid.getId(), "가격 근거 보강", adminId);

        assertThat(latest().getMethodChoice()).isEqualTo(MethodChoice.TRADEOFF);
    }

    @Test
    @DisplayName("TC-DOC-333 보완회차_선택이어받지않음")
    void 보완회차_선택이어받지않음() {
        doneUnknown();
        clock.advance(Duration.ofMinutes(1));
        service.chooseMethod(bid.getId(), MethodChoice.LPTA, "적합 판정만 있다", adminId);
        latest().markFailed("견본", now());
        clock.advance(Duration.ofMinutes(1));

        service.supplement(bid.getId(), adminId);

        assertThat(List.<Object>of(latest().isSupplement(), String.valueOf(latest().getMethodChoice())))
                .containsExactly(true, "null");
    }

    // ─── 저장 ───────────────────────────────────────────────────────────

    @Test
    @DisplayName("TC-DOC-339 전략저장_판정없이_거절")
    void 전략저장_판정없이_거절() {
        WinStrategy s = decide(BidDecision.GO, null);

        assertThatThrownBy(() -> service.save(bid.getId(), s.getId(), Part.STRATEGY,
                gateStrategy("LPTA", List.of(), "RESOLVED"), List.of()))
                .hasMessageContaining("EVALUATION");
    }

    @Test
    @DisplayName("TC-DOC-345 전략저장_정상_작성완료")
    void 전략저장_정상_작성완료() {
        WinStrategy s = doneLpta();

        assertThat(List.<Object>of(s.getStatus(), s.getFinishedAt() != null))
                .containsExactly(WinStrategyStatus.DONE, true);
    }

    // ─── 승인과 평가 방식 선택 (BIZ-119) ─────────────────────────────────

    @Test
    @DisplayName("TC-DOC-346 승인_미상선택없음_409")
    void 승인_미상선택없음_409() {
        doneUnknown();

        assertThat(blockersOf(() -> service.approve(bid.getId(), null, adminId)))
                .containsExactly(ApproveBlocker.METHOD_UNKNOWN);
    }

    @Test
    @DisplayName("TC-DOC-347 승인_조건미해소_409")
    void 승인_조건미해소_409() {
        given(analysisService.decisionConditions(bid.getId()))
                .willAnswer(inv -> new DecisionConditions(analysis.getId(), List.of("보증 확보")));
        done(new EvaluationRating[]{PASS_FAIL}, gateStrategy("LPTA", List.of("보증 확보"), "OPEN"));

        assertThat(blockersOf(() -> service.approve(bid.getId(), null, adminId)))
                .containsExactly(ApproveBlocker.CONDITION_OPEN);
    }

    @Test
    @DisplayName("TC-DOC-348 승인_결정다시저장뒤_409")
    void 승인_결정다시저장뒤_409() {
        doneLpta();
        clock.advance(Duration.ofMinutes(1));
        analysis.decide(BidDecision.GO, null, adminId, now());

        assertThat(blockersOf(() -> service.approve(bid.getId(), null, adminId)))
                .containsExactly(ApproveBlocker.DECISION_CHANGED);
    }

    @Test
    @DisplayName("TC-DOC-349 승인_조건충족_승인자시각기록")
    void 승인_조건충족_승인자시각기록() {
        WinStrategy s = doneLpta();

        service.approve(bid.getId(), "검토 끝", adminId);

        assertThat(List.<Object>of(s.getApprovedBy(), s.getApprovedAt(), s.getApprovalNote()))
                .containsExactly(adminId, now(), "검토 끝");
    }

    @Test
    @DisplayName("TC-DOC-350 평가방식선택_미상인채진행_지금회차기록")
    void 평가방식선택_미상인채진행_지금회차기록() {
        WinStrategy s = doneUnknown();

        service.chooseMethod(bid.getId(), MethodChoice.PROCEED_UNKNOWN, "공고에 평가 방식이 없다", adminId);

        assertThat(List.<Object>of(store.size(), s.getMethodChoice())).containsExactly(1, MethodChoice.PROCEED_UNKNOWN);
    }

    @Test
    @DisplayName("TC-DOC-351 평가방식선택_LPTA_신규회차")
    void 평가방식선택_LPTA_신규회차() {
        doneUnknown();
        clock.advance(Duration.ofMinutes(1));

        service.chooseMethod(bid.getId(), MethodChoice.LPTA, "적합 판정만 있다", adminId);

        assertThat(List.<Object>of(store.size(), latest().getStatus(), latest().getMethodChoice()))
                .containsExactly(2, WinStrategyStatus.RUNNING, MethodChoice.LPTA);
    }

    @Test
    @DisplayName("TC-DOC-352 평가방식선택_계산값미상아님_409")
    void 평가방식선택_계산값미상아님_409() {
        doneLpta();

        assertThat(reasonOf(() -> service.chooseMethod(bid.getId(), MethodChoice.LPTA, "견본", adminId)))
                .isEqualTo(Reason.NOT_UNKNOWN);
    }

    @Test
    @DisplayName("평가방식선택_사유없음_400")
    void 평가방식선택_사유없음_400() {
        doneUnknown();

        assertThatThrownBy(() -> service.chooseMethod(bid.getId(), MethodChoice.LPTA, " ", adminId))
                .isInstanceOfSatisfying(WinStrategyException.class,
                        e -> assertThat(e.getCode()).isEqualTo("METHOD_REASON_REQUIRED"));
    }

    @Test
    @DisplayName("미상인채진행_승인됨_따르는평가방식UNKNOWN")
    void 미상인채진행_승인됨() {
        WinStrategy s = doneUnknown();
        service.chooseMethod(bid.getId(), MethodChoice.PROCEED_UNKNOWN, "공고에 평가 방식이 없다", adminId);

        service.approve(bid.getId(), null, adminId);

        assertThat(List.<Object>of(s.isApproved(), s.effectiveMethod())).containsExactly(true, EvaluationMethod.UNKNOWN);
    }

    // ─── 전이 가드와 목차 설계 입력 (BIZ-120, BIZ-121) ───────────────────

    @Test
    @DisplayName("BIZ-120 승인뒤결정다시저장_전이가드거부")
    void 승인뒤결정다시저장_전이가드거부() {
        doneLpta();
        service.approve(bid.getId(), null, adminId);
        clock.advance(Duration.ofMinutes(1));
        analysis.decide(BidDecision.GO, null, adminId, now());

        assertThatThrownBy(() -> service.requireApproved(bid.getId()))
                .isInstanceOfSatisfying(WinStrategyException.class,
                        e -> assertThat(e.getCode()).isEqualTo("WIN_STRATEGY_REQUIRED"));
    }

    @Test
    @DisplayName("BIZ-120 승인전략_전이가드통과")
    void 승인전략_전이가드통과() {
        doneLpta();
        service.approve(bid.getId(), null, adminId);

        assertThatCode(() -> service.requireApproved(bid.getId())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("BIZ-121 승인전략_설계입력칸")
    void 승인전략_설계입력칸() {
        doneLpta();
        service.approve(bid.getId(), null, adminId);

        Map<String, Object> design = service.approvedForDesign(bid.getId());

        assertThat(List.<Object>of(design.get("method"), ((List<?>) design.get("hotButtons")).size(),
                design.containsKey("competition"))).containsExactly("LPTA", 1, false);
    }

    @Test
    @DisplayName("BIZ-121 미승인_설계입력없음")
    void 미승인_설계입력없음() {
        doneLpta();

        assertThat(service.approvedForDesign(bid.getId())).isNull();
    }

    // ─── 고객 확인 (CR-171 후속, BIZ-124) ─────────────────────────────────

    private static final String COND = "보증 확보";

    /** 결정 조건 하나가 미해소인 작성 완료 회차 */
    private WinStrategy doneWithOpenCondition() {
        given(analysisService.decisionConditions(bid.getId()))
                .willAnswer(inv -> new DecisionConditions(analysis.getId(), List.of(COND)));
        return done(new EvaluationRating[]{PASS_FAIL}, gateStrategy("LPTA", List.of(COND), "OPEN"));
    }

    /** 회차가 끝난 뒤 시각에 충족 확인을 기록한다 */
    private Overview confirmLater(String note) {
        return confirmLater(ConfirmationResult.MET, note);
    }

    /** 회차가 끝난 뒤 시각에 고객 확인을 그 결과로 기록한다 (CR-221) */
    private Overview confirmLater(ConfirmationResult result, String note) {
        clock.advance(Duration.ofMinutes(1));
        return service.confirm(bid.getId(), COND, result, note, adminId);
    }

    private WinStrategy rerunLater() {
        clock.advance(Duration.ofMinutes(1));
        service.rerun(bid.getId(), null, adminId);
        return latest();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> resolvedByCustomer() {
        Map<String, Object> body = gateStrategy("LPTA", List.of(COND), "RESOLVED");
        ((Map<String, Object>) ((List<Object>) body.get("conditionResolutions")).get(0)).put("needsCustomer", false);
        return body;
    }

    private static String codeOf(Runnable call) {
        try {
            call.run();
        } catch (WinStrategyException e) {
            return e.getCode();
        }
        return null;
    }

    @Test
    @DisplayName("TC-DOC-359 고객확인기록_완료미승인_개요에실림")
    void 고객확인기록_완료미승인_개요에실림() {
        doneWithOpenCondition();

        Overview o = confirmLater("고객이 이행보증서 발급을 확인함");

        assertThat(List.<Object>of(o.strategy().confirmations().get(0).condition(),
                o.strategy().confirmations().get(0).note(), o.strategy().unappliedConfirmations()))
                .containsExactly(COND, "고객이 이행보증서 발급을 확인함", 1);
    }

    @Test
    @DisplayName("TC-DOC-360 고객확인기록_같은조건다시_한줄로바뀜")
    void 고객확인기록_같은조건다시_한줄로바뀜() {
        doneWithOpenCondition();
        confirmLater("첫 확인");

        Overview o = confirmLater("두 번째 확인");

        assertThat(List.<Object>of(o.strategy().confirmations().size(), o.strategy().confirmations().get(0).note()))
                .containsExactly(1, "두 번째 확인");
    }

    @Test
    @DisplayName("TC-DOC-361 고객확인기록_목록에없는조건_400")
    void 고객확인기록_목록에없는조건_400() {
        doneWithOpenCondition();

        assertThat(codeOf(() -> service.confirm(bid.getId(), "없는 조건", ConfirmationResult.MET, "확인함", adminId)))
                .isEqualTo("CONDITION_UNKNOWN");
    }

    @Test
    @DisplayName("TC-DOC-362 고객확인기록_빈내용_400")
    void 고객확인기록_빈내용_400() {
        doneWithOpenCondition();

        assertThat(codeOf(() -> service.confirm(bid.getId(), COND, ConfirmationResult.MET, "  ", adminId)))
                .isEqualTo("CONFIRMATION_NOTE_REQUIRED");
    }

    @Test
    @DisplayName("TC-DOC-363 고객확인기록_작성중_409")
    void 고객확인기록_작성중_409() {
        decide(BidDecision.GO, null);

        assertThat(reasonOf(() -> service.confirm(bid.getId(), COND, ConfirmationResult.MET, "확인함", adminId))).isEqualTo(Reason.NOT_DONE);
    }

    @Test
    @DisplayName("TC-DOC-364 고객확인기록_승인된회차_409")
    void 고객확인기록_승인된회차_409() {
        doneLpta();
        service.approve(bid.getId(), null, adminId);

        assertThat(reasonOf(() -> service.confirm(bid.getId(), COND, ConfirmationResult.MET, "확인함", adminId)))
                .isEqualTo(Reason.ALREADY_APPROVED);
    }

    @Test
    @DisplayName("TC-DOC-365 고객확인기록_결정변경_409")
    void 고객확인기록_결정변경_409() {
        doneWithOpenCondition();
        clock.advance(Duration.ofMinutes(1));
        analysis.decide(BidDecision.GO, null, adminId, now());

        assertThat(reasonOf(() -> service.confirm(bid.getId(), COND, ConfirmationResult.MET, "확인함", adminId)))
                .isEqualTo(Reason.DECISION_CHANGED);
    }

    @Test
    @DisplayName("TC-DOC-366 전략입력_고객확인_conditionConfirmations실림")
    void 전략입력_고객확인_conditionConfirmations실림() {
        doneWithOpenCondition();
        confirmLater("고객이 이행보증서 발급을 확인함");

        WinStrategy next = rerunLater();

        assertThat(service.conditionConfirmations(next))
                .containsExactly(Map.of("condition", COND, "result", "MET", "note", "고객이 이행보증서 발급을 확인함"));
    }

    @Test
    @DisplayName("TC-DOC-367 전략입력_다른결정의고객확인_안실림")
    void 전략입력_다른결정의고객확인_안실림() {
        doneWithOpenCondition();
        confirmLater("확인함");

        WinStrategy next = decide(BidDecision.GO, null);

        assertThat(service.conditionConfirmations(next)).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-368 전략저장_고객확인조건OPEN_거부")
    void 전략저장_고객확인조건OPEN_거부() {
        doneWithOpenCondition();
        confirmLater("확인함");
        WinStrategy next = rerunLater();
        service.save(bid.getId(), next.getId(), Part.EVALUATION, evaluation(PASS_FAIL), List.of());

        assertThatThrownBy(() -> service.save(bid.getId(), next.getId(), Part.STRATEGY,
                gateStrategy("LPTA", List.of(COND), "OPEN"), List.of()))
                .hasMessageStartingWith("conditionResolutions[0]");
    }

    @Test
    @DisplayName("TC-DOC-369 전략저장_고객확인조건RESOLVED_DONE")
    void 전략저장_고객확인조건RESOLVED_DONE() {
        doneWithOpenCondition();
        confirmLater("확인함");
        WinStrategy next = rerunLater();
        service.save(bid.getId(), next.getId(), Part.EVALUATION, evaluation(PASS_FAIL), List.of());

        service.save(bid.getId(), next.getId(), Part.STRATEGY, resolvedByCustomer(), List.of());

        assertThat(next.getStatus()).isEqualTo(WinStrategyStatus.DONE);
    }

    @Test
    @DisplayName("TC-DOC-370 승인_고객확인만있고OPEN_막힘")
    void 승인_고객확인만있고OPEN_막힘() {
        doneWithOpenCondition();
        confirmLater("확인함");

        assertThat(blockersOf(() -> service.approve(bid.getId(), null, adminId)))
                .containsExactly(ApproveBlocker.CONDITION_OPEN);
    }

    @Test
    @DisplayName("TC-DOC-371 개요_기록뒤새회차_반영안된수0")
    void 개요_기록뒤새회차_반영안된수0() {
        doneWithOpenCondition();
        confirmLater("확인함");
        rerunLater();

        assertThat(service.overview(bid.getId()).strategy().unappliedConfirmations()).isZero();
    }

    private static final String COND_2 = "등록증 보유";

    /** 결정 조건 둘이 미해소인 작성 완료 회차 */
    private WinStrategy doneWithTwoOpenConditions() {
        given(analysisService.decisionConditions(bid.getId()))
                .willAnswer(inv -> new DecisionConditions(analysis.getId(), List.of(COND, COND_2)));
        return done(new EvaluationRating[]{PASS_FAIL}, gateStrategy("LPTA", List.of(COND, COND_2), "OPEN"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> notMetResolution(String status, boolean needsCustomer) {
        Map<String, Object> body = gateStrategy("LPTA", List.of(COND), status);
        ((Map<String, Object>) ((List<Object>) body.get("conditionResolutions")).get(0)).put("needsCustomer", needsCustomer);
        return body;
    }

    /** 미충족 확인을 기록하고 그 확인을 입력으로 받은 다음 회차를 평가 방식까지 저장한다 */
    private WinStrategy notMetThenRerun() {
        doneWithOpenCondition();
        confirmLater(ConfirmationResult.NOT_MET, "당사는 이 등록증을 보유하고 있지 않습니다");
        WinStrategy next = rerunLater();
        service.save(bid.getId(), next.getId(), Part.EVALUATION, evaluation(PASS_FAIL), List.of());
        return next;
    }

    @Test
    @DisplayName("IT-10-222 2 TC-DOC-737 고객확인기록_미충족_개요에실림")
    void 고객확인기록_미충족_개요에실림() {
        doneWithOpenCondition();

        Overview o = confirmLater(ConfirmationResult.NOT_MET, "당사는 이 등록증을 보유하고 있지 않습니다");

        assertThat(List.<Object>of(o.strategy().confirmations().get(0).result(), o.strategy().confirmations().get(0).note()))
                .containsExactly(ConfirmationResult.NOT_MET, "당사는 이 등록증을 보유하고 있지 않습니다");
    }

    @Test
    @DisplayName("IT-10-223 2 TC-DOC-738 고객확인기록_결과없음_거부")
    void 고객확인기록_결과없음_거부() {
        doneWithOpenCondition();

        String code = codeOf(() -> service.confirm(bid.getId(), COND, null, "확인함", adminId));

        assertThat(List.<Object>of(code, service.overview(bid.getId()).strategy().confirmations().size()))
                .containsExactly("CONFIRMATION_RESULT_REQUIRED", 0);
    }

    @Test
    @DisplayName("IT-10-224 3 TC-DOC-739 고객확인기록_같은조건다시_결과바뀜")
    void 고객확인기록_같은조건다시_결과바뀜() {
        doneWithOpenCondition();
        confirmLater(ConfirmationResult.MET, "보유 확인");

        Overview o = confirmLater(ConfirmationResult.NOT_MET, "보유하지 않음");

        assertThat(List.<Object>of(o.strategy().confirmations().size(), o.strategy().confirmations().get(0).result(),
                o.strategy().confirmations().get(0).note()))
                .containsExactly(1, ConfirmationResult.NOT_MET, "보유하지 않음");
    }

    @Test
    @DisplayName("TC-DOC-740 전략입력_고객확인_결과실림")
    void 전략입력_고객확인_결과실림() {
        doneWithTwoOpenConditions();
        clock.advance(Duration.ofMinutes(1));
        service.confirm(bid.getId(), COND, ConfirmationResult.MET, "발급 확인", adminId);
        service.confirm(bid.getId(), COND_2, ConfirmationResult.NOT_MET, "보유하지 않음", adminId);

        WinStrategy next = rerunLater();

        assertThat(service.conditionConfirmations(next)).containsExactly(
                Map.of("condition", COND, "result", "MET", "note", "발급 확인"),
                Map.of("condition", COND_2, "result", "NOT_MET", "note", "보유하지 않음"));
    }

    @Test
    @DisplayName("TC-DOC-741 전략저장_미충족확인조건OPEN_DONE")
    void 전략저장_미충족확인조건OPEN_DONE() {
        WinStrategy next = notMetThenRerun();

        service.save(bid.getId(), next.getId(), Part.STRATEGY, notMetResolution("OPEN", false), List.of());

        assertThat(next.getStatus()).isEqualTo(WinStrategyStatus.DONE);
    }

    @Test
    @DisplayName("IT-10-225 TC-DOC-742 전략저장_미충족확인조건RESOLVED_DONE")
    void 전략저장_미충족확인조건RESOLVED_DONE() {
        WinStrategy next = notMetThenRerun();

        service.save(bid.getId(), next.getId(), Part.STRATEGY, notMetResolution("RESOLVED", false), List.of());

        assertThat(next.getStatus()).isEqualTo(WinStrategyStatus.DONE);
    }

    @Test
    @DisplayName("IT-10-222 3 TC-DOC-743 전략저장_미충족확인조건고객확인필요_거부")
    void 전략저장_미충족확인조건고객확인필요_거부() {
        WinStrategy next = notMetThenRerun();

        assertThatThrownBy(() -> service.save(bid.getId(), next.getId(), Part.STRATEGY,
                notMetResolution("OPEN", true), List.of()))
                .hasMessageStartingWith("conditionResolutions[0]");
    }

    @Test
    @DisplayName("IT-10-222 4 TC-DOC-744 승인_미충족확인조건OPEN_막힘")
    void 승인_미충족확인조건OPEN_막힘() {
        WinStrategy next = notMetThenRerun();
        service.save(bid.getId(), next.getId(), Part.STRATEGY, notMetResolution("OPEN", false), List.of());

        assertThat(blockersOf(() -> service.approve(bid.getId(), null, adminId)))
                .containsExactly(ApproveBlocker.CONDITION_OPEN);
    }

    /** 고객 확인을 기록하고 그 확인을 입력으로 받은 다음 회차를 작성 완료까지 만든다. 기록 시각을 돌려준다 */
    private LocalDateTime confirmedThenRerunDone(String note) {
        doneWithOpenCondition();
        confirmLater(note);
        LocalDateTime recordedAt = now();
        WinStrategy next = rerunLater();
        service.save(bid.getId(), next.getId(), Part.EVALUATION, evaluation(PASS_FAIL), List.of());
        service.save(bid.getId(), next.getId(), Part.STRATEGY, resolvedByCustomer(), List.of());
        return recordedAt;
    }

    @Test
    @DisplayName("TC-DOC-582 고객확인_승인회차_시작전기록_넘김")
    void 고객확인_승인회차_시작전기록_넘김() {
        LocalDateTime recordedAt = confirmedThenRerunDone("고객이 이행보증서 발급을 확인함");
        service.approve(bid.getId(), null, adminId);

        assertThat(service.confirmedConditions(bid.getId()))
                .extracting(WinStrategyService.ConfirmedCondition::condition, WinStrategyService.ConfirmedCondition::note,
                        WinStrategyService.ConfirmedCondition::confirmedAt)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(COND, "고객이 이행보증서 발급을 확인함", recordedAt));
    }

    @Test
    @DisplayName("IT-10-147 1 TC-DOC-583 고객확인_승인전_빈목록")
    void 고객확인_승인전_빈목록() {
        confirmedThenRerunDone("확인함");

        assertThat(service.confirmedConditions(bid.getId())).isEmpty();
    }

    @Test
    @DisplayName("IT-10-147 2 TC-DOC-584 고객확인_다른입찰분석회차_뺌")
    void 고객확인_다른입찰분석회차_뺌() {
        confirmedThenRerunDone("확인함");
        service.approve(bid.getId(), null, adminId);
        clock.advance(Duration.ofMinutes(1));
        analysis = analysisDone();
        analysis.decide(BidDecision.GO, null, adminId, now());

        assertThat(service.confirmedConditions(bid.getId())).isEmpty();
    }

    @Test
    @DisplayName("IT-10-147 3 TC-DOC-585 고객확인_회차시작뒤기록_뺌")
    void 고객확인_회차시작뒤기록_뺌() {
        confirmedThenRerunDone("첫 확인");
        confirmLater("회차 시작 뒤 다시 적은 확인");
        service.approve(bid.getId(), null, adminId);

        assertThat(service.confirmedConditions(bid.getId())).isEmpty();
    }

    @Test
    @DisplayName("IT-10-147 4 TC-DOC-586 고객확인_조건글이지금결정조건에없음_뺌")
    void 고객확인_조건글이지금결정조건에없음_뺌() {
        confirmedThenRerunDone("확인함");
        service.approve(bid.getId(), null, adminId);
        given(analysisService.decisionConditions(bid.getId()))
                .willAnswer(inv -> new DecisionConditions(analysis.getId(), List.of("다른 조건")));

        assertThat(service.confirmedConditions(bid.getId())).isEmpty();
    }

    /** 결정을 다시 정한 시각과 회차 시작 시각을 앞 것과 가르려고 쓴다 */
    private static final class MovableClock extends Clock {
        private Instant instant;

        MovableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration d) {
            instant = instant.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return SEOUL;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
