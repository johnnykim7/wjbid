package com.biddingagency.domain.bid.service;

import com.biddingagency.domain.notice.entity.Notice;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * 가격 표 머리 줄과 공고 가격 표 원문 줄 대조 (CR-222, BIZ-171).
 *
 * 12/06 군산 3회차는 가격 항목 단계가 그림 PDF 를 열지 않고 요약 사실로 줄을 지어내, 하위 CLIN 이 머리 번호로 묶이고
 * 수정 공고의 기준 연도 수량 변경이 옵션 연도에 들어갔는데 어떤 검사도 보지 않았다.
 * 대조 기준은 줄을 만든 단계가 아니라 그림을 직접 본 읽기 단계가 옮긴 원문 줄이다. 서버는 수량을 고치지 않는다.
 */
public final class PriceSourceCheck {

    private static final Pattern SUB_SUFFIX = Pattern.compile("[A-Z]+");
    private static final Pattern BLANK = Pattern.compile("\\s+");

    public enum Kind { MISSING, EXTRA, QUANTITY }

    public enum ChangeField { DESCRIPTION, QUANTITY, UNIT, PERIOD_OF_PERFORMANCE, ADDED, DELETED }

    /** 수량을 바꿀 수 있는 수정 공고 변경. 이행 기간만 바꾼 것은 달 단위 줄의 달 수 규칙으로만 설명된다 */
    private static final Set<ChangeField> QUANTITY_CHANGES =
            EnumSet.of(ChangeField.QUANTITY, ChangeField.DESCRIPTION, ChangeField.UNIT, ChangeField.ADDED);

    public record HeaderMismatch(String clin, String period, BigDecimal quantity, String unit, List<String> subClins) {
    }

    public record SourceMismatch(Kind kind, String clin, String period, BigDecimal quantity, String unit,
                                 BigDecimal sourceQuantity, String sourceUnit, String sourceRef) {
    }

    private record Line(String clin, String period, BigDecimal quantity, String unit, boolean header, String ref) {
    }

    private PriceSourceCheck() {
    }

    /**
     * 저장할 가격 항목. 보낸 가격 항목에 읽기 단계 결과의 원문 줄을 담는다.
     * 원문 줄이 없으면 빈 목록으로 담아, 옛 정의로 돈 분석이 새 가격 항목과 맞지 않는 앞 원문 줄을 남기지 않게 한다.
     */
    public static Map<String, Object> withSources(Map<String, Object> priceItems, List<?> extractResults) {
        Map<String, Object> saved = new LinkedHashMap<>(priceItems);
        saved.put(Notice.PRICE_SOURCES_KEY, sources(extractResults));
        return saved;
    }

    /** 읽기 단계 결과(파일마다 {index, structured_data}) 에서 원문 줄과 수정 공고 변경만 꺼낸다. 꼴이 맞지 않는 원소는 건너뛴다 */
    static Map<String, Object> sources(List<?> extractResults) {
        List<Map<String, Object>> lines = new ArrayList<>();
        List<Map<String, Object>> changes = new ArrayList<>();
        if (extractResults != null) {
            for (Object result : extractResults) {
                if (!(result instanceof Map<?, ?> resultMap) || !(resultMap.get("structured_data") instanceof Map<?, ?> data)) {
                    continue;
                }
                for (Object raw : list(data.get("priceLines"))) {
                    Map<String, Object> line = line(raw);
                    if (line != null) {
                        lines.add(line);
                    }
                }
                for (Object raw : list(data.get("priceChanges"))) {
                    Map<String, Object> change = change(raw);
                    if (change != null) {
                        changes.add(change);
                    }
                }
            }
        }
        Map<String, Object> sources = new LinkedHashMap<>();
        sources.put("lines", lines);
        sources.put("changes", changes);
        return sources;
    }

    private static Map<String, Object> line(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        String clin = clin(map.get("clin"));
        if (clin == null) {
            return null;
        }
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("clin", clin);
        line.put("description", map.get("description"));
        line.put("quantity", map.get("quantity"));
        line.put("unit", map.get("unit"));
        line.put("period", map.get("period"));
        line.put("page", map.get("page"));
        line.put("header", Boolean.TRUE.equals(map.get("header")) || "true".equalsIgnoreCase(String.valueOf(map.get("header"))));
        line.put("sourceFile", map.get("sourceFile"));
        return line;
    }

    private static Map<String, Object> change(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        String clin = clin(map.get("clin"));
        ChangeField field = field(map.get("field"));
        if (clin == null || field == null) {
            return null;
        }
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("clin", clin);
        change.put("field", field.name());
        change.put("from", map.get("from"));
        change.put("to", map.get("to"));
        change.put("page", map.get("page"));
        change.put("sourceFile", map.get("sourceFile"));
        return change;
    }

    /** 가격 항목 줄 가운데 하위 번호를 거느린 머리 번호에 수량이 붙은 줄. 원문 줄이 없어도 가격 항목의 하위 번호로 센다 */
    public static List<HeaderMismatch> headerMismatches(Map<String, Object> priceItems, Map<String, Object> sources) {
        List<Map<?, ?>> items = maps(priceItems == null ? null : priceItems.get("items"));
        List<Line> lines = sourceLines(sources);
        Set<String> allClins = new LinkedHashSet<>();
        items.forEach(item -> {
            String clin = clin(item.get("clin"));
            if (clin != null) {
                allClins.add(clin);
            }
        });
        lines.forEach(line -> allClins.add(line.clin()));
        Set<String> headers = headers(allClins, lines);

        List<HeaderMismatch> mismatches = new ArrayList<>();
        for (Map<?, ?> item : items) {
            String clin = clin(item.get("clin"));
            BigDecimal quantity = BidPriceService.decimal(item.get("quantity"));
            if (clin == null || quantity == null || !headers.contains(clin)) {
                continue;
            }
            mismatches.add(new HeaderMismatch(clin, text(item.get("period")), plain(quantity), text(item.get("unit")),
                    List.copyOf(subClins(clin, allClins))));
        }
        return mismatches;
    }

    /** 가격 항목과 원문 금액 줄의 차이. 원문 금액 줄이 없으면(이 CR 전 분석, 가격 표 없는 공고) 대조하지 않는다 */
    public static List<SourceMismatch> sourceMismatches(Map<String, Object> priceItems, Map<String, Object> sources) {
        List<Line> lines = sourceLines(sources);
        List<Map<?, ?>> items = maps(priceItems == null ? null : priceItems.get("items"));
        Set<String> allClins = new LinkedHashSet<>();
        items.forEach(item -> {
            String clin = clin(item.get("clin"));
            if (clin != null) {
                allClins.add(clin);
            }
        });
        lines.forEach(line -> allClins.add(line.clin()));
        Set<String> headers = headers(allClins, lines);

        Map<String, List<Line>> amountLines = new LinkedHashMap<>();
        Set<String> sourceClins = new LinkedHashSet<>();
        for (Line line : lines) {
            sourceClins.add(line.clin());
            if (!line.header() && line.quantity() != null && !headers.contains(line.clin())) {
                amountLines.computeIfAbsent(line.clin(), k -> new ArrayList<>()).add(line);
            }
        }
        if (amountLines.isEmpty()) {
            return List.of();
        }
        Map<String, Set<ChangeField>> changes = changes(sources);
        Map<String, Integer> monthsByPeriod = PricePeriodCheck.monthsOf(priceItems);

        Set<String> itemClins = new LinkedHashSet<>();
        items.forEach(item -> {
            String clin = clin(item.get("clin"));
            if (clin != null) {
                itemClins.add(clin);
            }
        });

        List<SourceMismatch> mismatches = new ArrayList<>();
        for (Map.Entry<String, List<Line>> entry : amountLines.entrySet()) {
            String clin = entry.getKey();
            if (!itemClins.contains(clin) && !changed(changes, clin, EnumSet.of(ChangeField.DELETED))) {
                Line line = entry.getValue().get(0);
                mismatches.add(new SourceMismatch(Kind.MISSING, clin, line.period(), line.quantity(), line.unit(),
                        line.quantity(), line.unit(), line.ref()));
            }
        }
        for (Map<?, ?> item : items) {
            String clin = clin(item.get("clin"));
            if (clin == null) {
                continue;
            }
            String period = text(item.get("period"));
            String unit = text(item.get("unit"));
            BigDecimal quantity = BidPriceService.decimal(item.get("quantity"));
            if (!sourceClins.contains(clin)) {
                if (!changed(changes, clin, EnumSet.of(ChangeField.ADDED))) {
                    mismatches.add(new SourceMismatch(Kind.EXTRA, clin, period, plain(quantity), unit, null, null, null));
                }
                continue;
            }
            List<Line> sourceLines = amountLines.get(clin);
            if (sourceLines == null || sameQuantity(quantity, sourceLines) || changed(changes, clin, QUANTITY_CHANGES)
                    || monthsMatch(quantity, unit, monthsByPeriod.get(period))) {
                continue;
            }
            Line line = sourceLines.get(0);
            mismatches.add(new SourceMismatch(Kind.QUANTITY, clin, period, plain(quantity), unit,
                    line.quantity(), line.unit(), line.ref()));
        }
        return mismatches;
    }

    /** 원문에서 머리 줄로 표시한 번호와, 그 번호 뒤에 영문자만 붙은 번호(0001 뒤 0001AA)가 있는 번호 */
    private static Set<String> headers(Set<String> allClins, List<Line> lines) {
        Set<String> headers = new LinkedHashSet<>();
        lines.stream().filter(Line::header).forEach(line -> headers.add(line.clin()));
        for (String clin : allClins) {
            if (!subClins(clin, allClins).isEmpty()) {
                headers.add(clin);
            }
        }
        return headers;
    }

    private static Set<String> subClins(String clin, Set<String> allClins) {
        Set<String> subs = new TreeSet<>();
        for (String other : allClins) {
            if (other.length() > clin.length() && other.startsWith(clin)
                    && SUB_SUFFIX.matcher(other.substring(clin.length())).matches()) {
                subs.add(other);
            }
        }
        return subs;
    }

    private static boolean sameQuantity(BigDecimal quantity, List<Line> sourceLines) {
        return quantity != null && sourceLines.stream().anyMatch(line -> line.quantity().compareTo(quantity) == 0);
    }

    private static boolean monthsMatch(BigDecimal quantity, String unit, Integer months) {
        return quantity != null && unit != null && months != null && PricePeriodCheck.isMonthUnit(unit)
                && quantity.compareTo(BigDecimal.valueOf(months)) == 0;
    }

    private static boolean changed(Map<String, Set<ChangeField>> changes, String clin, Set<ChangeField> fields) {
        Set<ChangeField> made = changes.get(clin);
        return made != null && made.stream().anyMatch(fields::contains);
    }

    private static Map<String, Set<ChangeField>> changes(Map<String, Object> sources) {
        Map<String, Set<ChangeField>> changes = new HashMap<>();
        for (Map<?, ?> change : maps(sources == null ? null : sources.get("changes"))) {
            String clin = clin(change.get("clin"));
            ChangeField field = field(change.get("field"));
            if (clin != null && field != null) {
                changes.computeIfAbsent(clin, k -> EnumSet.noneOf(ChangeField.class)).add(field);
            }
        }
        return changes;
    }

    private static List<Line> sourceLines(Map<String, Object> sources) {
        List<Line> lines = new ArrayList<>();
        for (Map<?, ?> map : maps(sources == null ? null : sources.get("lines"))) {
            String clin = clin(map.get("clin"));
            if (clin == null) {
                continue;
            }
            BigDecimal quantity = BidPriceService.decimal(map.get("quantity"));
            lines.add(new Line(clin, text(map.get("period")), plain(quantity), text(map.get("unit")),
                    Boolean.TRUE.equals(map.get("header")), ref(map.get("sourceFile"), map.get("page"))));
        }
        return lines;
    }

    private static String ref(Object sourceFile, Object page) {
        String file = text(sourceFile);
        String p = text(page);
        if (file == null) {
            return p == null ? null : "p." + p;
        }
        return p == null ? file : file + " p." + p;
    }

    private static ChangeField field(Object value) {
        String text = text(value);
        if (text == null) {
            return null;
        }
        try {
            return ChangeField.valueOf(text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String clin(Object value) {
        if (value == null) {
            return null;
        }
        String clin = BLANK.matcher(value.toString()).replaceAll("").toUpperCase(Locale.ROOT);
        return clin.isEmpty() ? null : clin;
    }

    private static List<?> list(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static List<Map<?, ?>> maps(Object value) {
        List<Map<?, ?>> maps = new ArrayList<>();
        for (Object raw : list(value)) {
            if (raw instanceof Map<?, ?> map) {
                maps.add(map);
            }
        }
        return maps;
    }

    private static BigDecimal plain(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }
}
