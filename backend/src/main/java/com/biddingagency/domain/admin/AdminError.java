package com.biddingagency.domain.admin;

import org.springframework.http.HttpStatus;

public enum AdminError {

    ADMIN_MENU_FORBIDDEN(HttpStatus.FORBIDDEN, "이 메뉴를 쓸 권한이 없습니다"),
    ADMIN_GRADE_NAME_REQUIRED(HttpStatus.BAD_REQUEST, "등급 이름을 넣으세요"),
    ADMIN_GRADE_NAME_TOO_LONG(HttpStatus.BAD_REQUEST, "등급 이름은 50자까지입니다"),
    ADMIN_GRADE_NAME_DUPLICATE(HttpStatus.CONFLICT, "같은 이름의 등급이 있습니다"),
    ADMIN_MENU_INVALID(HttpStatus.BAD_REQUEST, "줄 수 없는 메뉴가 들어 있습니다"),
    ADMIN_GRADE_SUPER_LOCKED(HttpStatus.BAD_REQUEST, "수퍼관리자 등급은 고치거나 지울 수 없습니다"),
    ADMIN_GRADE_IN_USE(HttpStatus.CONFLICT, "이 등급을 쓰는 관리자의 등급을 먼저 바꾸세요"),
    ADMIN_GRADE_NOT_FOUND(HttpStatus.NOT_FOUND, "등급을 찾을 수 없습니다"),
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "가입한 회원이 아닙니다"),
    ALREADY_ADMIN(HttpStatus.CONFLICT, "이미 관리자인 계정입니다"),
    ADMIN_PASSWORD_REQUIRED(HttpStatus.BAD_REQUEST,
            "비밀번호가 없어 관리자 콘솔에 로그인할 수 없습니다. 고객 화면에서 비밀번호 재설정을 먼저 하세요"),
    SIGNUP_APPROVAL_PENDING(HttpStatus.CONFLICT, "가입 승인을 기다리는 회원은 관리자로 추가할 수 없습니다"),
    ADMIN_NOT_FOUND(HttpStatus.NOT_FOUND, "관리자 계정이 아닙니다"),
    LAST_SUPER_ADMIN(HttpStatus.CONFLICT, "수퍼관리자가 한 명은 남아야 합니다");

    private final HttpStatus status;
    private final String message;

    AdminError(HttpStatus status, String message) {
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
