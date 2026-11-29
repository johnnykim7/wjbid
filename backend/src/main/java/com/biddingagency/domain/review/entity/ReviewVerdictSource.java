package com.biddingagency.domain.review.entity;

/** 판정이 어디서 왔는지 (CR-212, BIZ-165) */
public enum ReviewVerdictSource {
    MATCH,
    ARBITER,
    NO_CHANGE,
    NOT_JUDGED
}
