package com.biddingagency.domain.review.entity;

/**
 * 리뷰 회차의 단계 (CR-212, BIZ-147). 회차가 끝나거나 실패해도 마지막 단계가 남아 어느 단계에서 멈췄는지 보인다.
 * CR-212 전 회차는 단계가 없다.
 */
public enum ReviewPhase {
    REVIEWING,
    MATCHING,
    JUDGING,
    DEBATING,
    REJUDGING,
    ARBITRATING;

    /** 그 실행을 부르는 동안의 단계 */
    public static ReviewPhase of(ReviewRunRole role, int roundNo) {
        if (role.isReviewer()) {
            return REVIEWING;
        }
        if (role == ReviewRunRole.ARBITER) {
            return ARBITRATING;
        }
        return switch (roundNo) {
            case 1 -> JUDGING;
            case 2 -> DEBATING;
            case 3 -> REJUDGING;
            default -> throw new IllegalArgumentException("심사 차수는 1, 2, 3 가운데 하나입니다: " + roundNo);
        };
    }
}
