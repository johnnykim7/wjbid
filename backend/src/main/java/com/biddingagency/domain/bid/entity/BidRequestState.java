package com.biddingagency.domain.bid.entity;

/**
 * Bid Request State (FSM States)
 *
 * 11-state lifecycle: CREATED → DOCS_PENDING → DOCS_RECEIVED → ANALYZING → GENERATING → REVIEW → CONFIRMED → SUBMITTED → AWARDED / NOT_AWARDED, (각 단계) → CLOSED
 * CR-018: SUBMITTED 이후 입찰 결과(AWARDED 낙찰 / NOT_AWARDED 탈락) 상태 추가.
 */
public enum BidRequestState {
    /** 신청 접수 */
    CREATED,
    /** 문서 대기 */
    DOCS_PENDING,
    /** 문서 접수 완료 */
    DOCS_RECEIVED,
    /** AI 요구사항 분석 중 */
    ANALYZING,
    /** AI 문서 생성 중 */
    GENERATING,
    /** 관리자 검토 */
    REVIEW,
    /** 확정 (문서 잠금) */
    CONFIRMED,
    /** 제출 완료 (입찰 결과 대기) */
    SUBMITTED,
    /** 입찰 낙찰 (CR-018) */
    AWARDED,
    /** 입찰 탈락 (CR-018) */
    NOT_AWARDED,
    /** 종료/취소 */
    CLOSED;

    public boolean isTerminal() {
        return this == AWARDED || this == NOT_AWARDED || this == CLOSED;
    }

    public boolean canEditDocuments() {
        return this == GENERATING || this == REVIEW;
    }

    /** 확정 뒤에는 고객이 넣은 값을 바꾸지 못한다 (가격 표 BIZ-108, 정부 양식 BIZ-177) */
    public boolean isConfirmedOrLater() {
        return this == CONFIRMED || this == SUBMITTED || isTerminal();
    }

    public boolean requiresClientAction() {
        return this == DOCS_PENDING;
    }
}
