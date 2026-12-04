package com.biddingagency.domain.document.dto;

/**
 * 판 하나의 한글 번역 조회 (CR-215). previous 는 current 가 번역 끝이 아닐 때 그 판보다 앞 판의 가장 늦은 번역 끝 줄이다.
 */
public record DocumentTranslationView(
        int versionNo,
        DocumentTranslationDto current,
        DocumentTranslationDto previous
) {
}
