package com.biddingagency.domain.review.entity;

/** 리뷰 지적 상태 (CR-174, BIZ-145). 지남은 저장하지 않고 조회 때 본문 지문으로 가른다 */
public enum ReviewFindingStatus {
    OPEN,
    APPLIED,
    DECLINED
}
