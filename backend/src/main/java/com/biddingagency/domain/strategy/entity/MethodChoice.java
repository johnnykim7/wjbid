package com.biddingagency.domain.strategy.entity;

/**
 * 계산된 평가 방식이 미상일 때 관리자가 정한 것 (CR-171, BIZ-119).
 * LPTA, TRADEOFF 는 그 방식으로 신규 회차를 작성하고, PROCEED_UNKNOWN 은 미상인 채 진행이다
 */
public enum MethodChoice {
    LPTA,
    TRADEOFF,
    PROCEED_UNKNOWN;

    public boolean startsRun() {
        return this != PROCEED_UNKNOWN;
    }

    public EvaluationMethod method() {
        return switch (this) {
            case LPTA -> EvaluationMethod.LPTA;
            case TRADEOFF -> EvaluationMethod.TRADEOFF;
            case PROCEED_UNKNOWN -> EvaluationMethod.UNKNOWN;
        };
    }
}
