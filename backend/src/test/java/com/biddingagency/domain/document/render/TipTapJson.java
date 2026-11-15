package com.biddingagency.domain.document.render;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 시험용 버전 내용(TipTap JSON) 조립 */
public final class TipTapJson {

    private TipTapJson() {
    }

    @SafeVarargs
    public static Map<String, Object> doc(Map<String, Object>... nodes) {
        return Map.of("type", "doc", "content", List.of(nodes));
    }

    public static Map<String, Object> heading(int level, String text) {
        return Map.of("type", "heading", "attrs", Map.of("level", level), "content", List.of(text(text)));
    }

    @SafeVarargs
    public static Map<String, Object> paragraph(Map<String, Object>... runs) {
        return Map.of("type", "paragraph", "content", List.of(runs));
    }

    public static Map<String, Object> paragraph(String text) {
        return paragraph(text(text));
    }

    public static Map<String, Object> text(String text) {
        return Map.of("type", "text", "text", text);
    }

    public static Map<String, Object> bold(String text) {
        return Map.of("type", "text", "text", text, "marks", List.of(Map.of("type", "bold")));
    }

    public static Map<String, Object> italic(String text) {
        return Map.of("type", "text", "text", text, "marks", List.of(Map.of("type", "italic")));
    }

    public static Map<String, Object> bulletList(String... items) {
        return list("bulletList", items);
    }

    public static Map<String, Object> orderedList(String... items) {
        return list("orderedList", items);
    }

    private static Map<String, Object> list(String type, String... items) {
        return Map.of("type", type, "content", Arrays.stream(items)
                .map(item -> Map.<String, Object>of("type", "listItem", "content", List.of(paragraph(item))))
                .toList());
    }

    /** 첫 줄은 머리 줄, 나머지는 몸 줄 */
    @SafeVarargs
    public static Map<String, Object> table(List<String> header, List<String>... rows) {
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        out.add(row("tableHeader", header));
        for (List<String> row : rows) {
            out.add(row("tableCell", row));
        }
        return Map.of("type", "table", "content", out);
    }

    private static Map<String, Object> row(String cellType, List<String> cells) {
        return Map.of("type", "tableRow", "content", cells.stream()
                .map(c -> Map.<String, Object>of("type", cellType, "content", List.of(paragraph(c))))
                .toList());
    }

    public static Map<String, Object> evidencePages(UUID clientDocumentId, String fileName, int from, int to) {
        return Map.of("type", "evidencePages", "attrs", Map.of("reqId", "REQ-1",
                "clientDocumentId", clientDocumentId.toString(), "fileName", fileName, "pageFrom", from, "pageTo", to));
    }
}
