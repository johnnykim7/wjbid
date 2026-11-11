package com.biddingagency.domain.proposal.entity;

/**
 * 양식 채움 값의 출처 (CR-173, BIZ-134).
 * COMPANY 회원 회사 칸, FACT 고객 서류 사실, NOTICE 공고 분석 사실, CLIENT 고객이 정할 칸.
 */
public enum FormFillSource {
    COMPANY,
    FACT,
    NOTICE,
    CLIENT;

    public static FormFillSource parse(Object raw) {
        if (raw == null) return null;
        try {
            return valueOf(raw.toString().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
