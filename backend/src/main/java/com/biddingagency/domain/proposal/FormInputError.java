package com.biddingagency.domain.proposal;

import org.springframework.http.HttpStatus;

/** 정부 양식 입력을 저장하지 않은 사유 (CR-229, BIZ-177) */
public enum FormInputError {

    FORM_INPUT_LOCKED(HttpStatus.CONFLICT, "확정된 건의 양식은 바꿀 수 없습니다"),
    FORM_INPUT_SECTION_BUSY(HttpStatus.CONFLICT, "지금 다시 작성하고 있는 양식입니다. 작성이 끝난 뒤 저장하세요"),
    FORM_INPUT_HANGUL(HttpStatus.BAD_REQUEST, "영문과 숫자로 입력하세요"),
    FORM_INPUT_TOO_LONG(HttpStatus.BAD_REQUEST, "입력할 수 있는 글자 수를 넘었습니다"),
    FORM_INPUT_INVALID(HttpStatus.BAD_REQUEST, "양식이 바뀌었습니다. 화면을 다시 불러온 뒤 입력하세요");

    private final HttpStatus status;
    private final String message;

    FormInputError(HttpStatus status, String message) {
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
