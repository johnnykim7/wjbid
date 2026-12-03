package com.biddingagency.domain.proposal.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 절 본문의 CLIN 번호를 공고 가격 항목과 맞춘다 (CR-213, BIZ-167).
 *
 * 공고 안에서 PWS 와 가격 표의 번호가 갈리면 절 작성이 PWS 번호를 옮기고, 절 검증은 요구 문장을 근거로 보아 통과시켰다
 * (12/03 군산 X006AF). 그래서 검증 저장 때 서버가 글자로 맞춰 환각으로 더한다.
 * 숫자만 넷인 글자는 연도와 가릴 수 없어 보지 않는다.
 */
public final class ClinNumberCheck {

    static final String REASON = "가격 표에 없는 CLIN 번호 %s 입니다. 가격 표의 번호만 쓰고, 가격 표를 받지 않는 절은 CLIN 번호를 쓰지 않습니다";

    private static final Pattern CLIN = Pattern.compile("(?<![A-Za-z0-9])[0-9X][0-9]{3}[A-Z]{2}(?![A-Za-z0-9])");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?](?=\\s|$)");
    private static final String ANY_YEAR = "X";
    private static final int AROUND = 150;

    private ClinNumberCheck() {
    }

    public record Mismatch(String clin, String sentence) {
    }

    /** 가격 항목 clin 에 없는 본문 번호를 처음 나온 문장과 함께 번호마다 하나씩 준다. 가격 항목이 없으면 빈 목록 */
    public static List<Mismatch> mismatches(List<String> blockTexts, Map<String, Object> priceItemsJson) {
        Set<String> clins = clins(priceItemsJson);
        if (clins.isEmpty()) {
            return List.of();
        }
        Set<String> anyYearTails = new HashSet<>();
        Set<String> tails = new HashSet<>();
        for (String clin : clins) {
            if (clin.length() == 6) {
                tails.add(clin.substring(1));
                if (clin.startsWith(ANY_YEAR)) {
                    anyYearTails.add(clin.substring(1));
                }
            }
        }
        Map<String, Mismatch> found = new LinkedHashMap<>();
        for (String text : blockTexts) {
            if (text == null) {
                continue;
            }
            Matcher m = CLIN.matcher(text);
            while (m.find()) {
                String number = m.group();
                String tail = number.substring(1);
                boolean matches = clins.contains(number)
                        || anyYearTails.contains(tail)
                        || (number.startsWith(ANY_YEAR) && tails.contains(tail));
                if (!matches && !found.containsKey(number)) {
                    found.put(number, new Mismatch(number, sentence(text, m.start(), m.end())));
                }
            }
        }
        return new ArrayList<>(found.values());
    }

    public static Map<String, Object> hallucination(Mismatch mismatch) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("sentence", mismatch.sentence());
        row.put("reason", String.format(REASON, mismatch.clin()));
        return row;
    }

    private static Set<String> clins(Map<String, Object> priceItemsJson) {
        Set<String> clins = new HashSet<>();
        if (priceItemsJson != null && priceItemsJson.get("items") instanceof List<?> items) {
            for (Object item : items) {
                if (item instanceof Map<?, ?> map && map.get("clin") != null) {
                    String clin = map.get("clin").toString().replaceAll("\\s", "").toUpperCase(Locale.ROOT);
                    if (!clin.isEmpty()) {
                        clins.add(clin);
                    }
                }
            }
        }
        return clins;
    }

    /** 번호가 든 문장. 표 칸처럼 마침표가 없어 길면 번호 앞뒤만 자른다 */
    private static String sentence(String text, int start, int end) {
        int from = 0;
        int to = text.length();
        Matcher m = SENTENCE_END.matcher(text);
        while (m.find()) {
            if (m.end() <= start) {
                from = m.end();
            } else if (m.start() >= end) {
                to = m.end();
                break;
            }
        }
        if (to - from > AROUND * 2) {
            from = Math.max(from, start - AROUND);
            to = Math.min(to, end + AROUND);
        }
        return text.substring(from, to).trim();
    }
}
