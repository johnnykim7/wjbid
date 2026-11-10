package com.biddingagency.domain.planning.service;

import com.biddingagency.domain.planning.entity.AnswerForm;
import com.biddingagency.domain.planning.entity.GraphicType;

import java.util.*;

/**
 * 섹션 기획서 저장 검사 (CR-172, BIZ-127, BIZ-128).
 * 어긋난 곳마다 경로(예: checklist[1].reason)와 사유를 돌려준다. 비어 있으면 저장할 수 있다.
 * 기획 중인 지금 회차의 문서인지는 서비스가 본다.
 */
public final class SectionPlanValidator {

    private SectionPlanValidator() {
    }

    /**
     * @param plan              워크플로우가 보낸 섹션 기획서
     * @param requirementRefs   그 절의 대응 REQ ID
     * @param defaults          대응 REQ ID 별 답의 형태 기본값. 매트릭스에 없는 번호는 들지 않는다
     * @param sourceReadingIds  그 절의 근거 서류 readingId
     * @param pages             목차 전략표의 배분 페이지. 목차 전략표가 없으면 null
     */
    public static List<String> validate(Map<String, Object> plan, List<String> requirementRefs,
                                        Map<String, AnswerForm> defaults, List<String> sourceReadingIds,
                                        Integer pages) {
        List<String> reasons = new ArrayList<>();
        if (plan == null || plan.isEmpty()) {
            reasons.add("plan: 섹션 기획서가 비어 있습니다");
            return reasons;
        }
        checklist(plan.get("checklist"), requirementRefs, defaults, reasons);
        topic(plan.get("topic"), reasons);
        graphic(plan.get("graphic"), reasons);
        mockup(plan.get("mockup"), pages, reasons);
        readings(plan.get("execution"), sourceReadingIds, reasons);
        return reasons;
    }

    private static void checklist(Object raw, List<String> requirementRefs, Map<String, AnswerForm> defaults,
                                  List<String> reasons) {
        List<Map<String, Object>> rows = maps(raw);
        Set<String> expected = new LinkedHashSet<>(requirementRefs == null ? List.of() : requirementRefs);
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            String p = "checklist[" + i + "]";
            String reqId = text(row.get("reqId"));
            if (reqId == null) {
                reasons.add(p + ".reqId: 비어 있습니다");
                continue;
            }
            if (!seen.add(reqId)) {
                reasons.add(p + ".reqId: 같은 REQ ID 가 두 번 있습니다: " + reqId);
                continue;
            }
            if (!expected.contains(reqId)) {
                reasons.add(p + ".reqId: 이 절의 대응 REQ ID 가 아닙니다: " + reqId);
                continue;
            }
            answerForm(row, p, defaults.get(reqId), reasons);
        }
        List<String> missing = expected.stream().filter(id -> !seen.contains(id)).toList();
        if (!missing.isEmpty()) {
            reasons.add("checklist: 대응 REQ ID 가 빠졌습니다: " + String.join(", ", missing));
        }
    }

    private static void answerForm(Map<String, Object> row, String p, AnswerForm defaultForm, List<String> reasons) {
        AnswerForm form = AnswerForm.parse(row.get("answerForm"));
        if (form == null) {
            reasons.add(p + ".answerForm: NARRATIVE, EVIDENCE, FORM, PRICE, NOT_ANSWERED 가운데 하나여야 합니다");
            return;
        }
        boolean hasReason = text(row.get("reason")) != null;
        if (form == AnswerForm.NOT_ANSWERED) {
            if (!hasReason) {
                reasons.add(p + ".reason: 답하지 않음은 사유가 있어야 합니다");
            }
            if (text(row.get("sourceRef")) == null) {
                reasons.add(p + ".sourceRef: 답하지 않음은 공고 원문 근거가 있어야 합니다");
            }
            return;
        }
        if (defaultForm != null && form != defaultForm && !hasReason) {
            reasons.add(p + ".reason: 기본값(" + defaultForm.name() + ")과 다르면 사유가 있어야 합니다");
        }
    }

    private static void topic(Object raw, List<String> reasons) {
        Map<String, Object> topic = map(raw);
        if (text(topic.get("sentence")) == null) {
            reasons.add("topic.sentence: 섹션 주제문이 비어 있습니다");
        }
    }

    private static void graphic(Object raw, List<String> reasons) {
        Map<String, Object> graphic = map(raw);
        GraphicType type = GraphicType.parse(graphic.get("type"));
        if (type == null) {
            reasons.add("graphic.type: AS_IS_TO_BE, VERSUS, PROCESS, TIMELINE, STRUCTURE, PARALLEL, NONE 가운데 하나여야 합니다");
            return;
        }
        if (type == GraphicType.NONE) {
            return;
        }
        if (text(graphic.get("title")) == null) {
            reasons.add("graphic.title: 그래픽 제목이 비어 있습니다");
        }
        if (text(graphic.get("caption")) == null) {
            reasons.add("graphic.caption: Action Caption 이 비어 있습니다");
        }
    }

    private static void mockup(Object raw, Integer pages, List<String> reasons) {
        int count = maps(raw).size();
        if (count < 1) {
            reasons.add("mockup: 목업은 1쪽 이상이어야 합니다");
        } else if (pages != null && count > pages) {
            reasons.add("mockup: 목업 " + count + "쪽이 배분 페이지 " + pages + "쪽을 넘습니다");
        }
    }

    private static void readings(Object raw, List<String> sourceReadingIds, List<String> reasons) {
        Object ids = map(raw).get("readingIds");
        if (!(ids instanceof List<?> list)) {
            return;
        }
        Set<String> allowed = new HashSet<>(sourceReadingIds == null ? List.of() : sourceReadingIds);
        List<String> outside = list.stream().filter(Objects::nonNull).map(Object::toString)
                .filter(id -> !allowed.contains(id)).distinct().toList();
        if (!outside.isEmpty()) {
            reasons.add("execution.readingIds: 이 절의 근거 서류가 아닙니다: " + String.join(", ", outside));
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object raw) {
        return raw instanceof Map ? (Map<String, Object>) raw : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : list) {
            rows.add(item instanceof Map ? (Map<String, Object>) item : Map.of());
        }
        return rows;
    }

    private static String text(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
