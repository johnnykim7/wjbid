package com.biddingagency.domain.strategy.service;

import com.biddingagency.domain.strategy.entity.EvaluationMethod;
import com.biddingagency.domain.strategy.entity.EvaluationRating;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.biddingagency.domain.strategy.entity.EvaluationRating.COMPARATIVE;
import static com.biddingagency.domain.strategy.entity.EvaluationRating.PASS_FAIL;
import static com.biddingagency.domain.strategy.entity.EvaluationRating.PRICE;
import static com.biddingagency.domain.strategy.entity.EvaluationRating.UNKNOWN;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.REQ_1;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.evaluation;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.gateStrategy;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.l;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.m;
import static com.biddingagency.domain.strategy.service.WinStrategyFixtures.tradeoffStrategy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TC-DOC-334~338, 340~344: 평가 방식 계산과 전략서 꼴 검사 (CR-171, BIZ-118, BIZ-119) */
class WinStrategyBodyValidatorTest {

    private static final Set<String> MATRIX = Set.of(REQ_1, "REQ-002");

    private static EvaluationMethod methodOf(EvaluationRating... ratings) {
        return EvaluationMethod.of(WinStrategyBodyValidator.evaluation(evaluation(ratings)));
    }

    @Test
    @DisplayName("TC-DOC-334 평가방식_모두적합판정_LPTA")
    void 평가방식_모두적합판정_LPTA() {
        assertThat(methodOf(PASS_FAIL, PASS_FAIL, PRICE)).isEqualTo(EvaluationMethod.LPTA);
    }

    @Test
    @DisplayName("TC-DOC-335 평가방식_비교평가하나_TRADEOFF")
    void 평가방식_비교평가하나_TRADEOFF() {
        assertThat(methodOf(PASS_FAIL, PASS_FAIL, COMPARATIVE, PRICE)).isEqualTo(EvaluationMethod.TRADEOFF);
    }

    @Test
    @DisplayName("TC-DOC-336 평가방식_미상하나_UNKNOWN")
    void 평가방식_미상하나_UNKNOWN() {
        assertThat(methodOf(COMPARATIVE, UNKNOWN)).isEqualTo(EvaluationMethod.UNKNOWN);
    }

    @Test
    @DisplayName("TC-DOC-337 평가방식_가격요소만_UNKNOWN")
    void 평가방식_가격요소만_UNKNOWN() {
        assertThat(methodOf(PRICE)).isEqualTo(EvaluationMethod.UNKNOWN);
    }

    @Test
    @DisplayName("TC-DOC-338 평가방식_충돌문구있음_계산그대로")
    void 평가방식_충돌문구있음_계산그대로() {
        Map<String, Object> body = evaluation(PASS_FAIL, PASS_FAIL);
        body.put("conflicts", l(m("text", "best value 라는 말", "basis", "공고 5쪽")));

        assertThat(EvaluationMethod.of(WinStrategyBodyValidator.evaluation(body))).isEqualTo(EvaluationMethod.LPTA);
    }

    @Test
    @DisplayName("TC-DOC-340 전략저장_평가방식다름_거절")
    void 전략저장_평가방식다름_거절() {
        Map<String, Object> body = tradeoffStrategy(List.of());

        assertThatThrownBy(() -> WinStrategyBodyValidator.strategy(body, EvaluationMethod.LPTA, List.of(), MATRIX))
                .hasMessageStartingWith("method:");
    }

    @Test
    @DisplayName("TC-DOC-341 전략저장_Tradeoff경쟁분석없음_거절")
    void 전략저장_Tradeoff경쟁분석없음_거절() {
        Map<String, Object> body = tradeoffStrategy(List.of());
        body.put("competition", null);

        assertThatThrownBy(() -> WinStrategyBodyValidator.strategy(body, EvaluationMethod.TRADEOFF, List.of(), MATRIX))
                .hasMessageStartingWith("competition:");
    }

    @Test
    @DisplayName("TC-DOC-342 전략저장_LPTA적합증빙없음_거절")
    void 전략저장_LPTA적합증빙없음_거절() {
        Map<String, Object> body = gateStrategy("LPTA", List.of(), "RESOLVED");
        body.put("gateEvidence", l());

        assertThatThrownBy(() -> WinStrategyBodyValidator.strategy(body, EvaluationMethod.LPTA, List.of(), MATRIX))
                .hasMessageStartingWith("gateEvidence:");
    }

    @Test
    @DisplayName("TC-DOC-343 전략저장_조건글자다름_거절")
    void 전략저장_조건글자다름_거절() {
        Map<String, Object> body = gateStrategy("LPTA", List.of("보증 확보 "), "RESOLVED");

        assertThatThrownBy(() -> WinStrategyBodyValidator.strategy(body, EvaluationMethod.LPTA, List.of("보증 확보"), MATRIX))
                .hasMessageStartingWith("conditionResolutions[0].condition:");
    }

    @Test
    @DisplayName("TC-DOC-344 전략저장_매트릭스에없는REQ_거절")
    void 전략저장_매트릭스에없는REQ_거절() {
        Map<String, Object> body = gateStrategy("LPTA", List.of(), "RESOLVED");
        body.put("hotButtons", l(m("id", "HB-1", "title", "견본", "basis", "공고 2쪽", "audience", "EB",
                "reqIds", l(REQ_1, "REQ-099"))));

        assertThatThrownBy(() -> WinStrategyBodyValidator.strategy(body, EvaluationMethod.LPTA, List.of(), MATRIX))
                .hasMessageContaining("REQ-099");
    }

    @Test
    @DisplayName("Tradeoff 전략서 견본은 꼴 검사를 통과한다")
    void Tradeoff견본_통과() {
        Map<String, Object> body = tradeoffStrategy(List.of("보증 확보"));

        org.assertj.core.api.Assertions.assertThatCode(() ->
                WinStrategyBodyValidator.strategy(body, EvaluationMethod.TRADEOFF, List.of("보증 확보"), MATRIX))
                .doesNotThrowAnyException();
    }
}
