package com.biddingagency.domain.document.render;

import com.biddingagency.domain.document.format.EffectiveFormat;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * PDF 와 Word 가 같이 쓰는 그리는 꼴 (BIZ-153). 두 파일의 간격이 같아야 쪽수가 같다.
 * 크기는 본문 크기에 대한 비율이라 문서 서식의 본문 크기를 따라간다.
 */
public final class RenderStyle {

    private RenderStyle() {
    }

    /** 문단 뒤 간격 */
    public static final double PARAGRAPH_AFTER_RATIO = 0.5;
    /** 제목 앞과 뒤 간격 */
    public static final double HEADING_BEFORE_RATIO = 1.0;
    public static final double HEADING_AFTER_RATIO = 0.5;
    /** 목록 한 단계 들여쓰기 */
    public static final double LIST_INDENT_PT = 18;
    public static final double CELL_PADDING_PT = 3;
    public static final double TABLE_BORDER_PT = 0.5;
    /** 표 머리 줄 바탕(0 검정, 1 흰색). Word 는 같은 값을 RGB 로 적는다 */
    public static final double HEADER_GRAY = 0.85;
    /** 쪽 번호 글자는 본문보다 이만큼 작다 */
    public static final double FOOTER_FONT_STEP_PT = 2;
    /** 표지 */
    public static final double TITLE_TOP_INCH = 2.5;
    public static final double TITLE_NAME_STEP_PT = 8;
    public static final double TITLE_LINE_STEP_PT = 2;
    public static final double TITLE_GAP_RATIO = 1.0;

    public static final String BULLET = "•";
    public static final String KOREAN_FAMILY = "NanumGothic";
    private static final DateTimeFormatter TITLE_DATE = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US);

    public static double headingPt(EffectiveFormat format, int level) {
        return switch (level) {
            case 1 -> format.chapterFontPt();
            case 2 -> format.sectionFontPt();
            default -> format.bodyFontPt();
        };
    }

    public static double footerPt(EffectiveFormat format) {
        return Math.max(1, format.bodyFontPt() - FOOTER_FONT_STEP_PT);
    }

    public static String pageLabel(int page, int total) {
        return "Page " + page + " of " + total;
    }

    /** Word 파일의 붙임 자리 한 줄 */
    public static String attachmentLine(String fileName, int from, int to) {
        String pages = from == to ? "page " + from : "pages " + from + "-" + to;
        return "Attachment: " + fileName + " (" + pages + ")";
    }

    public static String titleDate(LocalDate date) {
        return TITLE_DATE.format(date);
    }

    public static String headerGrayHex() {
        String hex = String.format("%02X", (int) Math.round(HEADER_GRAY * 255));
        return hex + hex + hex;
    }
}
