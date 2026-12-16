package com.biddingagency.domain.member.entity;

/** 회원 가입 승인 상태 (CR-228, BIZ-175) */
public enum MemberApprovalStatus {
    /** 관리자가 승인할 때까지 로그인되지 않는다 */
    PENDING,
    APPROVED
}
