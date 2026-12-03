package com.biddingagency.domain.bid.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 가격 표 수량과 계약 기간 대조 (CR-213, BIZ-168)
 */
class PricePeriodCheckTest {

    private static Map<String, Object> line(String clin, Object quantity, String unit, String period) {
        Map<String, Object> line = new HashMap<>();
        line.put("clin", clin);
        line.put("quantity", quantity);
        line.put("unit", unit);
        line.put("period", period);
        return line;
    }

    private static Map<String, Object> period(String period, String start, String end) {
        Map<String, Object> row = new HashMap<>();
        row.put("period", period);
        row.put("start", start);
        row.put("end", end);
        return row;
    }

    private static final Map<String, Object> BASE_6 = period("Base Period", "2025-06-15", "2025-12-14");

    @Test
    @DisplayName("IT-10-189 기간수량_날짜만바뀐기간_불일치")
    void 기간수량_11개월과6개월기간_불일치() {
        List<PricePeriodCheck.Mismatch> found = PricePeriodCheck.mismatches(Map.of(
                "items", List.of(line("0001AA", 11, "Months", "Base Period")), "periods", List.of(BASE_6)));

        assertThat(found).containsExactly(new PricePeriodCheck.Mismatch("0001AA", "Base Period", new BigDecimal("11"),
                "Months", "2025-06-15", "2025-12-14", 6));
    }

    @Test
    @DisplayName("TC-COMP-092 기간수량_맞음_불일치없음")
    void 기간수량_맞음_불일치없음() {
        assertThat(PricePeriodCheck.mismatches(Map.of(
                "items", List.of(line("0001AA", 6, "Months", "Base Period")), "periods", List.of(BASE_6)))).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-093 기간수량_단위표기_대소문자마침표무시")
    void 기간수량_단위표기_대소문자마침표무시() {
        List<PricePeriodCheck.Mismatch> found = PricePeriodCheck.mismatches(Map.of("items", List.of(
                line("0001AA", 11, "Mos.", "Base Period"),
                line("0001AB", 11, "MO", "Base Period"),
                line("0001AC", "11", "months", "Base Period")), "periods", List.of(BASE_6)));

        assertThat(found).extracting(PricePeriodCheck.Mismatch::clin).containsExactly("0001AA", "0001AB", "0001AC");
    }

    @Test
    @DisplayName("TC-COMP-094 기간수량_달아닌단위_대조안함")
    void 기간수량_달아닌단위_대조안함() {
        assertThat(PricePeriodCheck.mismatches(Map.of("items", List.of(
                line("0001AA", 11, "EA", "Base Period"),
                line("0001AB", 11, "Lot", "Base Period"),
                line("0001AC", 11, "SF", "Base Period")), "periods", List.of(BASE_6)))).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-095 기간수량_달로떨어지지않는기간_대조안함")
    void 기간수량_달로떨어지지않는기간_대조안함() {
        assertThat(PricePeriodCheck.mismatches(Map.of(
                "items", List.of(line("0001AA", 11, "Months", "Base Period")),
                "periods", List.of(period("Base Period", "2025-06-15", "2025-12-20"))))).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-096 기간수량_날짜빈기간_대조안함")
    void 기간수량_날짜빈기간_대조안함() {
        assertThat(PricePeriodCheck.mismatches(Map.of(
                "items", List.of(line("0001AA", 11, "Months", "Base Period")),
                "periods", List.of(period("Base Period", "", "2025-12-14"))))).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-097 기간수량_periods없는공고_대조안함")
    void 기간수량_periods없는공고_대조안함() {
        assertThat(PricePeriodCheck.mismatches(Map.of(
                "items", List.of(line("0001AA", 11, "Months", "Base Period"))))).isEmpty();
        assertThat(PricePeriodCheck.mismatches(null)).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-098 기간수량_수량빈줄_대조안함")
    void 기간수량_수량빈줄_대조안함() {
        assertThat(PricePeriodCheck.mismatches(Map.of(
                "items", List.of(line("0001AA", null, "Months", "Base Period")), "periods", List.of(BASE_6)))).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-099 기간수량_같은기간글자날짜둘_대조안함")
    void 기간수량_같은기간글자날짜둘_대조안함() {
        assertThat(PricePeriodCheck.mismatches(Map.of(
                "items", List.of(line("0001AA", 11, "Months", "Base Period")),
                "periods", List.of(BASE_6, period("Base Period", "2025-06-15", "2026-05-14"))))).isEmpty();
    }

    @Test
    @DisplayName("IT-10-190 기간일부만쓰는줄_불일치로봄")
    void 기간일부만쓰는줄_불일치로봄() {
        List<PricePeriodCheck.Mismatch> found = PricePeriodCheck.mismatches(Map.of("items", List.of(
                line("0001AA", 1, "MO", "Base Year"),
                line("0001AB", 12, "MO", "Base Year")),
                "periods", List.of(period("Base Year", "2025-01-01", "2025-12-31"))));

        assertThat(found).extracting(PricePeriodCheck.Mismatch::clin, PricePeriodCheck.Mismatch::months)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("0001AA", 12));
    }
}
