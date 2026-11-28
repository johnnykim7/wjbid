package com.biddingagency.domain.document.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 버전 내용(TipTap JSON)을 그릴 블록으로 해석한다 (CR-173 4회차, BIZ-153).
 * PDF 와 Word 가 이 해석 하나를 같이 써서 두 파일의 내용이 같다.
 */
public final class DocumentRenderModel {

    public static final String EVIDENCE_PAGES = "evidencePages";
    /** 블록 안 제목이 놓이는 가장 높은 단계. 1 은 장 제목, 2 는 절 제목이라 목차와 간지에 오른다 */
    public static final int BLOCK_HEADING_LEVEL = 3;
    /** 편집기(TipTap 기본)가 받는 가장 낮은 제목 단계 */
    public static final int LOWEST_HEADING_LEVEL = 6;

    private DocumentRenderModel() {
    }

    /** 노드가 제목이면 그릴 때 쓰는 단계, 아니면 0. 단계가 없거나 1 보다 작으면 장 제목으로 읽는다 */
    public static int headingLevel(Map<?, ?> node) {
        return "heading".equals(node.get("type")) ? Math.max(1, intAttr(node, "level", 1)) : 0;
    }

    public enum Align { LEFT, CENTER, RIGHT, JUSTIFY }

    public sealed interface Block permits Heading, Para, ListBlock, Table, Attachment {
    }

    /** 글 조각. lineBreak 면 글 없이 줄을 바꾼다 */
    public record Run(String text, boolean bold, boolean italic, boolean underline, boolean lineBreak) {
        static Run lineBreakRun() {
            return new Run("", false, false, false, true);
        }
    }

    /** level 1 장 제목, 2 절 제목, 3 이상 블록 안 제목 */
    public record Heading(int level, List<Run> runs) implements Block {
    }

    public record Para(List<Run> runs, Align align) implements Block {
    }

    /** 항목마다 블록 목록(문단, 안쪽 목록) */
    public record ListBlock(boolean ordered, int start, List<List<Block>> items) implements Block {
    }

    public record Table(List<Row> rows) implements Block {
        /** 칸 합침을 셈한 열 수 */
        public int columns() {
            int columns = 0;
            for (Row row : rows) {
                columns = Math.max(columns, row.cells().stream().mapToInt(Cell::colspan).sum());
            }
            return Math.max(columns, 1);
        }
    }

    public record Row(List<Cell> cells) {
        /** 칸이 모두 머리 칸이면 머리 줄 */
        public boolean header() {
            return !cells.isEmpty() && cells.stream().allMatch(Cell::header);
        }
    }

    public record Cell(boolean header, int colspan, int rowspan, List<Block> blocks) {
    }

    /** 고객 서류 붙임. documentId 가 null 이면 붙일 서류를 가리키지 못한 노드다 */
    public record Attachment(UUID documentId, String fileName, int pageFrom, int pageTo) implements Block {
    }

    /** 맨 위 노드를 차례로 해석한다. TipTap 꼴이 아닌 옛 내용은 JSON 글 그대로 문단 하나로 둔다 */
    public static List<Block> parse(Map<String, Object> json) {
        List<Block> blocks = new ArrayList<>();
        if (json == null) {
            return blocks;
        }
        if (!(json.get("content") instanceof List<?> nodes)) {
            blocks.add(new Para(List.of(plain(json.toString())), Align.LEFT));
            return blocks;
        }
        for (Object node : nodes) {
            if (node instanceof Map<?, ?> m) {
                addBlock(blocks, m);
            }
        }
        return blocks;
    }

    private static void addBlock(List<Block> out, Map<?, ?> node) {
        Object type = node.get("type");
        if (type == null) {
            return;
        }
        switch (type.toString()) {
            case "heading" -> out.add(new Heading(headingLevel(node), runs(node)));
            case "paragraph" -> out.add(new Para(runs(node), align(node)));
            case "codeBlock" -> out.add(new Para(runs(node), Align.LEFT));
            case "bulletList" -> out.add(list(node, false));
            case "orderedList" -> out.add(list(node, true));
            case "table" -> out.add(table(node));
            case EVIDENCE_PAGES -> {
                Attachment attachment = attachment(node);
                if (attachment != null) {
                    out.add(attachment);
                }
            }
            case "blockquote", "doc" -> children(node).forEach(c -> addBlock(out, c));
            case "horizontalRule" -> {
                // 제출 파일에 가로줄은 그리지 않는다
            }
            default -> {
                List<Run> runs = runs(node);
                if (!runs.isEmpty()) {
                    out.add(new Para(runs, Align.LEFT));
                }
            }
        }
    }

    private static ListBlock list(Map<?, ?> node, boolean ordered) {
        List<List<Block>> items = new ArrayList<>();
        for (Map<?, ?> item : children(node)) {
            List<Block> blocks = new ArrayList<>();
            children(item).forEach(c -> addBlock(blocks, c));
            items.add(blocks);
        }
        return new ListBlock(ordered, Math.max(1, intAttr(node, "start", 1)), items);
    }

    private static Table table(Map<?, ?> node) {
        List<Row> rows = new ArrayList<>();
        for (Map<?, ?> row : children(node)) {
            List<Cell> cells = new ArrayList<>();
            for (Map<?, ?> cell : children(row)) {
                List<Block> blocks = new ArrayList<>();
                children(cell).forEach(c -> addBlock(blocks, c));
                cells.add(new Cell("tableHeader".equals(cell.get("type")),
                        Math.max(1, intAttr(cell, "colspan", 1)), Math.max(1, intAttr(cell, "rowspan", 1)), blocks));
            }
            rows.add(new Row(cells));
        }
        return new Table(rows);
    }

    /** 속성이 없는 붙임 노드는 가리키는 것이 없어 건너뛴다 */
    private static Attachment attachment(Map<?, ?> node) {
        if (!(node.get("attrs") instanceof Map<?, ?> attrs)) {
            return null;
        }
        Integer from = number(attrs.get("pageFrom"));
        Integer to = number(attrs.get("pageTo"));
        UUID documentId;
        try {
            documentId = UUID.fromString(String.valueOf(attrs.get("clientDocumentId")));
        } catch (IllegalArgumentException e) {
            documentId = null;
        }
        String fileName = attrs.get("fileName") == null ? "" : attrs.get("fileName").toString();
        if (from == null || to == null) {
            documentId = null;
        }
        return new Attachment(documentId, fileName, from == null ? 0 : from, to == null ? 0 : to);
    }

    /** 노드 안의 글 조각을 표시(굵게, 기울임, 밑줄)와 함께 모은다 */
    static List<Run> runs(Map<?, ?> node) {
        List<Run> out = new ArrayList<>();
        collectRuns(node, out);
        return out;
    }

    private static void collectRuns(Map<?, ?> node, List<Run> out) {
        Object type = node.get("type");
        if ("text".equals(type)) {
            Object text = node.get("text");
            if (text == null || text.toString().isEmpty()) {
                return;
            }
            boolean bold = false;
            boolean italic = false;
            boolean underline = false;
            if (node.get("marks") instanceof List<?> marks) {
                for (Object mark : marks) {
                    if (mark instanceof Map<?, ?> m && m.get("type") != null) {
                        switch (m.get("type").toString()) {
                            case "bold", "strong" -> bold = true;
                            case "italic", "em" -> italic = true;
                            case "underline" -> underline = true;
                            default -> {
                                // 그 밖의 표시(링크, 형광)는 글만 살린다
                            }
                        }
                    }
                }
            }
            out.add(new Run(text.toString(), bold, italic, underline, false));
            return;
        }
        if ("hardBreak".equals(type)) {
            out.add(Run.lineBreakRun());
            return;
        }
        for (Map<?, ?> child : children(node)) {
            collectRuns(child, out);
        }
    }

    private static Align align(Map<?, ?> node) {
        Object align = node.get("attrs") instanceof Map<?, ?> attrs ? attrs.get("textAlign") : null;
        if (align == null) {
            return Align.LEFT;
        }
        return switch (align.toString()) {
            case "center" -> Align.CENTER;
            case "right" -> Align.RIGHT;
            case "justify" -> Align.JUSTIFY;
            default -> Align.LEFT;
        };
    }

    private static List<Map<?, ?>> children(Map<?, ?> node) {
        List<Map<?, ?>> out = new ArrayList<>();
        if (node.get("content") instanceof List<?> list) {
            for (Object child : list) {
                if (child instanceof Map<?, ?> m) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    private static int intAttr(Map<?, ?> node, String name, int fallback) {
        Integer value = node.get("attrs") instanceof Map<?, ?> attrs ? number(attrs.get(name)) : null;
        return value == null ? fallback : value;
    }

    static Integer number(Object raw) {
        if (raw instanceof Number n) {
            return n.intValue();
        }
        try {
            return raw == null ? null : Integer.parseInt(raw.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Run plain(String text) {
        return new Run(text, false, false, false, false);
    }

    /** 이 블록 목록이 담은 붙임(표와 목록 안까지) */
    public static List<Attachment> attachments(List<Block> blocks) {
        List<Attachment> out = new ArrayList<>();
        for (Block block : blocks) {
            if (block instanceof Attachment a) {
                out.add(a);
            } else if (block instanceof ListBlock l) {
                l.items().forEach(item -> out.addAll(attachments(item)));
            } else if (block instanceof Table t) {
                t.rows().forEach(r -> r.cells().forEach(c -> out.addAll(attachments(c.blocks()))));
            }
        }
        return out;
    }

    /** 목차 쪽에 적는 제목은 맨 위의 장 제목(1)과 절 제목(2)이다. 블록 안 제목은 적지 않는다 (CR-210 11차) */
    public static boolean outlined(Block block) {
        return block instanceof Heading h && h.level() < BLOCK_HEADING_LEVEL;
    }

    /** 제목 한 줄의 글. 제목 안 줄 바꿈은 띄어쓰기로 둔다 */
    public static String text(Heading heading) {
        StringBuilder sb = new StringBuilder();
        for (Run run : heading.runs()) {
            sb.append(run.lineBreak() ? " " : run.text());
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    /** blocks 의 chapter 자리 장 제목 뒤부터 다음 장 제목 앞까지의 절 제목. 간지에 적는다 */
    public static List<String> sectionsOf(List<Block> blocks, int chapter) {
        List<String> out = new ArrayList<>();
        for (int i = chapter + 1; i < blocks.size(); i++) {
            if (blocks.get(i) instanceof Heading h) {
                if (h.level() == 1) break;
                if (h.level() == 2) out.add(text(h));
            }
        }
        return out;
    }
}
