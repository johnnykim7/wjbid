package com.biddingagency.domain.sharedfile.service;

import com.biddingagency.domain.sharedfile.SharedFileError;
import com.biddingagency.domain.sharedfile.SharedFileException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 브라우저 내려받기는 로그인 토큰 머리글을 실을 수 없어, 받기 허가를 마친 관리자에게 짧게 쓰는 표를 준다 (CR-206).
 * 비밀자료를 푸는 키가 함께 실리므로 DB 나 디스크가 아니라 메모리에만 두고 한 번 사용하면 지운다(BIZ-111).
 */
@Component
public class SharedFileDownloadTickets {

    private static final int TOKEN_BYTES = 32;

    private final Map<String, Entry> tickets = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;
    private final Duration lifetime;

    private record Entry(SharedFileService.Download download, Instant expiresAt) {
    }

    public SharedFileDownloadTickets(Clock clock,
                                     @Value("${app.shared-file.download-ticket-seconds:60}") long lifetimeSeconds) {
        this.clock = clock;
        this.lifetime = Duration.ofSeconds(lifetimeSeconds);
    }

    public String issue(SharedFileService.Download download) {
        Instant now = clock.instant();
        tickets.values().removeIf(entry -> !now.isBefore(entry.expiresAt()));
        byte[] raw = new byte[TOKEN_BYTES];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        tickets.put(token, new Entry(download, now.plus(lifetime)));
        return token;
    }

    public SharedFileService.Download redeem(String token) {
        Entry entry = token == null ? null : tickets.remove(token);
        if (entry == null || !clock.instant().isBefore(entry.expiresAt())) {
            throw new SharedFileException(SharedFileError.TICKET_INVALID);
        }
        return entry.download();
    }
}
