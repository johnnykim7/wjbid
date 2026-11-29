package com.biddingagency.domain.review.service;

import com.biddingagency.domain.review.entity.ReviewFindingType;

import java.util.*;

/** 리뷰 저장 도구가 받은 값 읽기. 검토관 지적 저장과 심사 판정 저장(CR-212)이 같은 읽기와 같은 거부 꼴을 쓴다 */
final class ReviewArgs {

    static final String TYPE_REASON = "type 이 CONSISTENCY, COMPLIANCE, READABILITY, PROOF, EXPRESSION 가운데 하나가 아닙니다";
    static final String CRITICAL_REASON = "critical 이 true 나 false 가 아닙니다";

    private ReviewArgs() {
    }

    static String text(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.toString().trim();
        return s.isEmpty() ? null : s;
    }

    static UUID parseUuid(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw.toString().trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static Boolean bool(Object raw) {
        if (raw instanceof Boolean b) {
            return b;
        }
        if (raw != null && ("true".equalsIgnoreCase(raw.toString()) || "false".equalsIgnoreCase(raw.toString()))) {
            return Boolean.parseBoolean(raw.toString());
        }
        return null;
    }

    static Integer integer(Object raw) {
        if (raw instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
            return n.intValue();
        }
        if (raw != null) {
            try {
                return Integer.valueOf(raw.toString().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    static <E extends Enum<E>> E enumOf(Class<E> type, Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, raw.toString().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static ReviewFindingType findingType(Object raw) {
        return enumOf(ReviewFindingType.class, raw);
    }

    static void checkText(String field, String value, int max, boolean required, List<String> reasons) {
        if (value == null) {
            if (required) {
                reasons.add(field + " 가 비었습니다");
            }
        } else if (value.length() > max) {
            reasons.add(field + " 가 " + max + "자를 넘습니다");
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> castMap(Map<?, ?> m) {
        return (Map<String, Object>) m;
    }

    static Map<String, Object> rejection(int index, List<String> reasons) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("index", index);
        r.put("reasons", reasons);
        return r;
    }

    static Map<String, Object> result(int saved, List<Map<String, Object>> rejected) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("saved", saved);
        result.put("rejected", rejected);
        return result;
    }

    /** 실행 중이 아니면 받은 것 전부를 같은 사유로 거부한다 */
    static Map<String, Object> rejectAll(int size, String reason) {
        List<Map<String, Object>> rejected = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            rejected.add(rejection(i, List.of(reason)));
        }
        return result(0, rejected);
    }
}
