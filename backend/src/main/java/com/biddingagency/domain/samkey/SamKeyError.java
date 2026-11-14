package com.biddingagency.domain.samkey;

import org.springframework.http.HttpStatus;

public enum SamKeyError {

    SAM_KEY_EMPTY(HttpStatus.BAD_REQUEST, "SAM 키를 붙여 넣어 주세요"),
    SAM_KEY_REJECTED(HttpStatus.BAD_REQUEST, "SAM.gov 가 이 키를 받지 않았습니다"),
    SAM_KEY_UNVERIFIED(HttpStatus.BAD_GATEWAY, "SAM.gov 에 닿지 않아 키를 확인하지 못했습니다");

    private final HttpStatus status;
    private final String message;

    SamKeyError(HttpStatus status, String message) {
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
