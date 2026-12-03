package com.biddingagency.domain.proposal.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 본문 CLIN 번호를 공고 가격 항목과 맞춘다 (CR-213, BIZ-167)
 */
class ClinNumberCheckTest {

    private static Map<String, Object> price(String... clins) {
        return Map.of("items", java.util.Arrays.stream(clins).map(c -> Map.of("clin", c)).toList());
    }

    @Test
    @DisplayName("TC-DOC-694 절검증저장_본문X번호뒤다섯글자같음_통과")
    void 본문X번호뒤다섯글자같음_통과() {
        assertThat(ClinNumberCheck.mismatches(List.of("Recovery work is priced under CLIN X005AA."),
                price("0005AA", "1005AA"))).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-695 절검증저장_가격항목X번호_본문숫자번호_통과")
    void 가격항목X번호_본문숫자번호_통과() {
        assertThat(ClinNumberCheck.mismatches(List.of("Option Year 1 uses CLIN 1005AA."), price("X005AA"))).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-696 절검증저장_숫자만넷_보지않음")
    void 숫자만넷_보지않음() {
        assertThat(ClinNumberCheck.mismatches(List.of("Work begins in 2025 under line 0001 of the schedule."),
                price("0001AA"))).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-699 절검증저장_같은번호두문장_환각한줄")
    void 같은번호두문장_환각한줄() {
        List<ClinNumberCheck.Mismatch> found = ClinNumberCheck.mismatches(List.of(
                "Repairs follow CLIN X006AF. The unit price for X006AF is entered in the price file."),
                price("0005AF"));

        assertThat(found).extracting(ClinNumberCheck.Mismatch::clin).containsExactly("X006AF");
        assertThat(found.get(0).sentence()).isEqualTo("Repairs follow CLIN X006AF.");
    }

    @Test
    @DisplayName("TC-DOC-702 CLIN대조_앞뒤이어진글자와가격항목표기")
    void 앞뒤이어진글자와가격항목표기() {
        assertThat(ClinNumberCheck.mismatches(List.of("Solicitation W90VN725RA020 lists X006AFZ and CLIN 0005AF."),
                price("0005 af"))).isEmpty();
    }

    @Test
    @DisplayName("CLIN대조_가격표에없는번호_사유에번호")
    void 가격표에없는번호_사유에번호() {
        List<ClinNumberCheck.Mismatch> found = ClinNumberCheck.mismatches(
                List.of("Restoration CLIN X006AF covers grass repair."), price("0005AF", "0005AG", "0005AH"));

        assertThat(ClinNumberCheck.hallucination(found.get(0))).isEqualTo(Map.of(
                "sentence", "Restoration CLIN X006AF covers grass repair.",
                "reason", "가격 표에 없는 CLIN 번호 X006AF 입니다. 가격 표의 번호만 쓰고, 가격 표를 받지 않는 절은 CLIN 번호를 쓰지 않습니다"));
    }

    @Test
    @DisplayName("CLIN대조_가격항목없음_빈목록")
    void 가격항목없음_빈목록() {
        assertThat(ClinNumberCheck.mismatches(List.of("CLIN X006AF"), Map.of("items", List.of()))).isEmpty();
        assertThat(ClinNumberCheck.mismatches(List.of("CLIN X006AF"), null)).isEmpty();
    }

    @Test
    @DisplayName("IT-10-189 붙여쓴단위_번호로봄")
    void 붙여쓴단위_번호로봄() {
        assertThat(ClinNumberCheck.mismatches(List.of("The site covers 1000SF of turf."), price("0001AA")))
                .extracting(ClinNumberCheck.Mismatch::clin).containsExactly("1000SF");
    }

    @Test
    @DisplayName("CLIN대조_표칸처럼긴글_번호앞뒤만")
    void 표칸처럼긴글_번호앞뒤만() {
        String cell = "a ".repeat(200) + "X006AF" + " b".repeat(200);

        String sentence = ClinNumberCheck.mismatches(List.of(cell), price("0005AF")).get(0).sentence();

        assertThat(sentence).contains("X006AF").hasSizeLessThanOrEqualTo(306);
    }
}
