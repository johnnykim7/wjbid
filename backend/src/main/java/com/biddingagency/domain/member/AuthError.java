package com.biddingagency.domain.member;

import org.springframework.http.HttpStatus;

/**
 * 인증번호, SNS 가입, 사업자등록증 확인에서 고객 화면이 알아보고 안내를 고르는 오류 (CR-146, CR-228, T3-2)
 */
public enum AuthError {
    EMAIL_CODE_TOO_SOON(HttpStatus.TOO_MANY_REQUESTS, "잠시 뒤 다시 받을 수 있습니다"),
    EMAIL_CODE_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "오늘 받을 수 있는 횟수를 넘었습니다"),
    EMAIL_SEND_FAILED(HttpStatus.BAD_GATEWAY, "인증번호 메일을 보내지 못했습니다"),
    EMAIL_CODE_MISMATCH(HttpStatus.BAD_REQUEST, "인증번호가 맞지 않습니다"),
    EMAIL_CODE_EXPIRED(HttpStatus.GONE, "인증 시간이 지났습니다"),
    EMAIL_CODE_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "인증번호를 너무 많이 틀렸습니다"),
    LOGIN_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "비밀번호를 많이 틀려 잠겼습니다"),
    EMAIL_NOT_VERIFIED(HttpStatus.BAD_REQUEST, "이메일 인증을 마치지 않았습니다"),
    EMAIL_NOT_REGISTERED(HttpStatus.NOT_FOUND, "가입되지 않은 이메일입니다"),
    SNS_TICKET_EXPIRED(HttpStatus.GONE, "SNS 확인 시간이 지났습니다"),
    SNS_ACCOUNT_IN_USE(HttpStatus.CONFLICT, "이미 가입에 쓴 SNS 계정입니다"),
    BUSINESS_FILE_INVALID(HttpStatus.BAD_REQUEST, "PDF, JPG, PNG 파일만 등록할 수 있습니다"),
    BUSINESS_FILE_TOO_LARGE(HttpStatus.BAD_REQUEST, "파일 크기가 허용 범위를 초과합니다"),
    BUSINESS_CHECK_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "오늘 등록할 수 있는 횟수를 초과했습니다"),
    BUSINESS_CHECK_REQUIRED(HttpStatus.BAD_REQUEST, "사업자등록증을 등록하세요"),
    BUSINESS_CHECK_EXPIRED(HttpStatus.GONE, "사업자등록증을 다시 등록하세요"),
    BUSINESS_NOT_VERIFIED(HttpStatus.UNPROCESSABLE_ENTITY, "사업자 정보를 확인하지 못했습니다"),
    SIGNUP_APPROVAL_PENDING(HttpStatus.FORBIDDEN, "가입 승인을 기다리고 있습니다");

    private final HttpStatus status;
    private final String message;

    AuthError(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }
}
