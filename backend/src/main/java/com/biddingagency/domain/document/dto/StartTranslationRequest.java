package com.biddingagency.domain.document.dto;

/**
 * 한글 번역 시작 요청 (CR-215). versionNo 가 없으면 문서의 지금 판이다.
 */
public record StartTranslationRequest(Integer versionNo) {
}
