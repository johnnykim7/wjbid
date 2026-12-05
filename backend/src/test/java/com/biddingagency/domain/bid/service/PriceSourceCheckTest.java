package com.biddingagency.domain.bid.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PriceSourceCheckTest {

    private static Map<String, Object> item(String clin, Object quantity, String unit, String period) {
        Map<String, Object> item = new HashMap<>();
        item.put("clin", clin);
        item.put("quantity", quantity);
        item.put("unit", unit);
        item.put("period", period);
        return item;
    }

    private static Map<String, Object> line(String clin, Object quantity, String unit, boolean header, Object page) {
        Map<String, Object> line = new HashMap<>();
        line.put("clin", clin);
        line.put("quantity", quantity);
        line.put("unit", unit);
        line.put("header", header);
        line.put("page", page);
        line.put("sourceFile", "RFP.pdf");
        return line;
    }

    private static Map<String, Object> change(String clin, String field) {
        return Map.of("clin", clin, "field", field);
    }

    private static Map<String, Object> items(Map<String, Object>... items) {
        return Map.of("items", List.of(items));
    }

    private static Map<String, Object> sources(List<Map<String, Object>> lines, List<Map<String, Object>> changes) {
        return Map.of("lines", lines, "changes", changes);
    }

    @Test
    @DisplayName("TC-COMP-104 머리줄_원문머리표시_수량붙음")
    void 머리줄_원문머리표시_수량붙음() {
        Map<String, Object> sources = sources(List.of(line("0001", null, null, true, 3),
                line("0001AA", "6", "Months", false, 3), line("0001AB", "6", "Months", false, 3)), List.of());

        List<PriceSourceCheck.HeaderMismatch> mismatches =
                PriceSourceCheck.headerMismatches(items(item("0001", 6, "Month", "Base Period")), sources);

        assertThat(mismatches).singleElement().satisfies(m -> {
            assertThat(m.clin()).isEqualTo("0001");
            assertThat(m.subClins()).containsExactly("0001AA", "0001AB");
        });
    }

    @Test
    @DisplayName("TC-COMP-105 머리줄_원문없음_하위번호로판정")
    void 머리줄_원문없음_하위번호로판정() {
        Map<String, Object> priceItems = items(item("0002", 6, "Month", "Base Period"), item("0002AA", 6, "Months", "Base Period"));

        assertThat(PriceSourceCheck.headerMismatches(priceItems, null)).extracting(PriceSourceCheck.HeaderMismatch::clin)
                .containsExactly("0002");
        assertThat(PriceSourceCheck.sourceMismatches(priceItems, null)).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-106 머리줄_수량빔_세지않음")
    void 머리줄_수량빔_세지않음() {
        Map<String, Object> priceItems = items(item("0001", null, null, "Base Period"), item("0001AA", 6, "Months", "Base Period"));

        assertThat(PriceSourceCheck.headerMismatches(priceItems, null)).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-107 머리줄_숫자붙은번호_하위로보지않음")
    void 머리줄_숫자붙은번호_하위로보지않음() {
        Map<String, Object> priceItems = items(item("0001", 6, "Month", "Base Period"), item("00011", 1, "Each", "Base Period"));

        assertThat(PriceSourceCheck.headerMismatches(priceItems, null)).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-108 원문대조_빠진줄")
    void 원문대조_빠진줄() {
        Map<String, Object> sources = sources(List.of(line("0001AA", "6", "Months", false, 3),
                line("0001AB", "6", "Months", false, 3)), List.of());

        List<PriceSourceCheck.SourceMismatch> mismatches =
                PriceSourceCheck.sourceMismatches(items(item("0001AB", 6, "Months", "Base Period")), sources);

        assertThat(mismatches).singleElement().satisfies(m -> {
            assertThat(m.kind()).isEqualTo(PriceSourceCheck.Kind.MISSING);
            assertThat(m.clin()).isEqualTo("0001AA");
            assertThat(m.quantity()).isEqualByComparingTo("6");
            assertThat(m.unit()).isEqualTo("Months");
            assertThat(m.sourceRef()).isEqualTo("RFP.pdf p.3");
        });
    }

    @Test
    @DisplayName("TC-COMP-109 원문대조_수정공고삭제_빠짐아님")
    void 원문대조_수정공고삭제_빠짐아님() {
        Map<String, Object> sources = sources(List.of(line("0001AA", "6", "Months", false, 3),
                line("0001AB", "6", "Months", false, 3)), List.of(change("0001AA", "DELETED")));

        assertThat(PriceSourceCheck.sourceMismatches(items(item("0001AB", 6, "Months", "Base Period")), sources)).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-110 원문대조_원문에없는줄")
    void 원문대조_원문에없는줄() {
        Map<String, Object> sources = sources(List.of(line("0001AA", "6", "Months", false, 3)), List.of());

        List<PriceSourceCheck.SourceMismatch> mismatches = PriceSourceCheck.sourceMismatches(
                items(item("0001AA", 6, "Months", "Base Period"), item("0007", 1, "Each", "Base Period")), sources);

        assertThat(mismatches).singleElement().satisfies(m -> {
            assertThat(m.kind()).isEqualTo(PriceSourceCheck.Kind.EXTRA);
            assertThat(m.clin()).isEqualTo("0007");
            assertThat(m.period()).isEqualTo("Base Period");
            assertThat(m.sourceRef()).isNull();
        });
    }

    @Test
    @DisplayName("TC-COMP-111 원문대조_수정공고추가_원문에없어도통과")
    void 원문대조_수정공고추가_원문에없어도통과() {
        Map<String, Object> sources = sources(List.of(line("0001AA", "6", "Months", false, 3)), List.of(change("0007", "ADDED")));

        assertThat(PriceSourceCheck.sourceMismatches(
                items(item("0001AA", 6, "Months", "Base Period"), item("0007", 1, "Each", "Base Period")), sources)).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-112 원문대조_수량없는원문줄_세지않음")
    void 원문대조_수량없는원문줄_세지않음() {
        Map<String, Object> sources = sources(List.of(line("0001AA", "6", "Months", false, 3),
                line("0004", null, null, false, 4), line("1004", null, "Each", false, 6)), List.of());

        assertThat(PriceSourceCheck.sourceMismatches(
                items(item("0001AA", 6, "Months", "Base Period"), item("0004", null, null, "Base Period")), sources)).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-113 원문대조_수량다름_옵션연도")
    void 원문대조_수량다름_옵션연도() {
        Map<String, Object> sources = sources(List.of(line("0003AD", "4", "Lot", false, 4), line("1003AD", "4", "Lot", false, 6)),
                List.of(change("0003AD", "DESCRIPTION")));

        List<PriceSourceCheck.SourceMismatch> mismatches = PriceSourceCheck.sourceMismatches(
                items(item("0003AD", 2, "Lot", "Base Period"), item("1003AD", 2, "Lot", "Option Period 1")), sources);

        assertThat(mismatches).singleElement().satisfies(m -> {
            assertThat(m.kind()).isEqualTo(PriceSourceCheck.Kind.QUANTITY);
            assertThat(m.clin()).isEqualTo("1003AD");
            assertThat(m.quantity()).isEqualByComparingTo("2");
            assertThat(m.sourceQuantity()).isEqualByComparingTo("4");
            assertThat(m.sourceRef()).isEqualTo("RFP.pdf p.6");
        });
    }

    @Test
    @DisplayName("TC-COMP-114 원문대조_이행기간만바뀜_달수맞음_통과")
    void 원문대조_이행기간만바뀜_달수맞음_통과() {
        Map<String, Object> sources = sources(List.of(line("0001AA", "11", "Months", false, 3)),
                List.of(change("0001AA", "PERIOD_OF_PERFORMANCE")));
        Map<String, Object> priceItems = Map.of("items", List.of(item("0001AA", 6, "Months", "Base Period")),
                "periods", List.of(Map.of("period", "Base Period", "start", "2025-06-15", "end", "2025-12-14")));

        assertThat(PriceSourceCheck.sourceMismatches(priceItems, sources)).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-115 원문대조_이행기간만바뀜_달아닌단위_셈")
    void 원문대조_이행기간만바뀜_달아닌단위_셈() {
        Map<String, Object> sources = sources(List.of(line("0003AA", "4", "Lot", false, 3)),
                List.of(change("0003AA", "PERIOD_OF_PERFORMANCE")));

        assertThat(PriceSourceCheck.sourceMismatches(items(item("0003AA", 2, "Lot", "Base Period")), sources))
                .extracting(PriceSourceCheck.SourceMismatch::kind).containsExactly(PriceSourceCheck.Kind.QUANTITY);
    }

    @Test
    @DisplayName("TC-COMP-116 원문대조_수량빔_원문수량있음_셈")
    void 원문대조_수량빔_원문수량있음_셈() {
        Map<String, Object> sources = sources(List.of(line("0001AA", "6", "Months", false, 3)), List.of());

        assertThat(PriceSourceCheck.sourceMismatches(items(item("0001AA", null, "Months", "Base Period")), sources))
                .singleElement().satisfies(m -> {
                    assertThat(m.kind()).isEqualTo(PriceSourceCheck.Kind.QUANTITY);
                    assertThat(m.quantity()).isNull();
                    assertThat(m.sourceQuantity()).isEqualByComparingTo("6");
                });
    }

    @Test
    @DisplayName("TC-COMP-117 원문대조_수량표기_숫자로견줌")
    void 원문대조_수량표기_숫자로견줌() {
        Map<String, Object> sources = sources(List.of(line("0002AA", "1,000", "SF", false, 3),
                line("0003AD", "4", "Lot", false, 4)), List.of());

        assertThat(PriceSourceCheck.sourceMismatches(
                items(item("0002AA", "1000", "SF", "Base Period"), item("0003AD", "4.0", "Lot", "Base Period")), sources)).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-118 원문대조_같은번호원문둘_어느하나와같으면통과")
    void 원문대조_같은번호원문둘_어느하나와같으면통과() {
        List<Map<String, Object>> lines = new ArrayList<>(List.of(line("0001AA", "11", "Months", false, 3)));
        Map<String, Object> amended = line("0001AA", "6", "Months", false, 2);
        amended.put("sourceFile", "Amendment_0002.pdf");
        lines.add(amended);

        assertThat(PriceSourceCheck.sourceMismatches(items(item("0001AA", 6, "Months", "Base Period")),
                sources(lines, List.of()))).isEmpty();
    }

    @Test
    @DisplayName("TC-COMP-119 원문대조_원문금액줄없음_대조안함")
    void 원문대조_원문금액줄없음_대조안함() {
        Map<String, Object> sources = sources(List.of(line("0001", null, null, true, 3), line("0004", null, null, false, 4)),
                List.of());

        assertThat(PriceSourceCheck.sourceMismatches(items(item("0001AA", 6, "Months", "Base Period")), sources)).isEmpty();
        assertThat(PriceSourceCheck.sourceMismatches(items(item("0001AA", 6, "Months", "Base Period")), null)).isEmpty();
    }
}
