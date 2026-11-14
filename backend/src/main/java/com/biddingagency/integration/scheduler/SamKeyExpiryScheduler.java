package com.biddingagency.integration.scheduler;

import com.biddingagency.domain.samkey.service.SamApiKeyService;
import com.biddingagency.domain.samkey.service.SamKeyExpiryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * SAM 키 교체 임박 알림 확인 (CR-203, BID-OPP-012). 확인 시각은 설정 app.sam-key-expiry.cron(한국 시각).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SamKeyExpiryScheduler {

    private final SamKeyExpiryService samKeyExpiryService;

    @Scheduled(cron = "${app.sam-key-expiry.cron:0 0 9 * * *}", zone = SamApiKeyService.SERVICE_ZONE)
    public void checkExpiry() {
        try {
            samKeyExpiryService.publishDueAlert();
        } catch (Exception e) {
            log.error("SAM 키 교체 임박 알림 확인 실패", e);
        }
    }
}
