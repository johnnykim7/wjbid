package com.biddingagency.domain.opportunity.service;

import com.biddingagency.domain.setting.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * 한국 수행 공고 찾기와 낙찰 업체 자리표시 설정 (POL-045, CR-205).
 * 행이 비었거나 형식이 틀리면 V70 초기값과 같은 값으로 본다. 설정 하나가 틀렸다고 수집이 멈추면 안 된다.
 */
@Component
@RequiredArgsConstructor
public class SamCollectionPolicy {

    static final String KEY_KOREA_SCAN_MAX_DAYS = "KOREA_SCAN_MAX_DAYS";
    static final String KEY_KOREA_PLACE_TERMS = "KOREA_PLACE_TERMS";
    static final String KEY_AWARDEE_PLACEHOLDER_NAMES = "AWARDEE_PLACEHOLDER_NAMES";

    static final int DEFAULT_KOREA_SCAN_MAX_DAYS = 30;
    static final List<String> DEFAULT_KOREA_PLACE_TERMS = List.of("Korea");
    static final List<String> DEFAULT_AWARDEE_PLACEHOLDER_NAMES = List.of("See Description");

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

    private List<String> list(String key, List<String> fallback) {
        List<String> values = settings.findValue(key)
                .map(v -> Arrays.stream(v.split(LIST_SEPARATOR)).map(String::trim).filter(s -> !s.isEmpty()).toList())
                .orElse(List.of());
        return values.isEmpty() ? fallback : values;
    }
}
