package com.biddingagency.domain.document.format;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** 문서 서식이 받는 값 (CR-173 4회차, BIZ-152) */
public final class FormatOptions {

    private FormatOptions() {
    }

    /** 용지. PDF 는 pt, Word 는 twip(1/20 pt) */
    public enum PageSizeOption {
        LETTER(612f, 792f, 12240, 15840, List.of("letter", "8.5")),
        A4(595f, 842f, 11906, 16838, List.of("a4"));

        private final float widthPt;
        private final float heightPt;
        private final int widthTwip;
        private final int heightTwip;
        private final List<String> factWords;

        PageSizeOption(float widthPt, float heightPt, int widthTwip, int heightTwip, List<String> factWords) {
            this.widthPt = widthPt;
            this.heightPt = heightPt;
            this.widthTwip = widthTwip;
            this.heightTwip = heightTwip;
            this.factWords = factWords;
        }

        public float widthPt() {
            return widthPt;
        }

        public float heightPt() {
            return heightPt;
        }

        public int widthTwip() {
            return widthTwip;
        }

        public int heightTwip() {
            return heightTwip;
        }

        /** 공고 사실 글에 이 말 하나가 있으면 그 용지를 지시한 것으로 본다 */
        public List<String> factWords() {
            return factWords;
        }
    }

    /**
     * 본문 글꼴. 원래 글꼴은 다시 배포할 수 없어 PDF 에는 글자 폭이 같은 OFL 글꼴을 심고,
     * Word 에는 원래 이름을 적어 사용자 PC 의 그 글꼴로 보이게 한다(BIZ-153)
     */
    public enum BodyFont {
        TIMES_NEW_ROMAN("Times New Roman", "Liberation Serif", "LiberationSerif", List.of("times new roman", "times")),
        ARIAL("Arial", "Liberation Sans", "LiberationSans", List.of("arial")),
        CALIBRI("Calibri", "Carlito", "Carlito", List.of("calibri"));

        private final String wordName;
        private final String pdfFamily;
        private final String fileStem;
        private final List<String> factWords;

        BodyFont(String wordName, String pdfFamily, String fileStem, List<String> factWords) {
            this.wordName = wordName;
            this.pdfFamily = pdfFamily;
            this.fileStem = fileStem;
            this.factWords = factWords;
        }

        public String wordName() {
            return wordName;
        }

        public String pdfFamily() {
            return pdfFamily;
        }

        /** 자원 글꼴 파일 이름 앞부분(fonts/{stem}-Regular.ttf 등) */
        public String fileStem() {
            return fileStem;
        }

        public List<String> factWords() {
            return factWords;
        }
    }

    /** 쪽수에서 빼는 것. 서버가 그리거나 이어 붙여 가를 수 있는 쪽만 받는다(CR-210 11차: 목차 쪽, 간지) */
    public enum PageLimitExclude {
        TITLE_PAGE,
        TABLE_OF_CONTENTS,
        DIVIDERS,
        CLIENT_ATTACHMENTS
    }

    /** 받는 줄 간격과, 숫자 대신 사실 글에 적히는 말 */
    public enum LineSpacing {
        SINGLE(1.0, List.of("single", "단일")),
        ONE_FIFTEEN(1.15, List.of()),
        ONE_HALF(1.5, List.of("one and a half")),
        DOUBLE(2.0, List.of("double", "이중"));

        private final double value;
        private final List<String> factWords;

        LineSpacing(double value, List<String> factWords) {
            this.value = value;
            this.factWords = factWords;
        }

        public double value() {
            return value;
        }

        public List<String> factWords() {
            return factWords;
        }

        public static Optional<LineSpacing> of(double value) {
            for (LineSpacing s : values()) {
                if (Math.abs(s.value - value) < 1e-9) {
                    return Optional.of(s);
                }
            }
            return Optional.empty();
        }
    }

    static <E extends Enum<E>> Optional<E> parse(Class<E> type, Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(Enum.valueOf(type, raw.toString().trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
