package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.proposal.service.ProposalService.BlockInput;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 절 본문 블록의 내부 표기 검사 (CR-173 3회차, BIZ-140).
 *
 * 본문은 평가자가 읽는 영문이다. 지시문만으로는 REQ ID 와 서버의 파일 이름이 본문에 샜고(11/12 상용),
 * 한글은 괄호 안 원문으로만 쓴다(BIZ-139). 그래서 저장 때 글자로 걸러 AI 가 고쳐 다시 보내게 한다.
 * 근거 칸(sourceEvidence)은 평가자가 보지 않으므로 보지 않는다.
 */
public final class SectionBodyCheck {

    static final String OUTSIDE_HANGUL = "괄호 밖 한글";
    static final String REQ_ID = "REQ ID";
    static final String FILE_NAME = "파일 이름";

    private static final Pattern HANGUL = Pattern.compile("[\\u1100-\\u11FF\\u3130-\\u318F\\uAC00-\\uD7A3]");
    private static final Pattern REQ = Pattern.compile("REQ-\\d+");
    private static final Pattern FILE = Pattern.compile(
            "[^\\s()\\[\\]{}\"'<>（）]+\\.(?:pdf|docx?|xlsx?|hwpx?|jpe?g|png|zip)(?![A-Za-z0-9])",
            Pattern.CASE_INSENSITIVE);
    private static final int AROUND = 40;

    private SectionBodyCheck() {
    }

    /** 블록마다 검사마다 처음 걸린 자리 하나를 사유로 준다. 없으면 빈 목록 */
    public static List<String> reasons(List<BlockInput> blocks) {
        List<String> reasons = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            List<String> lines = lines(blocks.get(i).contentJson());
            String label = "블록 " + (i + 1) + ": ";
            outsideHangul(lines).ifPresent(s -> reasons.add(label + OUTSIDE_HANGUL + " \"" + s + "\""));
            first(lines, REQ).ifPresent(s -> reasons.add(label + REQ_ID + " \"" + s + "\""));
            first(lines, FILE).ifPresent(s -> reasons.add(label + FILE_NAME + " \"" + s + "\""));
        }
        return reasons;
    }

    /** 걸린 검사와 걸린 글 (CR-174 최종 파일 검사) */
    public record Hit(String reason, String quote) {
    }

    /** 줄마다 검사마다 처음 걸린 자리. 최종 파일 검사가 파일 글 전부에 같은 규칙을 쓴다(BIZ-148) */
    public static List<Hit> markers(List<String> lines) {
        List<Hit> hits = new ArrayList<>();
        for (String line : lines) {
            List<String> one = List.of(line);
            outsideHangul(one).ifPresent(s -> hits.add(new Hit(OUTSIDE_HANGUL, s)));
            first(one, REQ).ifPresent(s -> hits.add(new Hit(REQ_ID, s)));
            first(one, FILE).ifPresent(s -> hits.add(new Hit(FILE_NAME, s)));
        }
        return hits;
    }

    /** 문단, 제목, 표 칸, 목록 줄마다 한 줄. 괄호 짝은 줄 안에서만 맞춘다 */
    public static List<String> lines(Map<String, Object> contentJson) {
        StringBuilder sb = new StringBuilder();
        if (contentJson != null) {
            collect(contentJson, sb);
        }
        List<String> lines = new ArrayList<>();
        for (String line : sb.toString().split("\n")) {
            if (!line.isBlank()) {
                lines.add(line);
            }
        }
        return lines;
    }

    @SuppressWarnings("unchecked")
    private static void collect(Map<String, Object> node, StringBuilder sb) {
        Object type = node.get("type");
        if ("text".equals(type)) {
            Object text = node.get("text");
            if (text != null) {
                sb.append(text);
            }
            return;
        }
        if ("hardBreak".equals(type)) {
            sb.append('\n');
            return;
        }
        if (node.get("content") instanceof List<?> children) {
            for (Object child : children) {
                if (child instanceof Map<?, ?> map) {
                    collect((Map<String, Object>) map, sb);
                }
            }
        }
        sb.append('\n');
    }

    private static Optional<String> outsideHangul(List<String> lines) {
        for (String line : lines) {
            boolean[] inside = insideParentheses(line);
            Matcher m = HANGUL.matcher(line);
            while (m.find()) {
                if (!inside[m.start()]) {
                    return Optional.of(around(line, m.start(), m.end()));
                }
            }
        }
        return Optional.empty();
    }

    /** 짝이 맞는 ( ) 와 （ ） 의 안과 괄호 자신. 짝 없는 여는 괄호 뒤는 안으로 치지 않는다 */
    static boolean[] insideParentheses(String line) {
        boolean[] inside = new boolean[line.length()];
        Deque<Integer> open = new ArrayDeque<>();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '(' || c == '（') {
                open.push(i);
            } else if ((c == ')' || c == '）') && !open.isEmpty() && matches(line.charAt(open.peek()), c)) {
                int from = open.pop();
                for (int k = from; k <= i; k++) {
                    inside[k] = true;
                }
            }
        }
        return inside;
    }

    private static boolean matches(char open, char close) {
        return (open == '(' && close == ')') || (open == '（' && close == '）');
    }

    private static Optional<String> first(List<String> lines, Pattern pattern) {
        for (String line : lines) {
            Matcher m = pattern.matcher(line);
            if (m.find()) {
                return Optional.of(around(line, m.start(), m.end()));
            }
        }
        return Optional.empty();
    }

    private static String around(String line, int start, int end) {
        return line.substring(Math.max(0, start - AROUND), Math.min(line.length(), end + AROUND));
    }
}
