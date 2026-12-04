package com.biddingagency.domain.document.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 서버가 뜰 때 번역 중인 한글 번역을 번역 실패로 둔다 (CR-215, BIZ-169).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentTranslationRestartRunner {

    private final DocumentTranslationService translationService;

    @EventListener(ApplicationReadyEvent.class)
    public void failInterrupted() {
        int failed = translationService.failInterrupted();
        if (failed > 0) {
            log.warn("[CR-215] 서버 시작, 번역 중이던 한글 번역을 실패로 둠: {}건", failed);
        }
    }
}
