package com.biddingagency.domain.samkey.service;

import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.samkey.SamKeyError;
import com.biddingagency.domain.samkey.SamKeyException;
import com.biddingagency.domain.samkey.SamKeys;
import com.biddingagency.domain.samkey.dto.SamKeyStatus;
import com.biddingagency.domain.samkey.entity.SamApiKey;
import com.biddingagency.domain.samkey.repository.SamApiKeyRepository;
import com.biddingagency.domain.setting.entity.SettingKey;
import com.biddingagency.domain.setting.service.AlertDaysSetting;
import com.biddingagency.domain.setting.service.SystemSettingService;
import com.biddingagency.integration.samgov.client.SAMGovApiClient;
import com.biddingagency.integration.samgov.client.SamKeyCheck;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * SAM 키 조회와 교체 (BID-OPP-012, BIZ-141 ~ 143, POL-044).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SamApiKeyService {

    public static final String SERVICE_ZONE = "Asia/Seoul";
    private static final ZoneId ZONE = ZoneId.of(SERVICE_ZONE);
    /** SAM.gov 공개 API 키 유효 기간 */
    static final long DEFAULT_VALID_DAYS = 90;
    /** 알림 날로 받는 가장 긴 날. 유효 기간을 길게 고쳐도 받게 넉넉히 둔다 */
    static final int MAX_ALERT_DAYS = 365;

    private final SamApiKeyRepository repository;
    private final MemberRepository memberRepository;
    private final SystemSettingService settings;
    private final SAMGovApiClient samGovApiClient;
    private final Clock clock;

    public SamKeyStatus status() {
        Integer alertFrom = alertDays().stream().findFirst().orElse(null);
        String issueUrl = settings.findValue(SettingKey.SAM_KEY_ISSUE_URL).orElse(null);
        Optional<SamApiKey> current = repository.findFirstByOrderByRegisteredAtDesc();
        if (current.isEmpty()) {
            return SamKeyStatus.none(alertFrom, issueUrl);
        }
        SamApiKey key = current.get();
        SamKeyTerm term = termOf(key);
        return new SamKeyStatus(true, term.maskedKey(), key.getRegisteredAt(), registeredByName(key.getRegisteredById()),
                term.expiresOn(), term.daysRemaining(), alertFrom, issueUrl);
    }

    public Optional<SamKeyTerm> currentTerm() {
        return repository.findFirstByOrderByRegisteredAtDesc().map(this::termOf);
    }

    /** 큰 날부터. 꺼져 있으면 빈 목록 */
    public List<Integer> alertDays() {
        return settings.findValue(SettingKey.SAM_KEY_ALERT_DAYS)
                .map(v -> AlertDaysSetting.parse(SettingKey.SAM_KEY_ALERT_DAYS, v, MAX_ALERT_DAYS))
                .orElse(List.of());
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(ZONE));
    }

    /**
     * SAM.gov 가 받는 것을 확인한 뒤에만 새 행으로 쌓는다 (BIZ-141). 확인하는 동안 DB 연결을 잡지 않도록 트랜잭션을 두지 않는다.
     */
    public SamKeyStatus replace(String rawKey, UUID adminId) {
        String key = rawKey == null ? "" : rawKey.strip();
        if (key.isEmpty()) {
            throw new SamKeyException(SamKeyError.SAM_KEY_EMPTY);
        }
        SamKeyCheck check = samGovApiClient.checkKey(key);
        if (check == SamKeyCheck.REJECTED) {
            log.warn("[CR-203] SAM.gov 가 새 키를 받지 않아 저장하지 않습니다: key={}, admin={}", SamKeys.mask(key), adminId);
            throw new SamKeyException(SamKeyError.SAM_KEY_REJECTED);
        }
        if (check != SamKeyCheck.ACCEPTED) {
            log.warn("[CR-203] SAM.gov 에 닿지 않아 새 키를 저장하지 않습니다: key={}, admin={}", SamKeys.mask(key), adminId);
            throw new SamKeyException(SamKeyError.SAM_KEY_UNVERIFIED);
        }
        repository.save(SamApiKey.register(key, adminId, LocalDateTime.now(clock.withZone(ZONE))));
        log.info("[CR-203] SAM 키를 바꿨습니다: key={}, admin={}", SamKeys.mask(key), adminId);
        return status();
    }

    private SamKeyTerm termOf(SamApiKey key) {
        LocalDate expiresOn = key.getRegisteredAt().toLocalDate().plusDays(validDays());
        return new SamKeyTerm(key.getId(), SamKeys.mask(key.getApiKey()), expiresOn,
                ChronoUnit.DAYS.between(today(), expiresOn));
    }

    private long validDays() {
        return settings.findLong(SettingKey.SAM_KEY_VALID_DAYS).filter(d -> d >= 1).orElse(DEFAULT_VALID_DAYS);
    }

    private String registeredByName(UUID memberId) {
        if (memberId == null) {
            return null;
        }
        return memberRepository.findById(memberId).map(SamApiKeyService::displayName).orElse(null);
    }

    private static String displayName(Member m) {
        if (m.getContactPerson() != null && !m.getContactPerson().isBlank()) return m.getContactPerson();
        if (m.getCompanyName() != null && !m.getCompanyName().isBlank()) return m.getCompanyName();
        return m.getEmail();
    }
}
