package com.biddingagency.domain.review.entity;

/** 심사위원의 1차 심사, 다시 판정 판정 (CR-212, BIZ-165). 토론은 판정이 없다 */
public enum JudgeVerdict {
    VALID,
    NOT_VALID,
    UNSURE
}
