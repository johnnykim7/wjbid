package com.biddingagency.domain.review.entity;

/** 판정할 지적의 구분 (CR-212, BIZ-165). 두 검토관 일치만 심사 없이 문제 맞음이다 */
public enum ReviewIssueKind {
    AGREED,
    AGREED_CRITICAL,
    ONE_SIDE,
    DIFFERENT,
    LEGACY
}
