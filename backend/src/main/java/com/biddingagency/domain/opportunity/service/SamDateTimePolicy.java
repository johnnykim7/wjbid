package com.biddingagency.domain.opportunity.service;

import com.biddingagency.domain.setting.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Optional;

/**
 * 시간대 표시가 없는 SAM 날짜 시각을 읽을 시간대 (POL-047, CR-223).
 * 행이 비었거나 시간대 이름이 아니면 V78 초기값과 같은 값으로 본다. 설정 하나가 틀렸다고 수집이 멈추면 안 된다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SamDateTimePolicy {

    static final String KEY_SAM_UNZONED_TIME_ZONE = "SAM_UNZONED_TIME_ZONE";
    static final ZoneId DEFAULT_SAM_UNZONED_TIME_ZONE = ZoneId.of("Asia/Seoul");

    private final SystemSettingService settings;

    public ZoneId unzonedTimeZone() {
        return settings.findValue(KEY_SAM_UNZONED_TIME_ZONE)
                .flatMap(SamDateTimePolicy::zone)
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
}
