package com.biddingagency.domain.document.render;

import com.biddingagency.domain.document.format.EffectiveFormat;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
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
    /** 목차 쪽. 절 줄은 목록 한 단계만큼 들여 쓰고, 줄 끝 쪽 번호까지 점선으로 잇는다 (CR-210 11차) */
    public static final String TOC_TITLE = "Table of Contents";
    public static final double TOC_LINE_AFTER_RATIO = 0.3;
    /** 간지. 표지와 같은 높이에서 장 제목을 쓰고 그 장의 절 제목과 공고 제목을 잇는다 */
    public static final double DIVIDER_SECTION_GAP_RATIO = 0.4;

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

    /**
     * 문서 PDF 에서 이미 앞에 이은 고객 서류 쪽을 가리키는 한 줄. 쪽 번호는 이 PDF 의 쪽 순서(표지 포함)라
     * "Page N of M" 의 N 과 같고, 이어지지 않으면 쉼표로 잇는다(BIZ-137)
     */
    public static String attachedEarlierLine(String fileName, int from, int to, List<Integer> placedPages) {
        List<Integer> sorted = placedPages.stream().distinct().sorted().toList();
        List<String> ranges = new ArrayList<>();
        int start = sorted.get(0);
        int prev = start;
        for (int i = 1; i <= sorted.size(); i++) {
            if (i < sorted.size() && sorted.get(i) == prev + 1) {
                prev = sorted.get(i);
                continue;
            }
            ranges.add(start == prev ? String.valueOf(start) : start + "-" + prev);
            if (i < sorted.size()) {
                start = sorted.get(i);
                prev = start;
            }
        }
        String where = (sorted.size() == 1 ? "page " : "pages ") + String.join(", ", ranges);
        return attachmentLine(fileName, from, to) + " is included on " + where + " of this document";
    }

    public static String titleDate(LocalDate date) {
        return TITLE_DATE.format(date);
    }

    public static String headerGrayHex() {
        String hex = String.format("%02X", (int) Math.round(HEADER_GRAY * 255));
        return hex + hex + hex;
    }
}
