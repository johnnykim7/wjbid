package com.biddingagency.integration.llmplatform;

import java.time.Instant;

public class LLMPlatformException extends RuntimeException {

    /** CR-212: 실패 종류. 가리지 못하면 null 이다 */
    private final WorkflowErrorKind errorKind;

    /** CR-220: 구독 한도가 풀리는 시각(Aimbase 실행 오류 error.resetsAt). 주지 않았으면 null 이다 */
    private final Instant resetsAt;

    public LLMPlatformException(String message) {
        this(message, (WorkflowErrorKind) null);
    }

    public LLMPlatformException(String message, Throwable cause) {
        super(message, cause);
        this.errorKind = null;
        this.resetsAt = null;
    }

    public LLMPlatformException(String message, WorkflowErrorKind errorKind) {
        this(message, errorKind, null);
    }

    public LLMPlatformException(String message, WorkflowErrorKind errorKind, Instant resetsAt) {
        super(message);
        this.errorKind = errorKind;
        this.resetsAt = resetsAt;
    }

    public WorkflowErrorKind getErrorKind() {
        return errorKind;
    }

    public Instant getResetsAt() {
        return resetsAt;
    }
}
