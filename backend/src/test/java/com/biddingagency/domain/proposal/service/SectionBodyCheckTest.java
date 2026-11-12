package com.biddingagency.domain.proposal.service;

import com.biddingagency.domain.proposal.entity.BlockType;
import com.biddingagency.domain.proposal.service.ProposalService.BlockInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** TC-DOC-489 ~ 499: 절 본문 블록의 내부 표기 검사 (CR-173 3회차, BIZ-140) */
class SectionBodyCheckTest {

    private static Map<String, Object> text(String s) {
        return Map.of("type", "text", "text", s);
    }

    private static Map<String, Object> paragraph(String s) {
        return Map.of("type", "paragraph", "content", List.of(text(s)));
    }

    private static BlockInput block(Map<String, Object> node) {
        return new BlockInput(BlockType.PARAGRAPH, node, null);
    }

    private static List<String> reasonsOf(Map<String, Object> node) {
        return SectionBodyCheck.reasons(List.of(block(node)));
    }

    @Test
    @DisplayName("TC-DOC-489 본문검사_괄호안한글_통과")
    void 본문검사_괄호안한글_통과() {
        assertThat(reasonsOf(paragraph("Construction Business Registration (건설업 등록증)"))).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-490 본문검사_괄호밖한글_사유")
    void 본문검사_괄호밖한글_사유() {
        assertThat(reasonsOf(paragraph("We hold 건설업 등록증")))
                .containsExactly("블록 1: 괄호 밖 한글 \"We hold 건설업 등록증\"");
    }

    @Test
    @DisplayName("TC-DOC-491 본문검사_짝없는괄호_사유")
    void 본문검사_짝없는괄호_사유() {
        assertThat(reasonsOf(paragraph("Registration (건설업 등록증"))).singleElement().asString()
                .startsWith("블록 1: 괄호 밖 한글");
    }

    @Test
    @DisplayName("TC-DOC-492 본문검사_전각괄호_통과")
    void 본문검사_전각괄호_통과() {
        assertThat(reasonsOf(paragraph("Landscaping Service （조경용역）"))).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-493 본문검사_겹괄호_통과")
    void 본문검사_겹괄호_통과() {
        assertThat(reasonsOf(paragraph("Project ((가칭)남사고 신축공사)"))).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-494 본문검사_줄넘는괄호_사유")
    void 본문검사_줄넘는괄호_사유() {
        Map<String, Object> doc = Map.of("type", "doc", "content",
                List.of(paragraph("We attach the registration ("), paragraph("등록증)")));

        assertThat(reasonsOf(doc)).singleElement().asString().startsWith("블록 1: 괄호 밖 한글");
    }

    @Test
    @DisplayName("TC-DOC-495 본문검사_표칸한글_사유")
    void 본문검사_표칸한글_사유() {
        Map<String, Object> table = Map.of("type", "table", "content", List.of(Map.of("type", "tableRow", "content",
                List.of(Map.of("type", "tableCell", "content", List.of(paragraph("Boryeong City"))),
                        Map.of("type", "tableCell", "content", List.of(paragraph("보령시")))))));

        assertThat(reasonsOf(table)).containsExactly("블록 1: 괄호 밖 한글 \"보령시\"");
    }

    @Test
    @DisplayName("TC-DOC-496 본문검사_REQID_사유")
    void 본문검사_REQID_사유() {
        assertThat(reasonsOf(paragraph("This answers REQ-001.")))
                .containsExactly("블록 1: REQ ID \"This answers REQ-001.\"");
    }

    @Test
    @DisplayName("TC-DOC-497 본문검사_파일이름_사유")
    void 본문검사_파일이름_사유() {
        Map<String, Object> list = Map.of("type", "bulletList", "content", List.of(Map.of("type", "listItem",
                "content", List.of(paragraph("See raw_registration.pdf")))));

        assertThat(reasonsOf(list)).containsExactly("블록 1: 파일 이름 \"See raw_registration.pdf\"");
    }

    @Test
    @DisplayName("TC-DOC-498 본문검사_조항번호_통과")
    void 본문검사_조항번호_통과() {
        assertThat(reasonsOf(paragraph("FAR 52.204-24 and PWS 1.10.1.1"))).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-499 본문검사_근거칸무시")
    void 본문검사_근거칸무시() {
        BlockInput block = new BlockInput(BlockType.PARAGRAPH, paragraph("We hold the registration."),
                Map.of("fileName", "a.pdf", "reqId", "REQ-001"));

        assertThat(SectionBodyCheck.reasons(List.of(block))).isEmpty();
    }
}
