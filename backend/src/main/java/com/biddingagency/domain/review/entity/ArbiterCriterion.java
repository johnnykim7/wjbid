package com.biddingagency.domain.review.entity;

/**
 * 판정관의 여섯 기준 (CR-212, BIZ-165). 판정 저장은 기준마다 하나씩을 받아야 하고 판정관 입력에 같은 글을 준다.
 * 번호가 저장된 판정의 criteria_json 에 남으므로 순서를 바꾸지 않는다.
 */
public enum ArbiterCriterion {
    QUOTE_IN_TEXT(1, "근거 인용이 블록 글에 그대로 있음"),
    BASIS_ON_CLAIM(2, "근거가 주장과 직접 닿음. 옆 문장을 끌어와 근거로 삼지 않음"),
    LOGIC_HOLDS(3, "논리가 성립함"),
    DISSENT_EXPLAINED(4, "반대 의견이 왜 나왔는지 설명할 수 있음"),
    NO_CONFLICT(5, "제안서 다른 곳과 부딪치지 않음"),
    CONFIDENT(6, "확신이 충분함");

    private final int no;
    private final String text;

    ArbiterCriterion(int no, String text) {
        this.no = no;
        this.text = text;
    }

    public int no() {
        return no;
    }

    public String text() {
        return text;
    }
}
