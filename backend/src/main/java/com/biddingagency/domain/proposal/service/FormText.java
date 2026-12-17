package com.biddingagency.domain.proposal.service;

import java.util.regex.Pattern;

/** 양식 원문의 글에서 자리를 찾을 때 채움 검사(BIZ-135)와 고객 입력(BIZ-177)이 함께 쓰는 것 */
final class FormText {

    /** 밑줄 빈칸. 양식의 선 칸이 글로 뽑히면 밑줄 셋 이상이다 */
    static final Pattern BLANK = Pattern.compile("_{3,}");
    /** 서명, 서명 날짜, 서명자 자리를 알리는 낱말 */
    static final Pattern SIGNATURE = Pattern.compile("(?i)\\bsign(ed|er|ature)?\\b");
    static final Pattern HANGUL = Pattern.compile("[\\u1100-\\u11FF\\u3130-\\u318F\\uAC00-\\uD7A3]");
    static final Pattern SPACES = Pattern.compile("\\s+");

    private FormText() {
    }

    /** 줄바꿈과 공백 차이는 같은 글로 본다 */
    static Pattern anchorPattern(String anchor) {
        String[] words = SPACES.split(anchor.strip());
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            if (i > 0) regex.append("\\s+");
            regex.append(Pattern.quote(words[i]));
        }
        return Pattern.compile(regex.toString());
    }

    static int lineEnd(String text, int from) {
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\f') return i;
        }
        return text.length();
    }

    static int lineStart(String text, int at) {
        for (int i = at - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\f') return i + 1;
        }
        return 0;
    }

    /** anchor 와 같은 줄의 앞 글까지 본다. "Signature: ____ Date: ____" 의 날짜도 서명 자리다 */
    static boolean signaturePlace(String text, int anchorStart, int anchorEnd) {
        return SIGNATURE.matcher(text.substring(lineStart(text, anchorStart), anchorEnd)).find();
    }
}
