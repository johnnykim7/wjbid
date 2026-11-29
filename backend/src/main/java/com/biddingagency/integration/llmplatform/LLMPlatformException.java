package com.biddingagency.integration.llmplatform;

public class LLMPlatformException extends RuntimeException {

    /** CR-212: 실패 종류. 가리지 못하면 null 이다 */
    private final WorkflowErrorKind errorKind;

    public LLMPlatformException(String message) {
        this(message, (WorkflowErrorKind) null);
    }

    public LLMPlatformException(String message, Throwable cause) {
        super(message, cause);
        this.errorKind = null;
    }

    public LLMPlatformException(String message, WorkflowErrorKind errorKind) {
        super(message);
        this.errorKind = errorKind;
    }

    public WorkflowErrorKind getErrorKind() {
        return errorKind;
    }
}
