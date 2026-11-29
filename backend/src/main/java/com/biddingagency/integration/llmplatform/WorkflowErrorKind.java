package com.biddingagency.integration.llmplatform;

/**
 * 워크플로우 실패 가운데 소비앱이 따로 안내하는 종류 (CR-212).
 * Aimbase 실행 응답의 error.kind 로 받는다(Aimbase CR-210 4절). 이 클라이언트가 기다리다 그친 것도 TIMEOUT 이다.
 */
public enum WorkflowErrorKind {
    USAGE_LIMIT,
    TIMEOUT;

    /** 모르는 값이나 빈 값은 종류 없음이다 */
    public static WorkflowErrorKind parse(Object raw) {
        if (raw == null) {
            return null;
        }
        for (WorkflowErrorKind kind : values()) {
            if (kind.name().equalsIgnoreCase(raw.toString().trim())) {
                return kind;
            }
        }
        return null;
    }
}
