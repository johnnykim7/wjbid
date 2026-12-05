package com.biddingagency.domain.strategy.entity;

/**
 * 고객 확인의 결과 (CR-221, BIZ-124).
 * MET 만 수주 전략 해소, 절 작성 근거, 제출 검사 해소가 되고 NOT_MET 은 관리자 해소 근거가 있어야 제출 검사에서 풀린다(BIZ-109)
 */
public enum ConfirmationResult {
    MET,
    NOT_MET;

    public boolean met() {
        return this == MET;
    }
}
