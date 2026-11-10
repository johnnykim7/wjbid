package com.biddingagency.domain.planning.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 서버가 뜰 때 기획 중인 회차를 기획 실패로 둔다 (CR-172, BIZ-125).
 * 목차 설계와 절 기획을 잇는 작업은 서버 안의 비동기 작업이라 서버가 다시 시작되면 이어지지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlanningRestartRunner {

    private final ProposalPlanningService planningService;

    @EventListener(ApplicationReadyEvent.class)
    public void failInterrupted() {
        int failed = planningService.failInterrupted();
        if (failed > 0) {
            log.warn("[CR-172] 서버 시작, 기획 중이던 회차를 기획 실패로 둠: {}건", failed);
        }
    }
}
