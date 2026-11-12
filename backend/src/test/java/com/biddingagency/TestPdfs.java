package com.biddingagency;

import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Paragraph;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 시험용 PDF 와 그림 (CR-173 2회차) */
public final class TestPdfs {

    private TestPdfs() {
    }

    /** 쪽마다 주어진 글이 있는 PDF */
    public static byte[] pages(String... texts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfDocument pdf = new PdfDocument(new PdfWriter(out));
        for (int i = 0; i < texts.length; i++) {
            pdf.addNewPage();
        }
        try (Document doc = new Document(pdf)) {
            for (int i = 0; i < texts.length; i++) {
                doc.add(new Paragraph(texts[i]).setFixedPosition(i + 1, 50, 700, 400));
            }
        }
        return out.toByteArray();
    }

    /** 작은 PNG 그림 */
    public static byte[] png() throws IOException {
        BufferedImage image = new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** 쪽마다의 글 */
    public static List<String> texts(byte[] pdfBytes) throws IOException {
        List<String> texts = new ArrayList<>();
        try (PdfDocument pdf = new PdfDocument(new PdfReader(new ByteArrayInputStream(pdfBytes)))) {
            for (int p = 1; p <= pdf.getNumberOfPages(); p++) {
                texts.add(PdfTextExtractor.getTextFromPage(pdf.getPage(p)).strip());
            }
        }
        return texts;
    }
}
