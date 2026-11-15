package com.biddingagency.domain.document.render;

import com.biddingagency.domain.document.format.FormatOptions.BodyFont;
import com.itextpdf.io.font.PdfEncodings;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.layout.font.FontProvider;
import com.itextpdf.layout.font.FontSet;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * PDF 에 심는 글꼴 (CR-173 4회차, BIZ-153). 모두 SIL OFL 1.1 이고 라이선스 글은 같은 자원 폴더에 있다.
 * 본문 글꼴은 Times New Roman, Arial, Calibri 와 글자 폭이 같은 Liberation Serif, Liberation Sans, Carlito 이고,
 * 괄호 안 한글(BIZ-139)은 나눔고딕으로 그린다. 나눔고딕은 보통 굵기 하나뿐이라 굵은 한글도 보통 굵기로 나온다.
 */
public final class PdfFonts {

    private static final String DIR = "fonts/";
    private static final String KOREAN_FILE = DIR + "NanumGothic-Regular.ttf";
    private static final List<String> STYLES = List.of("Regular", "Bold", "Italic", "BoldItalic");

    private static volatile FontSet fontSet;
    private static final Map<BodyFont, Double> LINE_HEIGHTS = new EnumMap<>(BodyFont.class);
    private static final Map<String, byte[]> BYTES = new java.util.concurrent.ConcurrentHashMap<>();

    private PdfFonts() {
    }

    /** 문서마다 새로 만든다. FontProvider 는 글꼴 객체를 문서에 묶어 두므로 문서끼리 나눠 쓰지 않는다 */
    public static FontProvider provider() {
        return new FontProvider(fontSet());
    }

    /** 쪽 번호 글꼴. 본문 글꼴의 보통 굵기 */
    public static PdfFont footerFont(BodyFont font) {
        try {
            return PdfFontFactory.createFont(read(file(font, "Regular")), PdfEncodings.IDENTITY_H,
                    PdfFontFactory.EmbeddingStrategy.PREFER_EMBEDDED);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * 줄 간격 1.0 의 줄 높이(글자 크기에 대한 배수). 글꼴의 위, 아래 높이와 줄 사이 틈의 합이다.
     * Word 의 한 줄 간격도 같은 값을 쓰므로 PDF 와 Word 의 쪽수가 맞는다
     */
    public static double lineHeight(BodyFont font) {
        synchronized (LINE_HEIGHTS) {
            return LINE_HEIGHTS.computeIfAbsent(font, f -> lineHeight(read(file(f, "Regular"))));
        }
    }

    /**
     * 글꼴 파일의 hhea 표 수치를 head 표의 em 크기로 나눈다. iText 의 글꼴 수치는 1000 단위 정수라
     * 한 줄에 0.01pt 씩 짧아지고, 한 쪽이면 Word 보다 한 줄을 더 담는다
     */
    static double lineHeight(byte[] ttf) {
        ByteBuffer b = ByteBuffer.wrap(ttf);
        int head = -1;
        int hhea = -1;
        int tables = b.getShort(4) & 0xFFFF;
        for (int i = 0; i < tables; i++) {
            int record = 12 + 16 * i;
            String tag = new String(ttf, record, 4, StandardCharsets.US_ASCII);
            if (tag.equals("head")) head = b.getInt(record + 8);
            if (tag.equals("hhea")) hhea = b.getInt(record + 8);
        }
        if (head < 0 || hhea < 0) {
            throw new IllegalStateException("글꼴 파일에 head 나 hhea 표가 없음");
        }
        double unitsPerEm = b.getShort(head + 18) & 0xFFFF;
        return (b.getShort(hhea + 4) - b.getShort(hhea + 6) + b.getShort(hhea + 8)) / unitsPerEm;
    }

    private static FontSet fontSet() {
        FontSet set = fontSet;
        if (set == null) {
            synchronized (PdfFonts.class) {
                set = fontSet;
                if (set == null) {
                    set = new FontSet();
                    for (BodyFont font : BodyFont.values()) {
                        for (String style : STYLES) {
                            set.addFont(read(file(font, style)));
                        }
                    }
                    set.addFont(read(KOREAN_FILE));
                    fontSet = set;
                }
            }
        }
        return set;
    }

    private static String file(BodyFont font, String style) {
        return DIR + font.fileStem() + "-" + style + ".ttf";
    }

    private static byte[] read(String resource) {
        return BYTES.computeIfAbsent(resource, PdfFonts::load);
    }

    private static byte[] load(String resource) {
        try (InputStream in = PdfFonts.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("글꼴 파일이 서버 자원에 없음: " + resource);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
