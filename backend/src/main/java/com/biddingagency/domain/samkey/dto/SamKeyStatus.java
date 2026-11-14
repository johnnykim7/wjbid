package com.biddingagency.domain.samkey.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 관리자 콘솔 SAM 키 영역 (BID-OPP-012). 키는 앞 12자만 싣는다 (BIZ-142).
 *
 * @param registeredByName 비면 서버 설정 파일에서 옮긴 행
 * @param alertFromDays    교체 임박 알림의 가장 이른 날(만료 며칠 전). 화면이 이 날부터 주의 색을 쓴다. 알림이 꺼져 있으면 null
 */
public record SamKeyStatus(
        boolean registered,
        String maskedKey,
        LocalDateTime registeredAt,
        String registeredByName,
        LocalDate expiresOn,
        Long daysRemaining,
        Integer alertFromDays,
        String issueUrl) {

    public static SamKeyStatus none(Integer alertFromDays, String issueUrl) {
        return new SamKeyStatus(false, null, null, null, null, null, alertFromDays, issueUrl);
    }
}
