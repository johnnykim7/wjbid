package com.biddingagency.domain.document.format;

import com.biddingagency.domain.document.format.FormatOptions.BodyFont;
import com.biddingagency.domain.document.format.FormatOptions.PageLimitExclude;
import com.biddingagency.domain.document.format.FormatOptions.PageSizeOption;

import java.util.Set;
import java.util.TreeSet;

/**
 * 그릴 때 쓰는 문서 서식 (BIZ-152, BIZ-153). 문서에 저장한 값에 빈 칸을 POL-046 기본값으로 채운 것이다.
 * PDF 와 Word 가 같은 값으로 그린다.
 *
 * @param pageLimit 쪽수 제한. 없으면 null
 */
public record EffectiveFormat(PageSizeOption pageSize,
                              double marginTopInch, double marginBottomInch, double marginLeftInch, double marginRightInch,
                              BodyFont bodyFont, double bodyFontPt, Double tableFontMinPt, double lineSpacing,
                              Integer pageLimit, Set<PageLimitExclude> pageLimitExcludes, boolean titlePageRequired) {

    public static final double POINTS_PER_INCH = 72.0;
    public static final int TWIPS_PER_INCH = 1440;
    /** 표 글자는 본문보다 이만큼 작게 쓴다. 표 글자 최소 크기보다 작아지지 않는다 */
    static final double TABLE_FONT_STEP_PT = 2.0;
    static final double CHAPTER_FONT_STEP_PT = 2.0;
    static final double SECTION_FONT_STEP_PT = 1.0;

    public EffectiveFormat {
        pageLimitExcludes = pageLimitExcludes == null ? Set.of() : Set.copyOf(pageLimitExcludes);
    }

    /** 표 글자 최소 크기가 없으면 본문 크기 */
    public double tableFontPt() {
        return tableFontMinPt == null ? bodyFontPt : Math.max(bodyFontPt - TABLE_FONT_STEP_PT, tableFontMinPt);
    }

    public double chapterFontPt() {
        return bodyFontPt + CHAPTER_FONT_STEP_PT;
    }

    public double sectionFontPt() {
        return bodyFontPt + SECTION_FONT_STEP_PT;
    }

    public boolean excludes(PageLimitExclude exclude) {
        return pageLimitExcludes.contains(exclude);
    }

    /** 최종 파일 검사의 입력 지문에 넣는 글. 그리는 값이 바뀌면 달라진다(BIZ-148) */
    public String fingerprint() {
        return String.join("|", pageSize.name(), num(marginTopInch), num(marginBottomInch), num(marginLeftInch),
                num(marginRightInch), bodyFont.name(), num(bodyFontPt),
                tableFontMinPt == null ? "" : num(tableFontMinPt), num(lineSpacing),
                pageLimit == null ? "" : pageLimit.toString(), String.join(",", new TreeSet<>(
                        pageLimitExcludes.stream().map(Enum::name).toList())),
                Boolean.toString(titlePageRequired));
    }

    private static String num(double value) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
