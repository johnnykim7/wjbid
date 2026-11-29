package com.biddingagency.domain.review.entity;

/** 심사위원 (CR-212, BIZ-165). C 는 Claude, G 는 GPT 다 */
public enum ReviewJudge {
    C1(ReviewerSide.CLAUDE),
    C2(ReviewerSide.CLAUDE),
    G1(ReviewerSide.GPT),
    G2(ReviewerSide.GPT);

    private final ReviewerSide side;

    ReviewJudge(ReviewerSide side) {
        this.side = side;
    }

    /** 그 심사위원을 돌리는 쪽. 부를 워크플로우가 이것으로 갈린다 */
    public ReviewerSide side() {
        return side;
    }
}
