package com.biddingagency.domain.review.entity;

import java.util.List;

/** 리뷰 실행의 역할 (CR-212, BIZ-147). label 은 실패 사유 기록에 남는 이름이다 */
public enum ReviewRunRole {
    REVIEWER_CLAUDE("Claude 검토관", ReviewerSide.CLAUDE, null),
    REVIEWER_GPT("GPT 검토관", ReviewerSide.GPT, null),
    JUDGE_C1("심사위원 C1", null, ReviewJudge.C1),
    JUDGE_G1("심사위원 G1", null, ReviewJudge.G1),
    JUDGE_C2("심사위원 C2", null, ReviewJudge.C2),
    JUDGE_G2("심사위원 G2", null, ReviewJudge.G2),
    ARBITER("판정관", null, null);

    /** 차수마다 부르는 순서 (BIZ-147) */
    public static final List<ReviewRunRole> JUDGES = List.of(JUDGE_C1, JUDGE_G1, JUDGE_C2, JUDGE_G2);

    private static final String[] ROUND_LABELS = {"1차 심사", "토론", "다시 판정"};

    private final String label;
    private final ReviewerSide reviewer;
    private final ReviewJudge judge;

    ReviewRunRole(String label, ReviewerSide reviewer, ReviewJudge judge) {
        this.label = label;
        this.reviewer = reviewer;
        this.judge = judge;
    }

    public boolean isReviewer() {
        return reviewer != null;
    }

    public boolean isJudge() {
        return judge != null;
    }

    public ReviewerSide reviewer() {
        return reviewer;
    }

    public ReviewJudge judge() {
        return judge;
    }

    /** 심사위원은 차수를 붙인다. 화면 머리의 실패 알림과 같은 꼴이다 */
    public String label(int roundNo) {
        if (!isJudge() || roundNo < 1 || roundNo > ROUND_LABELS.length) {
            return label;
        }
        return label + " (" + ROUND_LABELS[roundNo - 1] + ")";
    }

    public static ReviewRunRole of(ReviewerSide reviewer) {
        return reviewer == ReviewerSide.CLAUDE ? REVIEWER_CLAUDE : REVIEWER_GPT;
    }

    public static ReviewRunRole of(ReviewJudge judge) {
        for (ReviewRunRole role : JUDGES) {
            if (role.judge == judge) {
                return role;
            }
        }
        throw new IllegalArgumentException("심사위원이 아닙니다: " + judge);
    }
}
