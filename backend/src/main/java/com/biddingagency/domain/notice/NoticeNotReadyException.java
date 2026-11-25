package com.biddingagency.domain.notice;

/**
 * BIZ-162 (CR-210): 입찰 건이 쓰는 공고문(분석이 끝난 공고문)이 없어 AI 작업을 시작하지 못할 때.
 * 화면은 code 로 안내 문구를 고른다
 */
public class NoticeNotReadyException extends RuntimeException {

    public static final String CODE = "NOTICE_NOT_READY";

    public NoticeNotReadyException() {
        super("공고 분석이 끝나지 않았습니다");
    }
}
