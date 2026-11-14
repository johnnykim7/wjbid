package com.biddingagency.domain.samkey.service;

import java.time.LocalDate;
import java.util.UUID;

/**
 * 지금 키의 만료 예정일과 남은 날 (BIZ-143). 남은 날은 만료 예정일이 지나면 0 보다 작다.
 */
public record SamKeyTerm(UUID samKeyId, String maskedKey, LocalDate expiresOn, long daysRemaining) {
}
