package com.biddingagency.domain.admin;

import java.util.Arrays;
import java.util.List;

/**
 * 관리자 콘솔 메뉴 (CR-207). 순서는 메뉴 띠 순서다.
 * ADMIN_PERMISSIONS 는 등급에 줄 수 없고 수퍼관리자만 연다. 그래서 이 메뉴를 요구하는 기능은 수퍼관리자 전용이다.
 */
public enum AdminMenu {
    DASHBOARD,
    MEMBERS,
    BID_REQUESTS,
    OPPORTUNITIES,
    NOTICES,
    COLLECTION,
    BASES,
    SITE_PHOTOS,
    TEMPLATES,
    RFP_SAMPLES,
    SHARED_FILES,
    INQUIRIES,
    ADMIN_PERMISSIONS;

    public boolean grantable() {
        return this != ADMIN_PERMISSIONS;
    }

    public static List<AdminMenu> grantableMenus() {
        return Arrays.stream(values()).filter(AdminMenu::grantable).toList();
    }
}
