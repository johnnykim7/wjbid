package com.biddingagency.domain.planning.service;

import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.planning.entity.AnswerForm;
import com.biddingagency.domain.reading.service.DocumentPagesService.PageInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TC-DOC-403 ~ 412, 415, 416: 섹션 기획서 저장 검사와 답의 형태 기본값 (CR-172, BIZ-127, BIZ-128)
 * TC-DOC-464 ~ 470: 증빙 줄의 붙일 서류와 쪽 (CR-173 2회차, BIZ-136)
 * TC-DOC-595, 596: 기획서 글이 적은 고객 서류는 execution.readingIds 에 있어야 한다 (CR-210 3차, BIZ-160)
 */
class SectionPlanValidatorTest {

    static final List<String> REFS = List.of("REQ-001", "REQ-002", "REQ-003");
    static final Map<String, AnswerForm> DEFAULTS = Map.of(
            "REQ-001", AnswerForm.NARRATIVE, "REQ-002", AnswerForm.NARRATIVE, "REQ-003", AnswerForm.EVIDENCE);
    static final List<String> READINGS = List.of("R-1", "R-2");
    static final Map<String, PageInfo> FILES = Map.of(
            "R-1", new PageInfo("R-1", UUID.randomUUID(), "registration.pdf", true, 3, null),
            "R-2", new PageInfo("R-2", UUID.randomUUID(), "plan.docx", false, null, null));
    /** 그 건의 읽음인 고객 서류. R-9 는 근거 서류가 아닌 읽은 서류 */
    static final Map<String, String> DONE = orderedMap("R-1", "registration.pdf", "R-2", "plan.docx", "R-9", "holding.pdf");

    static Map<String, String> orderedMap(String... pairs) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put(pairs[i], pairs[i + 1]);
        }
        return m;
    }

    /** 7요소를 모두 채운 기획서. 대응 REQ ID 는 REFS, 답의 형태는 기본값 그대로 */
    static Map<String, Object> fullPlan() {
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("checklist", new ArrayList<>(List.of(
                line("REQ-001", "NARRATIVE"), line("REQ-002", "NARRATIVE"), evidenceLine("REQ-003", "R-1", 2, 3))));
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

    static Map<String, Object> evidenceLine(String reqId, String readingId, int from, int to) {
        Map<String, Object> line = line(reqId, "EVIDENCE");
        line.put("evidence", new ArrayList<>(List.of(evidence(readingId, from, to))));
        return line;
    }

    static Map<String, Object> evidence(String readingId, int from, int to) {
        return new LinkedHashMap<>(Map.of("readingId", readingId, "pageFrom", from, "pageTo", to));
    }

    private static List<String> validate(Map<String, Object> plan) {
        return validate(plan, DONE);
    }

    private static List<String> validate(Map<String, Object> plan, Map<String, String> done) {
        return SectionPlanValidator.validate(plan, REFS, DEFAULTS, READINGS, done, 2, FILES);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> execution(Map<String, Object> plan) {
        return (Map<String, Object>) plan.get("execution");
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
        checklist(plan).get(2).remove("evidence");

        assertThat(validate(plan)).containsExactly("checklist[2].reason: 기본값(EVIDENCE)과 다르면 사유가 있어야 합니다");
    }

    @Test
    @DisplayName("TC-DOC-406 답의형태_기본값과다름_사유있음_통과")
    void 기본값과다름_사유있음_통과() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(2).put("answerForm", "NARRATIVE");
        checklist(plan).get(2).remove("evidence");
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
    @DisplayName("TC-DOC-412 기획서저장_읽은고객서류아님_거부")
    void 다른절근거서류_거부() {
        Map<String, Object> plan = fullPlan();
        ((Map<String, Object>) plan.get("execution")).put("readingIds", List.of("R-1", "R-OTHER"));

        assertThat(validate(plan)).containsExactly("execution.readingIds: 이 건의 읽은 고객 서류가 아닙니다: R-OTHER");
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

    @Test
    @DisplayName("TC-DOC-464 증빙지정_증빙아닌줄_사유")
    void 증빙지정_증빙아닌줄_사유() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(0).put("evidence", List.of(evidence("R-1", 1, 1)));

        assertThat(validate(plan)).containsExactly("checklist[0].evidence: 답 꼴이 EVIDENCE 인 줄만 붙일 서류를 둡니다");
    }

    @Test
    @DisplayName("TC-DOC-465 증빙지정_증빙줄evidence없음_사유")
    void 증빙지정_증빙줄evidence없음_사유() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(2).remove("evidence");

        assertThat(validate(plan)).singleElement().asString().startsWith("checklist[2].evidence: ");
    }

    @Test
    @DisplayName("TC-DOC-466 증빙지정_빈증빙reason없음_사유")
    void 증빙지정_빈증빙reason없음_사유() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(2).put("evidence", List.of());

        assertThat(validate(plan)).containsExactly("checklist[2].reason: 붙일 서류가 없으면 reason 이 있어야 합니다");
    }

    @Test
    @DisplayName("TC-DOC-467 증빙지정_근거서류아님_사유")
    void 증빙지정_근거서류아님_사유() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(2).put("evidence", List.of(evidence("R-OTHER", 1, 1)));

        assertThat(validate(plan)).containsExactly("checklist[2].evidence[0].readingId: 이 절의 근거 서류가 아닙니다: R-OTHER"
                + ". 이 건의 읽은 고객 서류면 execution.readingIds 에도 적으세요");
    }

    @Test
    @DisplayName("TC-DOC-468 증빙지정_붙일수없는꼴_사유")
    void 증빙지정_붙일수없는꼴_사유() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(2).put("evidence", List.of(evidence("R-2", 1, 1)));

        assertThat(validate(plan)).containsExactly(
                "checklist[2].evidence[0].readingId: plan.docx 은 쪽으로 붙일 수 없는 꼴입니다. PDF 와 그림만 붙입니다");
    }

    @Test
    @DisplayName("TC-DOC-469 증빙지정_쪽범위_사유")
    void 증빙지정_쪽범위_사유() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(2).put("evidence", List.of(evidence("R-1", 2, 4)));

        assertThat(validate(plan)).containsExactly(
                "checklist[2].evidence[0]: 쪽 범위가 맞지 않습니다: 2~4. registration.pdf 의 쪽수는 3쪽입니다");
    }

    @Test
    @DisplayName("TC-DOC-470 증빙지정_맞는지정_통과")
    void 증빙지정_맞는지정_통과() {
        Map<String, Object> plan = fullPlan();
        checklist(plan).get(2).put("equivalenceReason", "원문의 국세청 등록 대신 보령시 건설업 등록증으로 답한다");

        assertThat(validate(plan)).isEmpty();
    }

    // ─── 기획서 글이 적은 고객 서류 (CR-210 3차, BIZ-160) ─────────────────

    @Test
    @DisplayName("IT-10-149 3 TC-DOC-595 섹션기획_서류이름만적음_거부_이름경계")
    void 서류이름만적음_거부_이름경계() {
        Map<String, String> done = new LinkedHashMap<>(DONE);
        done.put("R-7", "raw_2_trash_holding_area.pdf");
        Map<String, Object> named = fullPlan();
        execution(named).put("materials", List.of("출처 고객 서류 raw_2_trash_holding_area.pdf에 있는 15톤 임시 보관 장소를 쓴다",
                "근거: raw_2_trash_holding_area.pdf."));
        execution(named).put("readingIds", List.of());
        Map<String, Object> inside = fullPlan();
        execution(inside).put("materials", List.of("옛 파일 old_raw_2_trash_holding_area.pdf.bak 은 쓰지 않는다"));
        execution(inside).put("readingIds", List.of());

        assertThat(List.of(validate(named, done), validate(inside, done))).containsExactly(
                List.of("고객 서류 raw_2_trash_holding_area.pdf 을 적었지만 readingId(R-7)가 execution.readingIds 에 없습니다"),
                List.of());
    }

    @Test
    @DisplayName("TC-DOC-596 섹션기획_같은이름서류둘_하나만걸어도통과")
    void 같은이름서류둘_하나만걸어도통과() {
        Map<String, String> done = new LinkedHashMap<>(DONE);
        done.put("R-4", "raw_3_past_performance_list.pdf");
        done.put("R-5", "raw_3_past_performance_list.pdf");
        Map<String, Object> linked = fullPlan();
        execution(linked).put("materials", List.of("raw_3_past_performance_list.pdf 의 실적 3건을 표로 쓴다"));
        execution(linked).put("readingIds", List.of("R-5"));
        Map<String, Object> unlinked = fullPlan();
        execution(unlinked).put("materials", List.of("raw_3_past_performance_list.pdf 의 실적 3건을 표로 쓴다"));
        execution(unlinked).put("readingIds", List.of());

        assertThat(List.of(validate(linked, done), validate(unlinked, done))).containsExactly(
                List.of(),
                List.of("고객 서류 raw_3_past_performance_list.pdf 을 적었지만 readingId(R-4, R-5)가 execution.readingIds 에 없습니다"));
    }
}
