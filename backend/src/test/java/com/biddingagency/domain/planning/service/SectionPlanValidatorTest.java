package com.biddingagency.domain.planning.service;

import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.planning.entity.AnswerForm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** TC-DOC-403 ~ 412, 415, 416: 섹션 기획서 저장 검사와 답의 형태 기본값 (CR-172, BIZ-127, BIZ-128) */
class SectionPlanValidatorTest {

    static final List<String> REFS = List.of("REQ-001", "REQ-002", "REQ-003");
    static final Map<String, AnswerForm> DEFAULTS = Map.of(
            "REQ-001", AnswerForm.NARRATIVE, "REQ-002", AnswerForm.NARRATIVE, "REQ-003", AnswerForm.EVIDENCE);
    static final List<String> READINGS = List.of("R-1", "R-2");

    /** 7요소를 모두 채운 기획서. 대응 REQ ID 는 REFS, 답의 형태는 기본값 그대로 */
    static Map<String, Object> fullPlan() {
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("checklist", new ArrayList<>(List.of(
                line("REQ-001", "NARRATIVE"), line("REQ-002", "NARRATIVE"), line("REQ-003", "EVIDENCE"))));
        plan.put("sectionStrategy", Map.of("what", "품질 관리 체계", "how", "3단계 점검"));
        plan.put("solution", Map.of("definition", "점검표", "benefit", "결함 감소", "differentiator", "현장 경험"));
        plan.put("execution", new LinkedHashMap<>(Map.of("methods", List.of("주간 점검"), "materials", List.of("점검표"),
                "readingIds", List.of("R-1"))));
        plan.put("topic", new LinkedHashMap<>(Map.of("sentence", "3단계 점검으로 결함을 줄입니다", "subHeadings", List.of("점검 절차"))));
        plan.put("graphic", new LinkedHashMap<>(Map.of("type", "PROCESS", "title", "점검 절차", "content", "1 2 3",
                "caption", "3단계 점검이 결함을 줄인다")));
        plan.put("mockup", new ArrayList<>(List.of(Map.of("page", 1, "heading", "품질 관리", "topicSentence", "주제문",
                "graphicPosition", "상단", "bodyPoints", List.of("점검")))));
        return plan;
    }

    static Map<String, Object> line(String reqId, String answerForm) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("reqId", reqId);
        line.put("original", "The offeror shall ...");
        line.put("verb", "describe");
        line.put("answerForm", answerForm);
        return line;
    }

    private static List<String> validate(Map<String, Object> plan) {
        return SectionPlanValidator.validate(plan, REFS, DEFAULTS, READINGS, 2);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> checklist(Map<String, Object> plan) {
        return (List<Map<String, Object>>) plan.get("checklist");
    }

    @Test
    @DisplayName("TC-DOC-403 기획서저장_검사통과_사유없음")
    void 검사통과() {
        assertThat(validate(fullPlan())).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-404 기획서저장_체크리스트빠짐_거부")
    void 체크리스트빠짐_거부() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).remove(2);

        assertThat(validate(plan)).containsExactly("checklist: 대응 REQ ID 가 빠졌습니다: REQ-003");
    }

    @Test
    @DisplayName("TC-DOC-405 기획서저장_체크리스트더함_거부")
    void 체크리스트더함_거부() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).add(line("REQ-009", "NARRATIVE"));

        assertThat(validate(plan)).containsExactly("checklist[3].reqId: 이 절의 대응 REQ ID 가 아닙니다: REQ-009");
    }

    @Test
    @DisplayName("TC-DOC-406 답의형태_기본값과다름_사유없음_거부")
    void 기본값과다름_사유없음_거부() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(2).put("answerForm", "NARRATIVE");

        assertThat(validate(plan)).containsExactly("checklist[2].reason: 기본값(EVIDENCE)과 다르면 사유가 있어야 합니다");
    }

    @Test
    @DisplayName("TC-DOC-406 답의형태_기본값과다름_사유있음_통과")
    void 기본값과다름_사유있음_통과() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(2).put("answerForm", "NARRATIVE");
        checklist(plan).get(2).put("reason", "자격증 사본과 함께 운영 방식을 서술해야 한다");

        assertThat(validate(plan)).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-407 답의형태_답하지않음_근거없음_거부")
    void 답하지않음_근거없음_거부() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(1).put("answerForm", "NOT_ANSWERED");
        checklist(plan).get(1).put("reason", "정부가 제공하는 항목");

        assertThat(validate(plan)).containsExactly("checklist[1].sourceRef: 답하지 않음은 공고 원문 근거가 있어야 합니다");
    }

    @Test
    @DisplayName("TC-DOC-408 기획서저장_주제문없음_거부")
    void 주제문없음_거부() {
        Map<String, Object> plan = fullPlan();
        ((Map<String, Object>) plan.get("topic")).put("sentence", " ");

        assertThat(validate(plan)).containsExactly("topic.sentence: 섹션 주제문이 비어 있습니다");
    }

    @Test
    @DisplayName("TC-DOC-409 기획서저장_그래픽유형모름_거부")
    void 그래픽유형모름_거부() {
        Map<String, Object> plan = fullPlan();
        ((Map<String, Object>) plan.get("graphic")).put("type", "CHART");

        assertThat(validate(plan)).singleElement().asString().startsWith("graphic.type:");
    }

    @Test
    @DisplayName("TC-DOC-410 기획서저장_그래픽캡션없음_거부")
    void 그래픽캡션없음_거부() {
        Map<String, Object> plan = fullPlan();
        ((Map<String, Object>) plan.get("graphic")).remove("caption");

        assertThat(validate(plan)).containsExactly("graphic.caption: Action Caption 이 비어 있습니다");
    }

    @Test
    @DisplayName("TC-DOC-411 기획서저장_목업페이지초과_거부")
    void 목업페이지초과_거부() {
        Map<String, Object> plan = fullPlan();
        List<Object> mockup = new ArrayList<>((List<?>) plan.get("mockup"));
        mockup.add(Map.of("page", 2));
        mockup.add(Map.of("page", 3));
        plan.put("mockup", mockup);

        assertThat(validate(plan)).containsExactly("mockup: 목업 3쪽이 배분 페이지 2쪽을 넘습니다");
    }

    @Test
    @DisplayName("TC-DOC-412 기획서저장_다른절근거서류_거부")
    void 다른절근거서류_거부() {
        Map<String, Object> plan = fullPlan();
        ((Map<String, Object>) plan.get("execution")).put("readingIds", List.of("R-1", "R-OTHER"));

        assertThat(validate(plan)).containsExactly("execution.readingIds: 이 절의 근거 서류가 아닙니다: R-OTHER");
    }

    @Test
    @DisplayName("TC-DOC-415 답의형태기본값_이행주체별")
    void 답의형태기본값_이행주체별() {
        assertThat(List.of(
                AnswerForm.defaultFor("CLIENT_UPLOAD", DocumentType.TECHNICAL_PROPOSAL),
                AnswerForm.defaultFor("PLATFORM_GENERATED", DocumentType.TECHNICAL_PROPOSAL),
                AnswerForm.defaultFor("SYSTEM_FORM", DocumentType.TECHNICAL_PROPOSAL)))
                .containsExactly(AnswerForm.EVIDENCE, AnswerForm.NARRATIVE, AnswerForm.FORM);
    }

    @Test
    @DisplayName("TC-DOC-416 답의형태기본값_가격요약문서줄_가격")
    void 답의형태기본값_가격요약문서줄_가격() {
        assertThat(AnswerForm.defaultFor("PLATFORM_GENERATED", DocumentType.PRICING_SUMMARY)).isEqualTo(AnswerForm.PRICE);
    }
}
