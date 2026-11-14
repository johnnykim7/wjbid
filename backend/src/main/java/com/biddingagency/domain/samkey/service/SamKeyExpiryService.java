package com.biddingagency.domain.samkey.service;

import com.biddingagency.domain.event.SamKeyExpiringEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * SAM 키 교체 임박 알림 확인 (BID-OPP-012, POL-044).
 * 만료 예정일이 지나면 여기서는 보내지 않는다. 그때부터는 수집 실패 알림이 하루 한 통 간다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SamKeyExpiryService {

    private final SamApiKeyService samApiKeyService;
    private final ApplicationEventPublisher eventPublisher;

    /** @return 낸 이벤트가 있으면 true */
    public boolean publishDueAlert() {
        Optional<SamKeyTerm> term = samApiKeyService.currentTerm();
        if (term.isEmpty()) {
            log.info("[CR-203] 등록된 SAM 키가 없어 교체 임박 알림을 보지 않습니다");
            return false;
        }
        List<Integer> alertDays = samApiKeyService.alertDays();
        long days = term.get().daysRemaining();
        if (days < 0 || !alertDays.contains((int) days)) {
            return false;
        }
        log.info("[CR-203] SAM 키 교체 임박 알림: key={}, expiresOn={}, daysRemaining={}",
                term.get().maskedKey(), term.get().expiresOn(), days);
        eventPublisher.publishEvent(new SamKeyExpiringEvent(term.get().samKeyId(), term.get().maskedKey(),
                term.get().expiresOn(), (int) days));
        return true;
    }
}
