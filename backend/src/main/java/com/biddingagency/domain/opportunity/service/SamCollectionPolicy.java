package com.biddingagency.domain.opportunity.service;

import com.biddingagency.domain.setting.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * 한국 수행 공고 찾기와 낙찰 업체 자리표시 설정 (POL-045, CR-205), 시간대 없는 SAM 날짜 시각의 시간대 (POL-047, CR-223).
 * 행이 비었거나 형식이 틀리면 V70, V78 초기값과 같은 값으로 본다. 설정 하나가 틀렸다고 수집이 멈추면 안 된다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SamCollectionPolicy {

    static final String KEY_KOREA_SCAN_MAX_DAYS = "KOREA_SCAN_MAX_DAYS";
    static final String KEY_KOREA_PLACE_TERMS = "KOREA_PLACE_TERMS";
    static final String KEY_AWARDEE_PLACEHOLDER_NAMES = "AWARDEE_PLACEHOLDER_NAMES";
    static final String KEY_SAM_UNZONED_TIME_ZONE = "SAM_UNZONED_TIME_ZONE";

    static final int DEFAULT_KOREA_SCAN_MAX_DAYS = 30;
    static final List<String> DEFAULT_KOREA_PLACE_TERMS = List.of("Korea");
    static final List<String> DEFAULT_AWARDEE_PLACEHOLDER_NAMES = List.of("See Description");
    static final ZoneId DEFAULT_SAM_UNZONED_TIME_ZONE = ZoneId.of("Asia/Seoul");

    private static final String LIST_SEPARATOR = ",";

    private final SystemSettingService settings;

    public int koreaScanMaxDays() {
        return settings.findLong(KEY_KOREA_SCAN_MAX_DAYS)
                .filter(v -> v >= 1 && v <= Integer.MAX_VALUE)
                .map(Long::intValue)
                .orElse(DEFAULT_KOREA_SCAN_MAX_DAYS);
    }

    public List<String> koreaPlaceTerms() {
        return list(KEY_KOREA_PLACE_TERMS, DEFAULT_KOREA_PLACE_TERMS);
    }

    public List<String> awardeePlaceholderNames() {
        return list(KEY_AWARDEE_PLACEHOLDER_NAMES, DEFAULT_AWARDEE_PLACEHOLDER_NAMES);
    }

    public ZoneId unzonedTimeZone() {
        return settings.findValue(KEY_SAM_UNZONED_TIME_ZONE)
                .flatMap(SamCollectionPolicy::zone)
                .orElse(DEFAULT_SAM_UNZONED_TIME_ZONE);
    }

    private static Optional<ZoneId> zone(String value) {
        try {
            return Optional.of(ZoneId.of(value));
        } catch (DateTimeException e) {
            log.warn("설정값을 시간대로 읽지 못해 초기값으로 봅니다: key={}, value={}", KEY_SAM_UNZONED_TIME_ZONE, value);
            return Optional.empty();
        }
    }

    private List<String> list(String key, List<String> fallback) {
        List<String> values = settings.findValue(key)
                .map(v -> Arrays.stream(v.split(LIST_SEPARATOR)).map(String::trim).filter(s -> !s.isEmpty()).toList())
                .orElse(List.of());
        return values.isEmpty() ? fallback : values;
    }
}
