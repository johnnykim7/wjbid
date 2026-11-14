package com.biddingagency.domain.review.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 서버가 뜰 때 리뷰 중인 회차를 실패로 둔다 (CR-174, BIZ-147).
 * 리뷰 워크플로우를 기다리는 작업은 서버 안의 비동기 작업이라 서버가 다시 시작되면 이어지지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReviewRestartRunner {

    private final ProposalReviewService reviewService;

    @EventListener(ApplicationReadyEvent.class)
    public void failInterrupted() {
        int failed = reviewService.failInterrupted();
        if (failed > 0) {
            log.warn("[CR-174] 서버 시작, 리뷰 중이던 회차를 실패로 둠: {}건", failed);
        }
    }
}
