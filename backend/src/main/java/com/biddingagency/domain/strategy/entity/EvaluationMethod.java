package com.biddingagency.domain.strategy.entity;

import java.util.Collection;

/** 공고의 평가 방식 (CR-171, BIZ-118). 서버가 요소별 판정으로 계산한다 */
public enum EvaluationMethod {
    LPTA,
    TRADEOFF,
    UNKNOWN;

    /**
     * 가격 아닌 요소가 없거나 하나라도 미상이면 UNKNOWN, 하나라도 비교 평가면 TRADEOFF, 모두 적합 판정이면 LPTA.
     * 단계별 평가(적합 판정 뒤 비교)는 비교 평가가 있으므로 TRADEOFF 다
     */
    public static EvaluationMethod of(Collection<EvaluationRating> ratings) {
        boolean nonPrice = false;
        boolean comparative = false;
        for (EvaluationRating r : ratings) {
            if (r == EvaluationRating.UNKNOWN) return UNKNOWN;
            if (r == EvaluationRating.PRICE) continue;
            nonPrice = true;
            if (r == EvaluationRating.COMPARATIVE) comparative = true;
        }
        if (!nonPrice) return UNKNOWN;
        return comparative ? TRADEOFF : LPTA;
    }
}
