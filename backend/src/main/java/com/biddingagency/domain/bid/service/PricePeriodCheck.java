package com.biddingagency.domain.bid.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 가격 표 수량과 계약 기간 대조 (CR-213, BIZ-168).
 *
 * 수정 공고가 기간을 바꿨는데 가격 표 수량이 원 공고 값으로 남아도 어떤 검사도 보지 않았다(12/03 군산 11 Months, 기간 6개월).
 * 달 단위 줄만, 기간 날짜가 꼭 달로 떨어질 때만 센다. 서버는 수량을 고치지 않는다.
 */
public final class PricePeriodCheck {

    private static final Set<String> MONTH_UNITS = Set.of("MONTH", "MONTHS", "MO", "MOS");

    private PricePeriodCheck() {
    }

    public record Mismatch(String clin, String period, BigDecimal quantity, String unit,
                           String periodStart, String periodEnd, int months) {
    }

    private record Span(LocalDate start, LocalDate end) {
    }

    /** 공고문 가격 항목에서 기간 수량 불일치 줄. periods 가 없는 가격 항목은 빈 목록 */
    public static List<Mismatch> mismatches(Map<String, Object> priceItemsJson) {
        if (priceItemsJson == null || !(priceItemsJson.get("items") instanceof List<?> items)
                || !(priceItemsJson.get("periods") instanceof List<?> periods)) {
            return List.of();
        }
        Map<String, Span> spans = spans(periods);
        Map<String, Integer> monthsByPeriod = monthsByPeriod(spans);
        List<Mismatch> mismatches = new ArrayList<>();
        for (Object raw : items) {
            if (!(raw instanceof Map<?, ?> item)) {
                continue;
            }
            String period = text(item.get("period"));
            String unit = text(item.get("unit"));
            BigDecimal quantity = BidPriceService.decimal(item.get("quantity"));
            Integer months = monthsByPeriod.get(period);
            if (months == null || quantity == null || unit == null || !isMonthUnit(unit)) {
                continue;
            }
            if (quantity.compareTo(BigDecimal.valueOf(months)) != 0) {
                Span span = spans.get(period);
                mismatches.add(new Mismatch(text(item.get("clin")), period, quantity, unit,
                        span.start().toString(), span.end().toString(), months));
            }
        }
        return mismatches;
    }

    /** 공고문 가격 항목의 기간 글자마다 달 수. 원문 옮김 대조(CR-222)가 달 단위 줄 수량을 설명할 때 쓴다 */
    static Map<String, Integer> monthsOf(Map<String, Object> priceItemsJson) {
        if (priceItemsJson == null || !(priceItemsJson.get("periods") instanceof List<?> periods)) {
            return Map.of();
        }
        return monthsByPeriod(spans(periods));
    }

    static boolean isMonthUnit(String unit) {
        return MONTH_UNITS.contains(unit.replace(".", "").trim().toUpperCase(Locale.ROOT));
    }

    /** 기간 글자마다 달 수. 날짜가 비었거나, 달로 떨어지지 않거나, 같은 글자에 날짜가 둘이면 넣지 않는다 */
    private static Map<String, Integer> monthsByPeriod(Map<String, Span> spans) {
        Map<String, Integer> months = new HashMap<>();
        for (Map.Entry<String, Span> entry : spans.entrySet()) {
            Span span = entry.getValue();
            Period length = Period.between(span.start(), span.end().plusDays(1));
            int count = length.getYears() * 12 + length.getMonths();
            if (length.getDays() == 0 && !length.isNegative() && count > 0) {
                months.put(entry.getKey(), count);
            }
        }
        return months;
    }

    private static Map<String, Span> spans(List<?> periods) {
        Map<String, Span> spans = new HashMap<>();
        Set<String> ambiguous = new HashSet<>();
        for (Object raw : periods) {
            if (!(raw instanceof Map<?, ?> map)) {
                continue;
            }
            String period = text(map.get("period"));
            LocalDate start = date(map.get("start"));
            LocalDate end = date(map.get("end"));
            if (period == null || start == null || end == null) {
                continue;
            }
            Span span = new Span(start, end);
            Span before = spans.putIfAbsent(period, span);
            if (before != null && !before.equals(span)) {
                ambiguous.add(period);
            }
        }
        ambiguous.forEach(spans::remove);
        return spans;
    }

    private static LocalDate date(Object value) {
        String text = text(value);
        if (text == null) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }
}
