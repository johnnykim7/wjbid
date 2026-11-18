package com.biddingagency.security;

import com.biddingagency.domain.admin.AdminMenu;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 관리자 기능이 속한 메뉴 (CR-207, BIZ-155). 메서드에 달면 컨트롤러에 단 것보다 앞선다.
 * 메뉴가 여럿이면 그 가운데 하나라도 열면 부른다. `/admin` 아래 기능에 표시가 없거나 메뉴를 비우면
 * 수퍼관리자만 연다(빠뜨린 기능이 열리지 않게).
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface AdminMenuAccess {

    AdminMenu[] value() default {};

    /** 메뉴와 상관없이 관리자면 부른다. 내 권한(GET /admin/me)만 쓴다 */
    boolean anyAdmin() default false;
}
