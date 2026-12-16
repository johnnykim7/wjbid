package com.biddingagency.domain.member.entity;

/** 바로 가입되지 않은 이유. 고객에게는 이 순서로 첫 번째만 알린다 (CR-228, BIZ-174) */
public enum SignupCheckReason {
    READING("등록증을 읽는 중에 신청"),
    NOT_CERTIFICATE("사업자등록증이 아닌 파일"),
    UNREADABLE("등록증에서 번호를 읽지 못함"),
    NUMBER_DIFFERENT("입력한 번호가 등록증과 다름"),
    NTS_UNAVAILABLE("국세청 조회를 하지 못함"),
    NTS_MISMATCH("국세청에 등록된 정보와 다름"),
    BUSINESS_SUSPENDED("휴업 상태"),
    BUSINESS_CLOSED("폐업 상태");

    /** 관리자 메일에 적는 말. 관리자 화면의 이유 문구와 같다 */
    private final String label;

    SignupCheckReason(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
