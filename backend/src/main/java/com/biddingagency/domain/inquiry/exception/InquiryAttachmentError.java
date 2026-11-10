package com.biddingagency.domain.inquiry.exception;

import org.springframework.http.HttpStatus;

/** 1:1 문의 붙은 파일 오류 (CR-202, T3-2). 응답 error 는 INQUIRY_ATTACHMENT_ 뒤에 이름을 붙인다. */
public enum InquiryAttachmentError {

    LOGIN_REQUIRED(HttpStatus.BAD_REQUEST, "파일은 로그인한 고객만 붙일 수 있습니다"),
    TOO_MANY(HttpStatus.BAD_REQUEST, "붙일 수 있는 파일 수를 넘었습니다"),
    TOO_LARGE(HttpStatus.BAD_REQUEST, "파일 하나의 크기 상한을 넘었습니다"),
    BLOCKED(HttpStatus.BAD_REQUEST, "이 종류의 파일은 붙일 수 없습니다"),
    EMPTY(HttpStatus.BAD_REQUEST, "빈 파일은 붙일 수 없습니다"),
    NAME_INVALID(HttpStatus.BAD_REQUEST, "파일 이름을 읽을 수 없습니다"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "붙은 파일을 찾을 수 없습니다");

    private final HttpStatus status;
    private final String message;

    InquiryAttachmentError(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }

    public String code() {
        return "INQUIRY_ATTACHMENT_" + name();
    }
}
