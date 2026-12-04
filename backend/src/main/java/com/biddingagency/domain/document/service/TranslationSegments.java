package com.biddingagency.domain.document.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 판 본문(TipTap JSON)에서 번역할 글 칸을 모으고 조각으로 묶고 한글로 다시 짓는다 (CR-215, BIZ-169).
 * 모으기와 다시 짓기가 같은 순회를 써서 칸 id(본문 순서 번호)가 어긋나지 않는다.
 */
public final class TranslationSegments {

    /** 글 칸 하나. node 는 그 칸의 JSON 이고 다시 짓기에서 content 를 갈아 끼운다 */
    public record Segment(int id, String text, Map<String, Object> node) {
    }

    private static final Set<String> TEXT_BLOCKS = Set.of("heading", "paragraph");
    /** 붙임 칸은 고객 서류 쪽을 가리키는 자리라 옮기지 않는다(BIZ-137) */
    private static final Set<String> SKIPPED = Set.of("codeBlock", "horizontalRule", "evidencePages");

    private TranslationSegments() {
    }

    public static List<Segment> collect(Map<String, Object> doc) {
        List<Segment> out = new ArrayList<>();
        walk(doc, out);
        return out;
    }

    /** 조각 글자 수 합이 상한을 초과하기 전까지 담는다. 상한보다 큰 칸은 혼자 한 조각이다 */
    public static List<List<Segment>> chunk(List<Segment> segments, int chunkChars) {
        List<List<Segment>> chunks = new ArrayList<>();
        List<Segment> current = new ArrayList<>();
        int size = 0;
        for (Segment s : segments) {
            int len = s.text().length();
            if (!current.isEmpty() && size + len > chunkChars) {
                chunks.add(current);
                current = new ArrayList<>();
                size = 0;
            }
            current.add(s);
            size += len;
        }
        if (!current.isEmpty()) {
            chunks.add(current);
        }
        return chunks;
    }

    /** 판 본문을 복사해 글 칸마다 한글 text 노드 하나로 바꾼다. 글자 꾸밈은 옮기지 않고 판 본문은 그대로 둔다 */
    public static Map<String, Object> rebuild(Map<String, Object> doc, Map<Integer, String> koById) {
        Map<String, Object> copy = copyMap(doc);
        for (Segment s : collect(copy)) {
            s.node().put("content", koNodes(koById.get(s.id())));
        }
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static void walk(Object node, List<Segment> out) {
        if (!(node instanceof Map<?, ?> map)) {
            return;
        }
        Object type = map.get("type");
        if (SKIPPED.contains(type)) {
            return;
        }
        if (TEXT_BLOCKS.contains(type)) {
            String text = inlineText(map.get("content"));
            if (!text.isBlank()) {
                out.add(new Segment(out.size() + 1, text, (Map<String, Object>) map));
            }
            return;
        }
        if (map.get("content") instanceof List<?> children) {
            children.forEach(child -> walk(child, out));
        }
    }

    private static String inlineText(Object content) {
        if (!(content instanceof List<?> children)) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Object child : children) {
            if (!(child instanceof Map<?, ?> inline)) {
                continue;
            }
            Object type = inline.get("type");
            if ("text".equals(type) && inline.get("text") instanceof String t) {
                sb.append(t);
            } else if ("hardBreak".equals(type)) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /** 편집기는 빈 text 노드를 받지 않아 빈 토막은 넣지 않는다 */
    private static List<Object> koNodes(String ko) {
        List<Object> nodes = new ArrayList<>();
        if (ko == null) {
            return nodes;
        }
        String[] lines = ko.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isEmpty()) {
                Map<String, Object> text = new LinkedHashMap<>();
                text.put("type", "text");
                text.put("text", lines[i]);
                nodes.add(text);
            }
            if (i < lines.length - 1) {
                Map<String, Object> br = new LinkedHashMap<>();
                br.put("type", "hardBreak");
                nodes.add(br);
            }
        }
        return nodes;
    }

    private static Map<String, Object> copyMap(Map<?, ?> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((k, v) -> copy.put(String.valueOf(k), copyValue(v)));
        return copy;
    }

    private static Object copyValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return copyMap(map);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            list.forEach(v -> copy.add(copyValue(v)));
            return copy;
        }
        return value;
    }
}
