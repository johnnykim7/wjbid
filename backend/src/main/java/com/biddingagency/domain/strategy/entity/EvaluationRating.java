package com.biddingagency.domain.strategy.entity;

/** 평가 요소 하나의 판정 (CR-171, BIZ-118). 적합 판정, 비교 평가, 가격, 미상 */
public enum EvaluationRating {
    PASS_FAIL,
    COMPARATIVE,
    PRICE,
    UNKNOWN
}
