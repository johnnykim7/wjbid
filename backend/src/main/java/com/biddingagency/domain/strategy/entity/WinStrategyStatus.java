package com.biddingagency.domain.strategy.entity;

/** 수주 전략 회차 상태 (CR-171, BID-DOC-010). 작성 중, 작성 완료, 작성 실패 */
public enum WinStrategyStatus {
    RUNNING,
    DONE,
    FAILED
}
