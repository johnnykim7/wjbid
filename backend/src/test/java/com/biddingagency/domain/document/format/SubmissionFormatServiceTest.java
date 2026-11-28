package com.biddingagency.domain.document.format;

import com.biddingagency.domain.document.format.FormatOptions.BodyFont;
import com.biddingagency.domain.document.format.FormatOptions.PageSizeOption;
import com.biddingagency.domain.setting.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;

/**
 * TC-DOC-546 ~ 553, 555, 556: 문서 서식 검사와 기본값 (CR-173 4회차, BIZ-152, POL-046)
 * TC-DOC-629: 쪽수에서 빼는 목차 쪽과 간지 (CR-210 11차, BIZ-152)
 */
@ExtendWith(MockitoExtension.class)
class SubmissionFormatServiceTest {

    private static final String FORMAT_KEY = "제출서류-서식";
    private static final String FORMAT_TEXT = "Times New Roman 12pt, Letter (8.5x11), 1 inch margins";

    @Mock private SystemSettingService settings;

    private SubmissionFormatService service;

    @BeforeEach
    void setUp() {
        service = new SubmissionFormatService(settings);
    }

    private static List<Map<String, Object>> facts(String key, String text) {
        return List.of(Map.of("key", key, "value", text, "sourceFile", "rfp.pdf", "sourceQuote", text, "page", 3));
    }

    private SubmissionFormatService.Checked check(Map<String, Object> format, String key, String text) {
        return service.check(format, facts(key, text));
    }

    private static Map<String, Object> error(String field, Object value, String reason) {
        return Map.of("field", field, "value", value, "reason", reason);
    }

    @Test
    @DisplayName("TC-DOC-546 서식검사_사실글에있는값_저장")
    void 서식검사_사실글에있는값_저장() {
        SubmissionFormatService.Checked checked = check(Map.of("bodyFontPt", 12,
                "sources", Map.of("bodyFontPt", FORMAT_KEY)), FORMAT_KEY, FORMAT_TEXT);

        assertThat(List.of(checked.stored().get("bodyFontPt"), checked.errors())).containsExactly(12.0, List.of());
    }

    @Test
    @DisplayName("TC-DOC-547 서식검사_사실글에없는값_버리고사유")
    void 서식검사_사실글에없는값_버리고사유() {
        SubmissionFormatService.Checked checked = check(Map.of("bodyFontPt", 11,
                "sources", Map.of("bodyFontPt", FORMAT_KEY)), FORMAT_KEY, FORMAT_TEXT);

        assertThat(java.util.Arrays.asList(checked.stored().get("bodyFontPt"), checked.errors()))
                .containsExactly(null, List.of(error("bodyFontPt", 11, SubmissionFormatService.NOT_IN_FACT)));
    }

    @Test
    @DisplayName("TC-DOC-548 서식검사_없는사실이름_버림")
    void 서식검사_없는사실이름_버림() {
        SubmissionFormatService.Checked checked = check(Map.of("pageLimit", 20,
                "sources", Map.of("pageLimit", "없는 이름")), "쪽수", "Volume I shall not exceed 20 pages");

        assertThat(java.util.Arrays.asList(checked.stored().get("pageLimit"), checked.errors()))
                .containsExactly(null, List.of(error("pageLimit", 20, SubmissionFormatService.UNKNOWN_FACT)));
    }

    @Test
    @DisplayName("TC-DOC-549 서식검사_근거없는값_버림")
    void 서식검사_근거없는값_버림() {
        SubmissionFormatService.Checked checked = check(Map.of("pageLimit", 20), "쪽수",
                "Volume I shall not exceed 20 pages");

        assertThat(java.util.Arrays.asList(checked.stored().get("pageLimit"), checked.errors()))
                .containsExactly(null, List.of(error("pageLimit", 20, SubmissionFormatService.NO_SOURCE)));
    }

    @Test
    @DisplayName("TC-DOC-550 서식검사_범위밖크기_버림")
    void 서식검사_범위밖크기_버림() {
        SubmissionFormatService.Checked checked = check(Map.of("bodyFontPt", 6,
                "sources", Map.of("bodyFontPt", "글자")), "글자", "Tables may use 6pt font");

        assertThat(java.util.Arrays.asList(checked.stored().get("bodyFontPt"), checked.errors()))
                .containsExactly(null, List.of(error("bodyFontPt", 6, SubmissionFormatService.OUT_OF_RANGE)));
    }

    @Test
    @DisplayName("TC-DOC-551 서식검사_받지않는글꼴_버림")
    void 서식검사_받지않는글꼴_버림() {
        SubmissionFormatService.Checked checked = check(Map.of("bodyFont", "COURIER",
                "sources", Map.of("bodyFont", "글꼴")), "글꼴", "Courier 12pt");

        assertThat(java.util.Arrays.asList(checked.stored().get("bodyFont"), checked.errors()))
                .containsExactly(null, List.of(error("bodyFont", "COURIER", SubmissionFormatService.NOT_ALLOWED)));
    }

    @Test
    @DisplayName("TC-DOC-552 서식검사_줄간격single_1점0받음")
    void 서식검사_줄간격single_1점0받음() {
        SubmissionFormatService.Checked checked = check(Map.of("lineSpacing", 1.0,
                "sources", Map.of("lineSpacing", "줄")), "줄", "Text shall be single-spaced");

        assertThat(checked.stored().get("lineSpacing")).isEqualTo(1.0);
    }

    @Test
    @DisplayName("TC-DOC-553 서식검사_쪽수제한없이빼는것_버림")
    void 서식검사_쪽수제한없이빼는것_버림() {
        SubmissionFormatService.Checked checked = check(Map.of("pageLimitExcludes", List.of("TITLE_PAGE"),
                "sources", Map.of("pageLimitExcludes", "쪽수")), "쪽수", "Cover pages do not count");

        assertThat(List.of(checked.stored().get("pageLimitExcludes"), checked.errors())).containsExactly(List.of(),
                List.of(error("pageLimitExcludes", List.of("TITLE_PAGE"), SubmissionFormatService.NO_PAGE_LIMIT)));
    }

    @Test
    @DisplayName("TC-DOC-629 서식_쪽수에서빼는것_목차간지받음")
    void 서식_쪽수에서빼는것_목차간지받음() {
        String text = "The technical volume shall not exceed 25 pages. The table of contents and tab dividers do not count.";
        List<String> excludes = List.of("TABLE_OF_CONTENTS", "DIVIDERS");
        SubmissionFormatService.Checked limited = check(Map.of("pageLimit", 25, "pageLimitExcludes", excludes,
                "sources", Map.of("pageLimit", "쪽수", "pageLimitExcludes", "쪽수")), "쪽수", text);
        SubmissionFormatService.Checked unlimited = check(Map.of("pageLimitExcludes", excludes,
                "sources", Map.of("pageLimitExcludes", "쪽수")), "쪽수", text);

        assertThat(List.of(limited.stored().get("pageLimitExcludes"), limited.errors(),
                unlimited.stored().get("pageLimitExcludes"), unlimited.errors())).containsExactly(excludes, List.of(),
                List.of(), List.of(error("pageLimitExcludes", excludes, SubmissionFormatService.NO_PAGE_LIMIT)));
    }

    @Test
    @DisplayName("TC-DOC-555 서식기본값_빈서식_정책초기값")
    void 서식기본값_빈서식_정책초기값() {
        EffectiveFormat format = service.effective((Map<String, Object>) null);

        assertThat(java.util.Arrays.asList(format.pageSize(), format.marginTopInch(), format.marginBottomInch(),
                format.marginLeftInch(), format.marginRightInch(), format.bodyFont(), format.bodyFontPt(),
                format.lineSpacing(), format.pageLimit(), format.titlePageRequired()))
                .containsExactly(PageSizeOption.LETTER, 1.0, 1.0, 1.0, 1.0, BodyFont.TIMES_NEW_ROMAN, 12.0, 1.0, null,
                        false);
    }

    @Test
    @DisplayName("TC-DOC-556 서식기본값_정책바꿈_다음그리기반영")
    void 서식기본값_정책바꿈_다음그리기반영() {
        lenient().when(settings.findValue(SubmissionFormatService.KEY_FONT_PT)).thenReturn(Optional.of("11"));

        assertThat(service.effective((Map<String, Object>) null).bodyFontPt()).isEqualTo(11.0);
    }
}
