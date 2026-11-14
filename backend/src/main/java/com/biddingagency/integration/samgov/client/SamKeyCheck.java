package com.biddingagency.integration.samgov.client;

/**
 * 새 SAM 키로 SAM.gov 검색을 한 번 해 본 결과 (BIZ-141).
 */
public enum SamKeyCheck {
    /** 200 */
    ACCEPTED,
    /** 401, 403 */
    REJECTED,
    /** 연결 실패, 시간 초과, 429, 쿼터 소진, 5xx 등 키가 맞는지 알 수 없는 응답 */
    UNVERIFIED
}
