package com.biddingagency.domain.member.entity;

/** 사업자등록증 읽기 상태 (CR-228) */
public enum BusinessReadStatus {
    READING,
    READ,
    /** 실행이 실패했거나 서버 재기동으로 끊겼다 */
    FAILED
}
