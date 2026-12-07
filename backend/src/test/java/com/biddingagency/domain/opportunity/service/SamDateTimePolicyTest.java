package com.biddingagency.domain.opportunity.service;

import com.biddingagency.domain.setting.service.SystemSettingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

/**
 * TC-OPP-069 ~ 071 (CR-223): 시간대 없는 SAM 날짜 시각을 읽을 시간대 설정(POL-047).
 */
@ExtendWith(MockitoExtension.class)
class SamDateTimePolicyTest {

    @Mock private SystemSettingService settings;

    @InjectMocks
    private SamDateTimePolicy policy;

    @Test
    @DisplayName("IT-09-051 4 TC-OPP-069 시간대설정_미국동부_그시간대")
    void 시간대설정_미국동부_그시간대() {
        given(settings.findValue(SamDateTimePolicy.KEY_SAM_UNZONED_TIME_ZONE)).willReturn(Optional.of("America/New_York"));

        assertThat(policy.unzonedTimeZone()).isEqualTo(ZoneId.of("America/New_York"));
    }

    @Test
    @DisplayName("IT-09-051 5 TC-OPP-070 시간대설정없음_서울")
    void 시간대설정없음_서울() {
        given(settings.findValue(SamDateTimePolicy.KEY_SAM_UNZONED_TIME_ZONE)).willReturn(Optional.empty());

        assertThat(policy.unzonedTimeZone()).isEqualTo(ZoneId.of("Asia/Seoul"));
    }

    @Test
    @DisplayName("IT-09-051 5 TC-OPP-071 시간대설정이름아님_서울")
    void 시간대설정이름아님_서울() {
        given(settings.findValue(SamDateTimePolicy.KEY_SAM_UNZONED_TIME_ZONE)).willReturn(Optional.of("Korea Time"));

        assertThat(policy.unzonedTimeZone()).isEqualTo(ZoneId.of("Asia/Seoul"));
    }
}
