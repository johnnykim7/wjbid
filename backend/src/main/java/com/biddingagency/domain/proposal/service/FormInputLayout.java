package com.biddingagency.domain.proposal.service;

import com.biddingagency.common.ContentHash;
import com.biddingagency.domain.bid.entity.BidFormInput;
import com.biddingagency.domain.proposal.entity.FormInputType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 정부 양식 원문에서 고객이 정할 칸의 종류와 값이 들어갈 자리를 정한다 (CR-229, BIZ-177).
 * 칸의 종류는 저장하지 않고 양식 원문과 양식 채움에서 그때그때 정한다. 답을 찾는 열쇠는 AI 가 적은 글이 아니라
 * 원문 쪽 안의 자리라, AI 가 절을 다시 쓰며 같은 칸을 다른 길이의 글로 가리켜도 답이 이어진다.
 */
final class FormInputLayout {

    static final String CHOSEN = "[X]";

    /** 대괄호나 둥근 괄호 안이 비었거나 밑줄뿐인 상자. "()" 는 글에도 나와 상자로 보지 않는다 */
    private static final Pattern BOX = Pattern.compile(
            "(?U)\\[[\\s_]*\\]|\\(\\s*_{2,}\\s*\\)|\\([ \\u00A0]{1,5}\\)|☐|□");
    private static final Pattern YES_NO = Pattern.compile(
            "(?U)(?<![A-Za-z])(Yes)(?![A-Za-z])(?:\\s*(_{3,}))?\\s*(?<![A-Za-z])(No)(?![A-Za-z])(?:\\s*(_{3,}))?");
    /** AI 가 적은 이유가 서명이나 서명 날짜로 시작하면 양식 글에 서명 낱말이 없어도 서명 자리다 (SF 30 의 15B) */
    private static final Pattern SIGNATURE_REASON = Pattern.compile(
            "(?i)^(the\\s+)?(\\w+['’]s\\s+)?(signature|signing date|date of signing)\\b");
    /** 쪽 나눔 뒤에 붙는 공고번호와 쪽 번호 줄 */
    private static final Pattern PAGE_HEADER = Pattern.compile(
            "\\f(?:[^\\n\\f]*\\n){0,4}?[^\\n\\f]*\\bPage\\s+\\d+\\s+of\\s+\\d+[^\\n\\f]*");
    private static final Pattern NEW_PARAGRAPH = Pattern.compile("(?U)[\\n\\f]\\s*\\(?\\w{1,3}[.)]\\s");
    /** 밑줄과 통화 기호뿐인 줄. 원화 기호는 글꼴에 따라 w 로 뽑힌다 */
    private static final Pattern BLANKS_ONLY = Pattern.compile("(?U)[\\s_₩$w.,]*");
    private static final Pattern WORD = Pattern.compile("[A-Za-z]{3,}");
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0B\\x0E-\\x1F\\u00A0]");
    private static final Pattern LABEL_END = Pattern.compile(
            "[,;.](?=\\s|$)|[:\\[]|_{2,}|\\n\\s*\\n|[\\n\\f]\\s*\\(?\\w{1,3}[.)]\\s");
    private static final Pattern LABEL_TAIL = Pattern.compile("[\\s,;.:\\u2014-]+(?:or|and)?[\\s,;.:\\u2014-]*$");

    private static final int CHOICE_DISTANCE = 200;
    private static final int BOX_GAP = 60;
    private static final int YES_NO_DISTANCE = 120;
    private static final int BLANK_LINES = 6;
    private static final int LABEL_LENGTH = 80;
    private static final int TABLE_HEAD_LINES = 5;
    private static final int EXCERPT_BEFORE = 600;

    private FormInputLayout() {
    }

    /** 보기나 빈칸 하나의 자리. 시작과 끝이 같으면 그 자리에 끼워 넣는다 */
    record Slot(int start, int end, String label) {

        private boolean overlaps(int from, int to) {
            return start < to && from < end;
        }

        private int length() {
            return end - start;
        }
    }

    record Field(String key, FormInputType type, int page, String anchor, String reason, String labelKo,
                 int anchorStart, int anchorEnd, List<Slot> slots) {

        /** 종류나 수가 달라진 답은 다른 칸의 답이라 쓰지 않는다 */
        boolean accepts(BidFormInput answer) {
            return answer != null && answer.getInputType() == type && answer.getSlotCount() == slots.size();
        }

        boolean answerable() {
            return type != FormInputType.SIGNATURE;
        }
    }

    /** 양식 채움 한 줄의 자리. 고객이 정할 칸이 아니면 값이 들어간 자리를 다른 칸이 쓰지 못하게 한다 */
    record Mark(String anchor, int start, int end, boolean client, String reason, String labelKo,
                int filledStart, int filledEnd) {
    }

    /** 본문을 만들 때 양식 원문의 start ~ end 를 바꿔 넣을 글 */
    record Edit(int start, int end, String text) {
    }

    /** 화면에 보일 양식 원문 조각. slot 은 몇 번째 보기나 빈칸의 자리인지이고 그 밖의 글은 null */
    record Excerpt(String text, Integer slot) {
    }

    static List<Field> fields(String text, String sourceFile, int pageFrom, List<Mark> marks) {
        List<Mark> sorted = marks.stream().sorted(Comparator.comparingInt(Mark::start)).toList();
        List<Slot> boxes = open(find(BOX, text, 0, text.length()), sorted);
        List<Field> fields = new ArrayList<>();
        int used = 0;
        for (int i = 0; i < sorted.size(); i++) {
            Mark mark = sorted.get(i);
            if (!mark.client()) {
                used = Math.max(used, Math.max(mark.end(), mark.filledEnd()));
                continue;
            }
            Field field = field(text, sourceFile, pageFrom, mark, boxes, used, limit(text, sorted, i, boxes), sorted);
            fields.add(field);
            used = Math.max(used, mark.end());
            if (!field.slots().isEmpty()) {
                used = Math.max(used, field.slots().get(field.slots().size() - 1).end());
            }
        }
        return fields;
    }

    /** 다음 채움이 시작하는 자리. 다음 채움이 앞에 있는 상자를 쓰면 그 첫 상자까지다 */
    private static int limit(String text, List<Mark> sorted, int i, List<Slot> boxes) {
        Mark mark = sorted.get(i);
        if (i + 1 == sorted.size()) {
            return text.length();
        }
        Mark next = sorted.get(i + 1);
        int limit = next.start();
        if (next.client()) {
            List<Slot> before = boxesBefore(text, boxes, next, mark.end());
            if (!before.isEmpty()) {
                limit = before.get(0).start();
            }
        }
        return Math.max(limit, mark.end());
    }

    private static Field field(String text, String sourceFile, int pageFrom, Mark mark, List<Slot> boxes,
                               int used, int limit, List<Mark> marks) {
        FormInputType type;
        List<Slot> slots;
        if (FormText.signaturePlace(text, mark.start(), mark.end())
                || (mark.reason() != null && SIGNATURE_REASON.matcher(mark.reason()).find())) {
            type = FormInputType.SIGNATURE;
            slots = List.of();
        } else {
            type = FormInputType.CHOICE;
            slots = choices(text, boxes, mark, used, limit);
            if (slots.isEmpty()) {
                type = FormInputType.BLANKS;
                slots = blanks(text, mark, limit, marks);
            }
            if (slots.isEmpty()) {
                type = FormInputType.AFTER;
                slots = List.of(new Slot(mark.end(), mark.end(), ""));
            }
        }
        int at = slots.isEmpty() ? mark.start() : slots.get(0).start();
        int pageStart = text.lastIndexOf('\f', at - 1) + 1;
        int page = pageFrom + (int) text.substring(0, pageStart).chars().filter(c -> c == '\f').count();
        long ahead = text.substring(pageStart, at).chars().filter(c -> !blank((char) c)).count();
        String key = ContentHash.of((sourceFile + "\n" + page + "\n" + ahead).getBytes(StandardCharsets.UTF_8));
        return new Field(key, type, page, mark.anchor(), mark.reason(), mark.labelKo(), mark.start(), mark.end(), slots);
    }

    // ─── 선택 ────────────────────────────────────────────────────────

    private static List<Slot> choices(String text, List<Slot> boxes, Mark mark, int used, int limit) {
        List<Slot> found = boxesBefore(text, boxes, mark, used);
        if (found.isEmpty()) {
            found = boxesAfter(text, boxes, mark, limit);
        }
        return found.isEmpty() ? yesNo(text, mark, limit) : labeled(text, found);
    }

    /** 채울 자리 바로 앞에 붙은 상자와 거기서 앞으로 이어진 상자 */
    private static List<Slot> boxesBefore(String text, List<Slot> boxes, Mark mark, int from) {
        List<Slot> run = new ArrayList<>();
        for (int i = boxes.size() - 1; i >= 0; i--) {
            Slot box = boxes.get(i);
            if (box.end() > mark.start()) continue;
            if (box.start() < from) break;
            boolean joined = run.isEmpty()
                    ? blank(text, box.end(), mark.start())
                    : joined(text, box.end(), run.get(0).start());
            if (!joined) break;
            run.add(0, box);
        }
        return run;
    }

    /** 채울 자리에서 이어진 상자 둘 이상, 또는 채울 자리 바로 뒤의 상자 하나 */
    private static List<Slot> boxesAfter(String text, List<Slot> boxes, Mark mark, int limit) {
        List<Slot> run = new ArrayList<>();
        for (Slot box : boxes) {
            if (box.start() < mark.start()) continue;
            if (box.start() >= limit) break;
            boolean joined = run.isEmpty()
                    ? box.start() - mark.start() < CHOICE_DISTANCE || blank(text, mark.end(), box.start())
                    : joined(text, run.get(run.size() - 1).end(), box.start());
            if (!joined) break;
            run.add(box);
        }
        boolean aloneAndApart = run.size() == 1 && !blank(text, mark.end(), run.get(0).start());
        return aloneAndApart ? List.of() : run;
    }

    private static List<Slot> yesNo(String text, Mark mark, int limit) {
        Matcher m = YES_NO.matcher(text);
        m.useTransparentBounds(true);
        m.region(mark.start(), Math.min(mark.end() + YES_NO_DISTANCE, limit));
        if (!m.find() || !blank(text, mark.end(), m.start())) {
            return List.of();
        }
        return List.of(wordSlot(m, 1, 2), wordSlot(m, 3, 4));
    }

    /** 밑줄이 글로 뽑히지 않았으면 낱말 앞에 끼워 넣는다 */
    private static Slot wordSlot(Matcher m, int word, int line) {
        return m.group(line) == null
                ? new Slot(m.start(word), m.start(word), m.group(word))
                : new Slot(m.start(line), m.end(line), m.group(word));
    }

    private static boolean joined(String text, int from, int to) {
        String gap = PAGE_HEADER.matcher(text.substring(from, to)).replaceAll("\n");
        return strip(gap).length() <= BOX_GAP && !NEW_PARAGRAPH.matcher(gap).find();
    }

    private static List<Slot> labeled(String text, List<Slot> run) {
        List<Slot> out = new ArrayList<>();
        for (int i = 0; i < run.size(); i++) {
            Slot box = run.get(i);
            boolean last = i + 1 == run.size();
            int to = last ? Math.min(text.length(), box.end() + CHOICE_DISTANCE) : run.get(i + 1).start();
            out.add(new Slot(box.start(), box.end(), choiceLabel(text.substring(box.end(), to), last)));
        }
        return out;
    }

    /** 상자 뒤의 보기 글. 마지막 보기는 뒤에 끝을 알리는 상자가 없어 첫 구절까지만 쓴다 */
    private static String choiceLabel(String after, boolean last) {
        String raw = CONTROL.matcher(PAGE_HEADER.matcher(after).replaceAll("\n")).replaceAll(" ").stripLeading();
        Matcher end = LABEL_END.matcher(raw);
        if (last && end.find() && end.start() > 0) {
            raw = raw.substring(0, end.start());
        }
        String label = LABEL_TAIL.matcher(oneLine(raw)).replaceAll("");
        if (label.length() <= LABEL_LENGTH) {
            return label;
        }
        int space = label.lastIndexOf(' ', LABEL_LENGTH);
        return label.substring(0, space > 0 ? space : LABEL_LENGTH) + " ...";
    }

    // ─── 빈칸 ────────────────────────────────────────────────────────

    private static List<Slot> blanks(String text, Mark mark, int limit, List<Mark> marks) {
        int to = mark.end();
        for (int i = 0; i < BLANK_LINES; i++) {
            to = FormText.lineEnd(text, Math.min(to + 1, text.length()));
        }
        List<Slot> near = open(find(FormText.BLANK, text, mark.end(), Math.min(to, limit)), marks);
        if (near.isEmpty()) {
            return List.of();
        }
        int first = near.get(0).start();
        int lineStart = FormText.lineStart(text, first);
        // 다른 줄의 밑줄 앞에 글이 있으면 그 줄의 항목이 쓰는 빈칸이다
        if (lineStart > mark.end() && !blanksOnly(text, lineStart, first)) {
            return List.of();
        }
        int lineEnd = Math.min(FormText.lineEnd(text, first), limit);
        List<Slot> line = open(find(FormText.BLANK, text, first, lineEnd), marks);
        if (line.size() == 1 && signatureLine(text, line.get(0).end(), lineEnd)) {
            return List.of();
        }
        List<Slot> out = new ArrayList<>();
        int before = lineStart;
        for (Slot slot : line) {
            String label = line.size() == 1 ? "" : oneLine(text.substring(before, slot.start()));
            out.add(new Slot(slot.start(), slot.end(), WORD.matcher(label).find() ? label : ""));
            before = slot.end();
        }
        out.addAll(wrapped(text, line, lineEnd, limit, marks));
        return out;
    }

    /** 밑줄 뒤나 바로 아랫줄에 서명 낱말이 있으면 서명란의 밑줄이다. 아랫줄에 제 밑줄이 있으면 그 줄은 따로 있는 항목이다 */
    private static boolean signatureLine(String text, int blankEnd, int lineEnd) {
        if (FormText.SIGNATURE.matcher(text.substring(blankEnd, lineEnd)).find()) {
            return true;
        }
        int at = lineEnd;
        while (at < text.length() && blank(text.charAt(at))) at++;
        String below = text.substring(at, FormText.lineEnd(text, at));
        return FormText.SIGNATURE.matcher(below).find() && !FormText.BLANK.matcher(below).find();
    }

    /** 표 줄의 마지막 밑줄이 다음 줄로 넘어간 것. 첫 줄의 밑줄보다 길면 다음 항목의 빈칸이다 */
    private static List<Slot> wrapped(String text, List<Slot> line, int lineEnd, int limit, List<Mark> marks) {
        if (line.size() < 2 || lineEnd >= limit) {
            return List.of();
        }
        int nextEnd = Math.min(FormText.lineEnd(text, lineEnd + 1), limit);
        List<Slot> next = open(find(FormText.BLANK, text, lineEnd, nextEnd), marks);
        int longest = line.stream().mapToInt(Slot::length).max().orElse(0);
        boolean continued = !next.isEmpty() && next.size() < line.size()
                && blanksOnly(text, lineEnd, nextEnd)
                && next.stream().allMatch(slot -> slot.length() <= longest);
        return continued ? next : List.of();
    }

    private static boolean blanksOnly(String text, int from, int to) {
        return BLANKS_ONLY.matcher(text.substring(from, to)).matches();
    }

    // ─── 본문 ────────────────────────────────────────────────────────

    /** 답이 있으면 답을, 없으면 자리표시를 넣을 자리. 서명과 비워 둔 칸은 양식 원문 그대로다 */
    static List<Edit> edits(Field field, BidFormInput answer, String placeholder) {
        if (!field.answerable()) {
            return List.of();
        }
        List<Slot> slots = field.slots();
        Slot first = slots.get(0);
        if (!field.accepts(answer)) {
            return switch (field.type()) {
                case CHOICE -> List.of(new Edit(first.start(), first.start(), placeholder + " "));
                case AFTER -> List.of(new Edit(first.start(), first.end(), " " + placeholder));
                default -> List.of(new Edit(first.start(), first.end(), placeholder));
            };
        }
        if (answer.isLeftBlank()) {
            return List.of();
        }
        if (field.type() == FormInputType.CHOICE) {
            Slot chosen = slots.get(answer.getChoiceIndex());
            return List.of(new Edit(chosen.start(), chosen.end(), chosen.length() == 0 ? CHOSEN + " " : CHOSEN));
        }
        List<Edit> edits = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) {
            String value = answer.getValuesJson().get(i);
            if (!value.isBlank()) {
                String shown = field.type() == FormInputType.AFTER ? " " + value : value;
                edits.add(new Edit(slots.get(i).start(), slots.get(i).end(), shown));
            }
        }
        return edits;
    }

    /** 답하지 않은 칸 수. 서명 자리는 세지 않는다 */
    static int unanswered(List<Field> fields, Map<String, BidFormInput> answers) {
        return (int) fields.stream().filter(Field::answerable).filter(f -> !f.accepts(answers.get(f.key()))).count();
    }

    // ─── 화면에 보일 양식 원문 ───────────────────────────────────────

    static List<Excerpt> excerpt(String text, Field field) {
        List<Slot> slots = field.slots();
        int head = slots.isEmpty() ? field.anchorStart() : Math.min(field.anchorStart(), slots.get(0).start());
        int tail = slots.isEmpty() ? field.anchorEnd() : Math.max(field.anchorEnd(), slots.get(slots.size() - 1).end());
        int from = FormText.lineStart(text, head);
        if (slots.size() > 1 && field.type() == FormInputType.BLANKS && from == FormText.lineStart(text, slots.get(0).start())) {
            from = tableHead(text, from);
        }
        from = Math.max(from, FormText.lineStart(text, Math.max(0, tail - EXCERPT_BEFORE)));
        int to = FormText.lineEnd(text, tail);
        if (field.type() == FormInputType.CHOICE) {
            to = sentenceEnd(text, to);
        }
        List<Excerpt> out = new ArrayList<>();
        int cursor = from;
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            if (slot.start() < cursor) continue;
            plain(out, text.substring(cursor, slot.start()));
            out.add(new Excerpt(shown(text.substring(slot.start(), slot.end())), i));
            cursor = slot.end();
        }
        plain(out, text.substring(cursor, Math.max(cursor, to)).stripTrailing());
        return out;
    }

    /** 표의 한 줄만 보이면 어느 칸인지 알 수 없어 같은 쪽의 윗줄을 함께 싣는다. 쪽 머리글은 싣지 않는다 */
    private static int tableHead(String text, int from) {
        int top = text.lastIndexOf('\f', from - 1);
        Matcher header = PAGE_HEADER.matcher(text);
        if (top >= 0 && header.region(top, text.length()).lookingAt()) {
            top = header.end();
        }
        for (int i = 0; i < TABLE_HEAD_LINES && from - 1 > top; i++) {
            from = FormText.lineStart(text, from - 1);
        }
        return from;
    }

    /** 보기 글이 줄에서 끊기면 문장이 끝날 때까지 두 줄을 더 싣는다 */
    private static int sentenceEnd(String text, int to) {
        for (int i = 0; i < 2 && to < text.length() && text.charAt(to) == '\n'; i++) {
            String line = strip(text.substring(FormText.lineStart(text, to), to));
            if (line.isEmpty() || ".;:".indexOf(line.charAt(line.length() - 1)) >= 0) break;
            to = FormText.lineEnd(text, to + 1);
        }
        return to;
    }

    private static void plain(List<Excerpt> out, String text) {
        if (!text.isEmpty()) {
            out.add(new Excerpt(shown(text), null));
        }
    }

    private static String shown(String text) {
        return CONTROL.matcher(text).replaceAll(" ").replace('\f', '\n');
    }

    // ─── 유틸 ────────────────────────────────────────────────────────

    private static List<Slot> find(Pattern pattern, String text, int from, int to) {
        List<Slot> out = new ArrayList<>();
        if (to <= from) {
            return out;
        }
        Matcher m = pattern.matcher(text);
        m.region(from, to);
        while (m.find()) {
            out.add(new Slot(m.start(), m.end(), ""));
        }
        return out;
    }

    /** AI 가 값을 넣은 자리를 뺀 것 */
    private static List<Slot> open(List<Slot> slots, List<Mark> marks) {
        return slots.stream()
                .filter(s -> marks.stream().noneMatch(m -> !m.client() && s.overlaps(m.filledStart(), m.filledEnd())))
                .toList();
    }

    private static String oneLine(String text) {
        return strip(FormText.SPACES.matcher(CONTROL.matcher(text).replaceAll(" ")).replaceAll(" "));
    }

    private static String strip(String text) {
        return CONTROL.matcher(text).replaceAll(" ").strip();
    }

    private static boolean blank(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (!blank(text.charAt(i))) return false;
        }
        return true;
    }

    private static boolean blank(char c) {
        return Character.isWhitespace(c) || c == '\u00A0';
    }
}
