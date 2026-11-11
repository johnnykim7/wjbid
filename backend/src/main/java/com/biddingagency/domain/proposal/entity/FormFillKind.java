package com.biddingagency.domain.proposal.entity;

/**
 * 양식 채움 종류 (CR-173, BIZ-134).
 * TEXT 는 채울 자리 다음 밑줄 빈칸에 값을 쓰고, CHECK 는 선택하는 항목 앞에 표시를 둔다.
 */
public enum FormFillKind {
    TEXT,
    CHECK;

    public static FormFillKind parse(Object raw) {
        if (raw == null) return null;
        try {
            return valueOf(raw.toString().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
