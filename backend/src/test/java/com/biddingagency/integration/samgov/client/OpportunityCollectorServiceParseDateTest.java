package com.biddingagency.integration.samgov.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class OpportunityCollectorServiceParseDateTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Test
    @DisplayName("IT-09-051 2 서울시각_마감_서울벽시계그대로")
    void 서울시각_마감_서울벽시계그대로() {
        assertThat(OpportunityCollectorService.parseDate("2026-11-03T13:00:00+09:00", SEOUL))
                .isEqualTo(LocalDateTime.of(2026, 11, 3, 13, 0));
    }

    @Test
    void 미국시각_마감_서울시각으로옮겨짐() {
        assertThat(OpportunityCollectorService.parseDate("2026-03-05T16:30:00-04:00", SEOUL))
                .isEqualTo(LocalDateTime.of(2026, 3, 6, 5, 30));
    }

    @Test
    void 날짜만_게시일_자정() {
        assertThat(OpportunityCollectorService.parseDate("2026-10-11", SEOUL))
                .isEqualTo(LocalDateTime.of(2026, 10, 11, 0, 0));
    }

    @Test
    @DisplayName("IT-09-051 1 TC-OPP-064 시간대없는마감_설정서울_원본시각그대로")
    void 시간대없는마감_설정서울_원본시각그대로() {
        assertThat(OpportunityCollectorService.parseDate("2027-01-04T11:00:00", SEOUL))
                .isEqualTo(LocalDateTime.of(2027, 1, 4, 11, 0));
    }

    @Test
    @DisplayName("IT-09-051 4 TC-OPP-065 시간대없는마감_설정미국동부_서울시각으로옮겨짐")
    void 시간대없는마감_설정미국동부_서울시각으로옮겨짐() {
        assertThat(OpportunityCollectorService.parseDate("2026-12-14T13:00:00", NEW_YORK))
                .isEqualTo(LocalDateTime.of(2026, 12, 15, 3, 0));
    }

    @Test
    @DisplayName("TC-OPP-066 공백날짜시각_설정미국동부_서울시각으로옮겨짐")
    void 공백날짜시각_설정미국동부_서울시각으로옮겨짐() {
        assertThat(OpportunityCollectorService.parseDate("2026-12-14 13:00:00", NEW_YORK))
                .isEqualTo(LocalDateTime.of(2026, 12, 15, 3, 0));
    }

    @Test
    @DisplayName("IT-09-051 3 TC-OPP-067 읽지못하는형식_빈칸")
    void 읽지못하는형식_빈칸() {
        assertThat(OpportunityCollectorService.parseDate("12/14/2026", SEOUL)).isNull();
    }
}
