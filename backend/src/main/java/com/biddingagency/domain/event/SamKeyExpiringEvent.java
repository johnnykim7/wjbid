package com.biddingagency.domain.event;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 지금 SAM 키의 만료 예정일이 교체 임박 알림 날에 닿음 (CR-203, T1-6 SamKeyExpiring v1).
 * 매일 확인이 하루 한 건 낸다. 알림 모듈이 관리자 전원에게 메일로 보낸다.
 */
public class SamKeyExpiringEvent extends DomainEvent {

    private final String maskedKey;
    private final LocalDate expiresOn;
    private final int daysRemaining;

    public SamKeyExpiringEvent(UUID samKeyId, String maskedKey, LocalDate expiresOn, int daysRemaining) {
        super("SamKeyExpiring", samKeyId, "SamApiKey", null);
        this.maskedKey = maskedKey;
        this.expiresOn = expiresOn;
        this.daysRemaining = daysRemaining;
    }

    public String getMaskedKey() { return maskedKey; }
    public LocalDate getExpiresOn() { return expiresOn; }
    public int getDaysRemaining() { return daysRemaining; }
}
