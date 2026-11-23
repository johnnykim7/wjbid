package com.biddingagency.domain.compliance.entity;

/**
 * 제출 검사의 요구 줄 상태 (CR-194, BIZ-105).
 */
public enum RequirementCheckStatus {
    MET,
    NOT_MET,
    UNVERIFIED,
    NOT_CHECKED,
    NOT_ANSWERED,
    EQUIVALENCE_CHECK,
    EQUIVALENT,
    APPLICABILITY_UNCONFIRMED,
    /** 줄을 답한 정부 양식 절은 통과했고 고객이 입력할 항목이 남았다 (CR-210 5차) */
    CLIENT_INPUT;

    /** 제출을 막지 않는 상태. 고객 작성 필요의 남은 칸은 최종 파일 검사의 자리표시로 막힌다(BIZ-148) */
    public boolean isClear() {
        return this == MET || this == NOT_ANSWERED || this == EQUIVALENT || this == CLIENT_INPUT;
    }

    public static RequirementCheckStatus of(SubmissionDisposition disposition) {
        return valueOf(disposition.name());
    }
}
