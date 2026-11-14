package com.biddingagency.domain.document.service;

import com.biddingagency.domain.document.DocumentExportException;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.kernel.utils.PdfMerger;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.font.FontProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 문서 PDF 내보내기 (BID-EDIT-003). CR-173 2회차에서 컨트롤러에서 옮겼다.
 *
 * 최신 판의 글을 쓰다가 붙임 노드 자리에서 새 쪽을 열고 고객 서류의 그 쪽을 원본 그대로 잇는다(BIZ-137).
 * 붙일 파일이나 쪽이 없으면 빈자리를 남긴 파일을 내지 않고 거부한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentPdfService {

    static final String EVIDENCE_PAGES = "evidencePages";

    /*
     * 본문은 영문이지만 한글 사실의 원문을 괄호에 둔다(BIZ-139). 기본 글꼴에는 한글 글리프가 없어 그 글자가 빠지므로
     * 라틴 글자는 Helvetica 로 두고 한글만 함께 둔 나눔고딕(SIL OFL 1.1)으로 그린다.
     */
    private static final String LATIN_FONT = "Helvetica";
    private static final String KOREAN_FONT_FAMILY = "NanumGothic";
    private static final String KOREAN_FONT_FILE = "fonts/NanumGothic-Regular.ttf";
    private static volatile byte[] koreanFont;

    private final BidDocumentService bidDocumentService;
    private final DocumentVersionService documentVersionService;
    private final DocumentPagesService documentPagesService;

    public record Exported(String fileName, byte[] content) {
    }

    /** 글 조각 또는 붙임 조각 */
    sealed interface Segment permits Text, Pages {
    }

    record Text(String text) implements Segment {
    }

    record Pages(UUID documentId, String fileName, int pageFrom, int pageTo) implements Segment {
    }

    @Transactional(readOnly = true)
    public Exported export(UUID documentId) {
        BidDocument doc = bidDocumentService.findById(documentId);
        BidDocumentVersion version = documentVersionService.getLatestVersion(documentId);
        List<Segment> segments = segments(version.getContentJson());

        List<String> unavailable = segments.stream()
                .filter(Pages.class::isInstance).map(Pages.class::cast)
                .map(p -> documentPagesService.unavailable(p.documentId(), p.fileName(), p.pageFrom(), p.pageTo()))
                .filter(Objects::nonNull)
                .toList();
        if (!unavailable.isEmpty()) {
            log.warn("[CR-173] 붙임을 잇지 못해 PDF 를 내지 않음: document={}, attachments={}", documentId, unavailable);
            throw new DocumentExportException(unavailable);
        }
        String fileName = doc.getDocumentType().name().toLowerCase() + "_v" + version.getVersionNo() + ".pdf";
        return new Exported(fileName, render(doc, version, segments));
    }

    /** 맨 위 노드 하나의 글과 제목 단계(제목이 아니면 0) */
    public record NodeText(int headingLevel, String text) {
    }

    /**
     * 최종 파일 검사가 세는 글 (CR-174, BIZ-148). PDF 에 쓰는 것과 같은 추출로 맨 위 노드마다 글을 낸다.
     * 붙임 노드는 고객 서류의 원본 쪽이라 글로 세지 않는다.
     */
    @SuppressWarnings("unchecked")
    public static List<NodeText> nodeTexts(Map<String, Object> json) {
        List<NodeText> out = new ArrayList<>();
        if (json == null || !(json.get("content") instanceof List<?> nodes)) {
            return out;
        }
        for (Object node : nodes) {
            if (!(node instanceof Map<?, ?> raw) || EVIDENCE_PAGES.equals(raw.get("type"))) {
                continue;
            }
            Map<String, Object> m = (Map<String, Object>) raw;
            StringBuilder sb = new StringBuilder();
            extractTextRecursive(m, sb);
            int level = "heading".equals(m.get("type")) && m.get("attrs") instanceof Map<?, ?> attrs
                    && attrs.get("level") instanceof Number n ? n.intValue() : 0;
            out.add(new NodeText(level, sb.toString().trim()));
        }
        return out;
    }

    /** 붙임 노드마다 글을 끊는다. 붙임 앞에 늘 글 조각을 두어 맨 앞은 글 조각이다(제목과 판 정보를 쓴다) */
    @SuppressWarnings("unchecked")
    static List<Segment> segments(Map<String, Object> json) {
        List<Segment> segments = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean anyText = false;
        boolean anyPages = false;
        if (json != null && json.get("content") instanceof List<?> nodes) {
            for (Object node : nodes) {
                if (!(node instanceof Map<?, ?> raw)) {
                    continue;
                }
                Map<String, Object> m = (Map<String, Object>) raw;
                if (EVIDENCE_PAGES.equals(m.get("type"))) {
                    Pages pages = pages(m);
                    if (pages == null) {
                        continue;
                    }
                    segments.add(new Text(sb.toString().trim()));
                    sb.setLength(0);
                    segments.add(pages);
                    anyPages = true;
                    continue;
                }
                extractTextRecursive(m, sb);
                sb.append("\n");
                anyText = true;
            }
        }
        String tail = sb.toString().trim();
        if (!anyText && !anyPages && json != null) {
            tail = json.toString();
        }
        segments.add(new Text(tail));
        return segments;
    }

    private static Pages pages(Map<String, Object> node) {
        if (!(node.get("attrs") instanceof Map<?, ?> attrs)) {
            return null;
        }
        Integer from = number(attrs.get("pageFrom"));
        Integer to = number(attrs.get("pageTo"));
        UUID documentId;
        try {
            documentId = UUID.fromString(String.valueOf(attrs.get("clientDocumentId")));
        } catch (IllegalArgumentException e) {
            documentId = null;
        }
        String fileName = attrs.get("fileName") == null ? "" : attrs.get("fileName").toString();
        if (from == null || to == null || documentId == null) {
            return new Pages(null, fileName, from == null ? 0 : from, to == null ? 0 : to);
        }
        return new Pages(documentId, fileName, from, to);
    }

    private byte[] render(BidDocument doc, BidDocumentVersion version, List<Segment> segments) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocument target = new PdfDocument(new PdfWriter(out))) {
            PdfMerger merger = new PdfMerger(target);
            boolean first = true;
            for (Segment segment : segments) {
                if (segment instanceof Pages p) {
                    documentPagesService.copyInto(merger, p.documentId(), p.fileName(), p.pageFrom(), p.pageTo());
                } else if (segment instanceof Text t && (first || !t.text().isEmpty())) {
                    try (PdfDocument part = new PdfDocument(new PdfReader(
                            new ByteArrayInputStream(textPdf(first ? doc : null, version, t.text()))))) {
                        merger.merge(part, 1, part.getNumberOfPages());
                    }
                }
                first = false;
            }
        } catch (DocumentPagesService.PagesUnavailableException e) {
            throw new DocumentExportException(List.of(e.getMessage()));
        } catch (DocumentExportException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to generate PDF for document {}", doc.getId(), e);
            throw new RuntimeException("PDF generation failed", e);
        }
        return out.toByteArray();
    }

    /** 제목과 판 정보는 첫 글 조각에만 쓴다 */
    private static byte[] textPdf(BidDocument header, BidDocumentVersion version, String text) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfDocument pdf = new PdfDocument(new PdfWriter(out));
        try (Document document = new Document(pdf)) {
            document.setFontProvider(fontProvider());
            document.setFontFamily(LATIN_FONT, KOREAN_FONT_FAMILY);
            if (header != null) {
                document.add(new Paragraph(header.getDocumentType().name()).setFontSize(18).setBold());
                document.add(new Paragraph("Version: " + version.getVersionLabel() + " | Edited: " + version.getEditedAt())
                        .setFontSize(10));
                document.add(new Paragraph("\n"));
            }
            if (!text.isEmpty()) {
                document.add(new Paragraph(text).setFontSize(12));
            }
        }
        return out.toByteArray();
    }

    private static FontProvider fontProvider() {
        FontProvider provider = new FontProvider();
        provider.addStandardPdfFonts();
        provider.addFont(koreanFont());
        return provider;
    }

    private static byte[] koreanFont() {
        byte[] font = koreanFont;
        if (font == null) {
            try (InputStream in = DocumentPdfService.class.getClassLoader().getResourceAsStream(KOREAN_FONT_FILE)) {
                if (in == null) {
                    throw new IllegalStateException("글꼴 파일이 서버 자원에 없음: " + KOREAN_FONT_FILE);
                }
                font = in.readAllBytes();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            koreanFont = font;
        }
        return font;
    }

    @SuppressWarnings("unchecked")
    private static void extractTextRecursive(Map<String, Object> node, StringBuilder sb) {
        if ("text".equals(node.get("type"))) {
            Object text = node.get("text");
            if (text != null) sb.append(text);
            return;
        }
        if (node.get("content") instanceof List<?> children) {
            for (Object child : children) {
                if (child instanceof Map<?, ?> childMap) {
                    extractTextRecursive((Map<String, Object>) childMap, sb);
                }
            }
        }
    }

    private static Integer number(Object raw) {
        if (raw instanceof Number n) {
            return n.intValue();
        }
        try {
            return raw == null ? null : Integer.parseInt(raw.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
