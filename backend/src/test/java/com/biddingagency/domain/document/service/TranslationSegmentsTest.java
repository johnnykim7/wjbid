package com.biddingagency.domain.document.service;

import com.biddingagency.domain.document.service.TranslationSegments.Segment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TC-DOC-703 ~ TC-DOC-707 (CR-215, BIZ-169): 판 본문에서 글 칸을 모으고 조각으로 묶고 한글로 다시 짓는다.
 */
class TranslationSegmentsTest {

    private static Map<String, Object> node(String type, Object... children) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        if (children.length > 0) {
            m.put("content", new ArrayList<>(List.of(children)));
        }
        return m;
    }

    private static Map<String, Object> text(String t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "text");
        m.put("text", t);
        return m;
    }

    private static Map<String, Object> bold(String t) {
        Map<String, Object> m = text(t);
        m.put("marks", new ArrayList<>(List.of(Map.of("type", "bold"))));
        return m;
    }

    private static Map<String, Object> heading(int level, String t) {
        Map<String, Object> h = node("heading", text(t));
        h.put("attrs", new LinkedHashMap<>(Map.of("level", level)));
        return h;
    }

    private static Map<String, Object> evidence() {
        Map<String, Object> e = node("evidencePages");
        e.put("attrs", new LinkedHashMap<>(Map.of("fileName", "license.pdf", "pages", "2-3")));
        return e;
    }

    private static List<Segment> segments(int... lengths) {
        List<Segment> out = new ArrayList<>();
        for (int i = 0; i < lengths.length; i++) {
            out.add(new Segment(i + 1, "a".repeat(lengths[i]), Map.of()));
        }
        return out;
    }

    @Test
    @DisplayName("IT-10-193 1 TC-DOC-703 글칸모으기_제목문단목록표칸")
    void collectTextBlocksInOrder() {
        Map<String, Object> doc = node("doc",
                heading(1, "1. Technical Approach"),
                node("paragraph", text("We deliver"), node("hardBreak"), text("on time.")),
                node("bulletList", node("listItem", node("paragraph", text("Item one")))),
                node("table", node("tableRow",
                        node("tableHeader", node("paragraph", text("CLIN"))),
                        node("tableCell", node("paragraph", text("0001AA"))))),
                node("blockquote", node("paragraph", text("Quoted line"))));

        List<Segment> segs = TranslationSegments.collect(doc);

        assertThat(segs).extracting(Segment::id).containsExactly(1, 2, 3, 4, 5, 6);
        assertThat(segs).extracting(Segment::text).containsExactly(
                "1. Technical Approach", "We deliver\non time.", "Item one", "CLIN", "0001AA", "Quoted line");
    }

    @Test
    @DisplayName("IT-10-193 2 TC-DOC-704 글칸모으기_붙임빈칸코드제외")
    void skipEvidenceBlankCodeAndRule() {
        Map<String, Object> doc = node("doc",
                evidence(),
                node("paragraph"),
                node("paragraph", text("   ")),
                node("codeBlock", text("x = 1")),
                node("horizontalRule"));

        assertThat(TranslationSegments.collect(doc)).isEmpty();
    }

    @Test
    @DisplayName("IT-10-193 3 TC-DOC-705 조각묶기_설정글자수")
    void chunkWithinLimit() {
        List<List<Segment>> chunks = TranslationSegments.chunk(segments(3000, 3000, 3000), 6000);

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0)).extracting(Segment::id).containsExactly(1, 2);
        assertThat(chunks.get(1)).extracting(Segment::id).containsExactly(3);
    }

    @Test
    @DisplayName("IT-10-193 4 TC-DOC-706 조각묶기_큰칸혼자")
    void oversizedSegmentAlone() {
        List<List<Segment>> chunks = TranslationSegments.chunk(segments(9000, 100), 6000);

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0)).extracting(Segment::id).containsExactly(1);
        assertThat(chunks.get(1)).extracting(Segment::id).containsExactly(2);
    }

    @Test
    @DisplayName("IT-10-193 5,6,7 TC-DOC-707 다시짓기_짜임그대로꾸밈없음")
    @SuppressWarnings("unchecked")
    void rebuildKeepsStructure() {
        Map<String, Object> doc = node("doc",
                heading(2, "Scope"),
                node("paragraph", text("Plain "), bold("bold"), text(" end")),
                node("table", node("tableRow", node("tableCell", node("paragraph", text("Cell"))))),
                evidence(),
                node("paragraph", text("Line one"), node("hardBreak"), text("Line two")));
        String before = doc.toString();

        Map<String, Object> ko = TranslationSegments.rebuild(doc,
                Map.of(1, "범위", 2, "보통 굵게 끝", 3, "칸", 4, "첫 줄\n둘째 줄"));

        List<Object> blocks = (List<Object>) ko.get("content");
        assertThat(blocks).hasSize(5);
        Map<String, Object> h = (Map<String, Object>) blocks.get(0);
        assertThat(h.get("type")).isEqualTo("heading");
        assertThat(h.get("attrs")).isEqualTo(Map.of("level", 2));
        assertThat(h.get("content")).isEqualTo(List.of(Map.of("type", "text", "text", "범위")));
        Map<String, Object> p = (Map<String, Object>) blocks.get(1);
        assertThat(p.get("content")).isEqualTo(List.of(Map.of("type", "text", "text", "보통 굵게 끝")));
        Map<String, Object> cellParagraph = (Map<String, Object>) ((List<Object>) ((Map<String, Object>) ((List<Object>)
                ((Map<String, Object>) ((List<Object>) ((Map<String, Object>) blocks.get(2)).get("content")).get(0))
                        .get("content")).get(0)).get("content")).get(0);
        assertThat(cellParagraph.get("content")).isEqualTo(List.of(Map.of("type", "text", "text", "칸")));
        Map<String, Object> last = (Map<String, Object>) blocks.get(4);
        assertThat(last.get("content")).isEqualTo(List.of(
                Map.of("type", "text", "text", "첫 줄"),
                Map.of("type", "hardBreak"),
                Map.of("type", "text", "text", "둘째 줄")));

        assertThat(blocks.get(3)).isEqualTo(evidence());
        assertThat(doc.toString()).isEqualTo(before);
    }
}
