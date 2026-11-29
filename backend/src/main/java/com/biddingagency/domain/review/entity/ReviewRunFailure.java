package com.biddingagency.domain.review.entity;

/**
 * 리뷰 실행이 실패한 종류 (CR-212, BIZ-147). 화면이 종류마다 다른 안내를 보인다.
 * 한도와 시한은 Aimbase 실행 응답의 error.kind 로 가르고, 가려 주지 않으면 WORKFLOW_ERROR 다(Aimbase CR-210 4절).
 * 서버가 다시 시작되어 멈춘 실행은 종류 없이 사유만 남는다.
 */
public enum ReviewRunFailure {
    WORKFLOW_ERROR,
    TIMEOUT,
    USAGE_LIMIT,
    NOT_SAVED
}
