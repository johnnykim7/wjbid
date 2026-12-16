package com.biddingagency.domain.notification.entity;

/**
 * 알림 유형. 각 유형은 bp-notification에 등록된 BIDDING 솔루션 템플릿 코드와 매핑된다 (CR-005/006).
 */
public enum NotificationType {

    COLLECTION_COMPLETE("BID_COLLECTION_DONE"),
    // CR-126: 수집 실패(특히 API 키 만료) 관리자 통보. CR-203 전에는 수집 완료 틀을 빌려 써 값 부족으로 알림 서버가 모두 거부했다
    COLLECTION_FAILED("BID_COLLECTION_FAILED"),
    // CR-203: SAM 키 교체 임박 관리자 알림
    SAM_KEY_EXPIRING("BID_SAM_KEY_EXPIRING"),
    DOCUMENT_GENERATED("BID_DOC_GENERATED"),
    // CR-156 전 알림 이력의 유형. 지금은 남은 날과 상관없이 DEADLINE_ALERT 로 보낸다
    DEADLINE_D7("BID_DEADLINE_ALERT"),
    DEADLINE_D3("BID_DEADLINE_ALERT"),
    DEADLINE_D1("BID_DEADLINE_ALERT"),
    // CR-156: 입찰 요청 마감 알림(관리자와 그 요청을 낸 고객). 며칠 전인지는 설정 DEADLINE_ALERT_DAYS
    DEADLINE_ALERT("BID_DEADLINE_ALERT"),
    BID_REQUEST_CREATED("BID_REQUEST_ADMIN"),
    AI_WORKFLOW_FAILED("BID_ANALYSIS_DONE"),
    OPPORTUNITY_ANALYSIS_COMPLETED("BID_ANALYSIS_DONE"),
    // CR-006: 고객 대상 신규 공고 등록 알림
    OPPORTUNITY_APPROVED("BID_OPPORTUNITY_APPROVED"),
    // CR-018: 고객 대상 진행 알림 3종 (기존 bp-notification 템플릿 재사용 — 전용 템플릿은 후속 운영작업)
    PROPOSAL_READY_CUSTOMER("BID_DOC_GENERATED"),
    BID_SUBMITTED_CUSTOMER("BID_REQUEST_ADMIN"),
    BID_AWARDED_CUSTOMER("BID_OPPORTUNITY_APPROVED"),
    // CR-132: 1:1 문의 접수 관리자 알림, 관리자 답변 고객 메일
    INQUIRY_RECEIVED("BID_INQUIRY_ADMIN"),
    INQUIRY_ANSWERED("BID_INQUIRY_ANSWER"),
    // CR-136: 공통 서류함 서류 만료 전 회원 메일
    DOCUMENT_EXPIRY("BID_DOC_EXPIRY"),
    // CR-228: 가입 승인 요청 관리자 알림, 승인과 반려 고객 메일
    SIGNUP_APPROVAL_REQUESTED("BID_SIGNUP_APPROVAL_ADMIN"),
    SIGNUP_APPROVED("BID_SIGNUP_APPROVED"),
    SIGNUP_REJECTED("BID_SIGNUP_REJECTED");

    private final String templateCode;

    NotificationType(String templateCode) {
        this.templateCode = templateCode;
    }

    /**
     * bp-notification 발송 시 사용할 템플릿 코드.
     */
    public String getTemplateCode() {
        return templateCode;
    }
}
