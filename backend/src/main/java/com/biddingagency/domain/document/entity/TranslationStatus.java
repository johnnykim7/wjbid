package com.biddingagency.domain.document.entity;

/**
 * 문서 판 한글 번역 상태 (CR-215, BIZ-169). 번역 중, 번역 끝, 번역 실패.
 */
public enum TranslationStatus {
    RUNNING,
    DONE,
    FAILED
}
