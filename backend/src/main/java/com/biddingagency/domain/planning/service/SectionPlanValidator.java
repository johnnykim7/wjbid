package com.biddingagency.domain.planning.service;

import com.biddingagency.domain.planning.entity.AnswerForm;
import com.biddingagency.domain.planning.entity.GraphicType;
import com.biddingagency.domain.reading.service.DocumentPagesService.PageInfo;

import java.util.*;

/**
 * 섹션 기획서 저장 검사 (CR-172, BIZ-127, BIZ-128). 증빙 줄의 붙일 서류와 쪽도 본다 (CR-173 2회차, BIZ-136).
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
     * @param files             증빙 줄이 가리킨 근거 서류의 붙일 수 있는지와 쪽수
     */
    public static List<String> validate(Map<String, Object> plan, List<String> requirementRefs,
                                        Map<String, AnswerForm> defaults, List<String> sourceReadingIds,
                                        Integer pages, Map<String, PageInfo> files) {
        List<String> reasons = new ArrayList<>();
        if (plan == null || plan.isEmpty()) {
            reasons.add("plan: 섹션 기획서가 비어 있습니다");
            return reasons;
        }
        checklist(plan.get("checklist"), requirementRefs, defaults, sourceReadingIds, files, reasons);
        topic(plan.get("topic"), reasons);
        graphic(plan.get("graphic"), reasons);
        mockup(plan.get("mockup"), pages, reasons);
        readings(plan.get("execution"), sourceReadingIds, reasons);
        return reasons;
    }

    private static void checklist(Object raw, List<String> requirementRefs, Map<String, AnswerForm> defaults,
                                  List<String> sourceReadingIds, Map<String, PageInfo> files, List<String> reasons) {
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
            AnswerForm form = answerForm(row, p, defaults.get(reqId), reasons);
            if (form != null) {
                evidence(row, p, form, sourceReadingIds, files, reasons);
            }
        }
        List<String> missing = expected.stream().filter(id -> !seen.contains(id)).toList();
        if (!missing.isEmpty()) {
            reasons.add("checklist: 대응 REQ ID 가 빠졌습니다: " + String.join(", ", missing));
        }
    }

    private static AnswerForm answerForm(Map<String, Object> row, String p, AnswerForm defaultForm, List<String> reasons) {
        AnswerForm form = AnswerForm.parse(row.get("answerForm"));
        if (form == null) {
            reasons.add(p + ".answerForm: NARRATIVE, EVIDENCE, FORM, PRICE, NOT_ANSWERED 가운데 하나여야 합니다");
            return null;
        }
        boolean hasReason = text(row.get("reason")) != null;
        if (form == AnswerForm.NOT_ANSWERED) {
            if (!hasReason) {
                reasons.add(p + ".reason: 답하지 않음은 사유가 있어야 합니다");
            }
            if (text(row.get("sourceRef")) == null) {
                reasons.add(p + ".sourceRef: 답하지 않음은 공고 원문 근거가 있어야 합니다");
            }
            return form;
        }
        if (defaultForm != null && form != defaultForm && !hasReason) {
            reasons.add(p + ".reason: 기본값(" + defaultForm.name() + ")과 다르면 사유가 있어야 합니다");
        }
        return form;
    }

    /** BIZ-136: 증빙 줄은 붙일 근거 서류와 쪽 범위를 두고, 붙일 서류가 없으면 빈 배열과 reason 을 둔다 */
    private static void evidence(Map<String, Object> row, String p, AnswerForm form, List<String> sourceReadingIds,
                                 Map<String, PageInfo> files, List<String> reasons) {
        Object raw = row.get("evidence");
        if (form != AnswerForm.EVIDENCE) {
            if (raw != null && !(raw instanceof List<?> empty && empty.isEmpty())) {
                reasons.add(p + ".evidence: 답 꼴이 EVIDENCE 인 줄만 붙일 서류를 둡니다");
            }
            return;
        }
        if (!(raw instanceof List<?> items)) {
            reasons.add(p + ".evidence: 답 꼴이 EVIDENCE 인 줄은 붙일 서류와 쪽([{readingId, pageFrom, pageTo}])이 있어야 합니다. "
                    + "붙일 서류가 없으면 빈 배열과 reason 을 적으세요");
            return;
        }
        if (items.isEmpty()) {
            if (text(row.get("reason")) == null) {
                reasons.add(p + ".reason: 붙일 서류가 없으면 reason 이 있어야 합니다");
            }
            return;
        }
        Set<String> allowed = new HashSet<>(sourceReadingIds == null ? List.of() : sourceReadingIds);
        Map<String, PageInfo> known = files == null ? Map.of() : files;
        for (int j = 0; j < items.size(); j++) {
            Map<String, Object> item = map(items.get(j));
            String q = p + ".evidence[" + j + "]";
            String readingId = text(item.get("readingId"));
            if (readingId == null || !allowed.contains(readingId)) {
                reasons.add(q + ".readingId: 이 절의 근거 서류가 아닙니다: " + readingId);
                continue;
            }
            PageInfo file = known.get(readingId);
            if (file == null || file.error() != null) {
                reasons.add(q + ".readingId: " + (file == null ? "서류 파일을 찾지 못했습니다: " + readingId : file.error()));
                continue;
            }
            if (!file.attachable()) {
                reasons.add(q + ".readingId: " + file.fileName() + " 은 쪽으로 붙일 수 없는 꼴입니다. PDF 와 그림만 붙입니다");
                continue;
            }
            Integer from = page(item.get("pageFrom"));
            Integer to = page(item.get("pageTo"));
            if (from == null || to == null || from < 1 || to < from || to > file.totalPages()) {
                reasons.add(q + ": 쪽 범위가 맞지 않습니다: " + item.get("pageFrom") + "~" + item.get("pageTo") + ". "
                        + file.fileName() + " 의 쪽수는 " + file.totalPages() + "쪽입니다");
            }
        }
    }

    private static Integer page(Object raw) {
        if (raw instanceof Number n && n.doubleValue() == Math.floor(n.doubleValue())) {
            return n.intValue();
        }
        if (raw instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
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
