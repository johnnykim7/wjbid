package com.biddingagency.domain.document.service;

import com.biddingagency.domain.document.DocumentExportException;
import com.biddingagency.domain.document.format.EffectiveFormat;
import com.biddingagency.domain.document.format.FormatOptions.PageLimitExclude;
import com.biddingagency.domain.document.render.DocumentRenderModel;
import com.biddingagency.domain.document.render.DocumentRenderModel.Attachment;
import com.biddingagency.domain.document.render.DocumentRenderModel.Block;
import com.biddingagency.domain.document.render.DocumentRenderModel.Heading;
import com.biddingagency.domain.document.render.DocumentRenderModel.ListBlock;
import com.biddingagency.domain.document.render.DocumentRenderModel.Para;
import com.biddingagency.domain.document.render.DocumentRenderModel.Run;
import com.biddingagency.domain.document.render.DocumentRenderModel.Table;
import com.biddingagency.domain.document.render.PdfFonts;
import com.biddingagency.domain.document.render.RenderStyle;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.itextpdf.kernel.colors.DeviceGray;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.geom.PageSize;
import com.itextpdf.kernel.geom.Rectangle;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfPage;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.kernel.pdf.canvas.PdfCanvas;
import com.itextpdf.kernel.pdf.canvas.draw.DottedLine;
import com.itextpdf.kernel.utils.PdfMerger;
import com.itextpdf.layout.Canvas;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.IBlockElement;
import com.itextpdf.layout.borders.SolidBorder;
import com.itextpdf.layout.element.Cell;
import com.itextpdf.layout.element.ListItem;
import com.itextpdf.layout.element.Paragraph;
import com.itextpdf.layout.element.Tab;
import com.itextpdf.layout.element.TabStop;
import com.itextpdf.layout.element.Text;
import com.itextpdf.layout.properties.ListNumberingType;
import com.itextpdf.layout.properties.Property;
import com.itextpdf.layout.properties.TabAlignment;
import com.itextpdf.layout.properties.TextAlignment;
import com.itextpdf.layout.properties.UnitValue;
import com.itextpdf.layout.renderer.DrawContext;
import com.itextpdf.layout.renderer.IRenderer;
import com.itextpdf.layout.renderer.ParagraphRenderer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 문서 PDF 내보내기 (BID-EDIT-003). 제출 파일이다.
 *
 * CR-173 2회차: 최신 버전의 글을 쓰다가 붙임 노드 자리에서 새 쪽을 열고 고객 서류의 그 쪽을 원본 그대로 잇는다(BIZ-137).
 * CR-173 4회차: 그 문서의 문서 서식대로 용지, 여백, 글꼴, 줄 간격, 제목, 목록, 표를 그리고 바닥에 쪽 번호를 둔다.
 * 표지 요구가 있으면 첫 쪽이 표지다(BIZ-153). 쪽 번호는 그린 쪽에만 두고 고객 서류의 원본 쪽에는 덧쓰지 않는다.
 * CR-210 11차: 평가받는 문서는 표지를 늘 두고, 그 뒤에 목차 쪽, 장마다 장 앞에 간지를 둔다(제안 스킬 06 본문 작성).
 * 표지와 간지에는 쪽 번호를 두지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentPdfService {

    static final String EVIDENCE_PAGES = DocumentRenderModel.EVIDENCE_PAGES;

    private final DocumentExportSource exportSource;
    private final DocumentPagesService documentPagesService;

    /** 쪽 수. 표지, 목차 쪽, 간지, 고객 서류 붙임 쪽은 쪽수 제한에서 뺄 수 있어 따로 센다(BIZ-148) */
    public record PageCount(int total, int titlePages, int tocPages, int dividerPages, int attachmentPages) {
        /** 문서 서식의 쪽수에서 빼는 것을 뺀 쪽 수 */
        public int counted(EffectiveFormat format) {
            int counted = total;
            if (format.excludes(PageLimitExclude.TITLE_PAGE)) counted -= titlePages;
            if (format.excludes(PageLimitExclude.TABLE_OF_CONTENTS)) counted -= tocPages;
            if (format.excludes(PageLimitExclude.DIVIDERS)) counted -= dividerPages;
            if (format.excludes(PageLimitExclude.CLIENT_ATTACHMENTS)) counted -= attachmentPages;
            return counted;
        }
    }

    public record Exported(String fileName, byte[] content, PageCount pages, EffectiveFormat format) {
    }

    /** 목차 쪽 한 줄. level 1 장 제목, 2 절 제목. page 는 그 제목이 그려진 쪽의 "Page N of M" 의 N 이다 */
    public record TocLine(int level, String text, int page) {
    }

    private enum PageKind { TITLE, TOC, DIVIDER, BODY, ATTACHMENT }

    /** 목차 쪽 수가 정해질 때까지 본문을 다시 그리는 최대 횟수. 목차 쪽 수는 쪽 번호가 늘 때만 늘어 곧 멈춘다 */
    private static final int TOC_PASSES = 5;

    @Transactional(readOnly = true)
    public Exported export(UUID documentId) {
        DocumentExportSource.Source source = exportSource.load(documentId);
        Rendered rendered = render(source);
        byte[] numbered = numberPages(rendered.content(), rendered.kinds(), source.format());
        return new Exported(source.baseName() + ".pdf", numbered, count(rendered.kinds()), source.format());
    }

    /** Word 파일의 목차 필드에 넣는 줄. 문서 PDF 목차 쪽의 줄과 쪽 번호다(BIZ-153) */
    public List<TocLine> tableOfContents(DocumentExportSource.Source source) {
        return source.layout().tableOfContents() ? render(source).toc() : List.of();
    }

    private static PageCount count(List<PageKind> kinds) {
        return new PageCount(kinds.size(), count(kinds, PageKind.TITLE), count(kinds, PageKind.TOC),
                count(kinds, PageKind.DIVIDER), count(kinds, PageKind.ATTACHMENT));
    }

    private static int count(List<PageKind> kinds, PageKind kind) {
        return (int) kinds.stream().filter(k -> k == kind).count();
    }

    /** 맨 위 노드 하나의 글과 제목 단계(제목이 아니면 0) */
    public record NodeText(int headingLevel, String text) {
    }

    /**
     * 최종 파일 검사가 세는 글 (CR-174, BIZ-148). 맨 위 노드마다 글을 낸다.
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

    /** 이 PDF 에 이미 이은 고객 서류의 한 쪽 */
    private record SourcePage(UUID documentId, int page) {
    }

    /** 그린 PDF 와 쪽마다의 종류, 목차 줄 */
    private record Rendered(byte[] content, List<PageKind> kinds, List<TocLine> toc) {
    }

    /** 표지와 목차 쪽 뒤에 오는 쪽(본문, 간지, 붙임). content 가 null 이면 쪽이 없다 */
    private record Rest(byte[] content, List<PageKind> kinds, List<TocLine> toc) {
    }

    /**
     * 표지, 목차 쪽, 나머지 쪽 차례로 잇는다(CR-210 11차). 목차 줄의 쪽 번호와 앞에 이은 쪽을 가리키는 줄의 쪽 번호는
     * 목차 쪽 수에 따라 밀리므로, 나머지 쪽을 목차 쪽 수를 셈해 그리고 목차 쪽을 그려 본 쪽 수가 다르면 그 수로 다시 그린다
     */
    private Rendered render(DocumentExportSource.Source source) {
        try {
            byte[] cover = source.titlePage() == null ? null : titlePdf(source);
            int coverPages = cover == null ? 0 : pages(cover);
            boolean toc = source.layout().tableOfContents();
            int tocPages = toc ? 1 : 0;
            for (int pass = 0; pass < TOC_PASSES; pass++) {
                Rest rest = rest(source, coverPages + tocPages);
                byte[] tocPdf = toc ? tocPdf(rest.toc(), source.format()) : null;
                int drawn = tocPdf == null ? 0 : pages(tocPdf);
                if (drawn == tocPages) {
                    return join(cover, tocPdf, rest);
                }
                tocPages = drawn;
            }
            throw new IllegalStateException("table of contents page count did not settle");
        } catch (DocumentPagesService.PagesUnavailableException e) {
            throw new DocumentExportException(List.of(e.getMessage()));
        } catch (DocumentExportException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to generate PDF for document {}", source.document().getId(), e);
            throw new RuntimeException("PDF generation failed", e);
        }
    }

    private static Rendered join(byte[] cover, byte[] toc, Rest rest) throws IOException {
        if (cover == null && toc == null) {
            return new Rendered(rest.content(), rest.kinds(), rest.toc());
        }
        List<PageKind> kinds = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocument target = new PdfDocument(new PdfWriter(out))) {
            PdfMerger merger = new PdfMerger(target);
            if (cover != null) append(merger, target, cover, PageKind.TITLE, kinds);
            if (toc != null) append(merger, target, toc, PageKind.TOC, kinds);
            if (rest.content() != null) {
                try (PdfDocument doc = new PdfDocument(new PdfReader(new ByteArrayInputStream(rest.content())))) {
                    merger.merge(doc, 1, doc.getNumberOfPages());
                }
                kinds.addAll(rest.kinds());
            }
        }
        return new Rendered(out.toByteArray(), kinds, rest.toc());
    }

    /**
     * 글 조각, 간지, 붙임 쪽을 차례로 잇는다. offset 은 앞에 올 표지와 목차 쪽 수다. 붙임 뒤의 글과 간지 뒤의 장은 새 쪽에서 시작한다.
     * 증빙 줄마다 붙임 자리가 따로 있어 같은 서류 쪽을 여러 자리가 쓰므로, 같은 쪽은 처음 자리에만 잇고
     * 뒤 자리에는 앞에 이은 쪽을 가리키는 한 줄을 둔다. 낙찰 제안서도 증빙 쪽을 한 번만 싣는다(BIZ-137)
     */
    private Rest rest(DocumentExportSource.Source source, int offset) throws IOException {
        List<Block> blocks = source.blocks();
        if (blocks.isEmpty() && offset > 0) {
            return new Rest(null, List.of(), List.of());
        }
        List<PageKind> kinds = new ArrayList<>();
        List<Mark> marks = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocument target = new PdfDocument(new PdfWriter(out))) {
            PdfMerger merger = new PdfMerger(target);
            Chunk pending = new Chunk();
            Map<SourcePage, Integer> placed = new HashMap<>();
            for (int b = 0; b < blocks.size(); b++) {
                Block block = blocks.get(b);
                if (block instanceof Attachment a) {
                    if (a.pageFrom() < 1 || a.pageTo() < a.pageFrom()) {
                        // 틀린 쪽 범위의 사유는 잇는 쪽이 낸다
                        documentPagesService.copyInto(merger, a.documentId(), a.fileName(), a.pageFrom(), a.pageTo());
                    }
                    int p = a.pageFrom();
                    while (p <= a.pageTo()) {
                        boolean seen = placed.containsKey(new SourcePage(a.documentId(), p));
                        int q = p;
                        while (q < a.pageTo() && placed.containsKey(new SourcePage(a.documentId(), q + 1)) == seen) {
                            q++;
                        }
                        if (seen) {
                            List<Integer> at = new ArrayList<>();
                            for (int page = p; page <= q; page++) {
                                at.add(placed.get(new SourcePage(a.documentId(), page)));
                            }
                            pending.add(new Para(List.of(new Run(RenderStyle.attachedEarlierLine(a.fileName(), p, q, at),
                                    false, false, false, false)), DocumentRenderModel.Align.LEFT), null);
                        } else {
                            flush(merger, target, pending, source.format(), offset, kinds, false);
                            int before = target.getNumberOfPages();
                            documentPagesService.copyInto(merger, a.documentId(), a.fileName(), p, q);
                            for (int i = before; i < target.getNumberOfPages(); i++) {
                                kinds.add(PageKind.ATTACHMENT);
                                placed.put(new SourcePage(a.documentId(), p + i - before), offset + i + 1);
                            }
                        }
                        p = q + 1;
                    }
                } else if (DocumentRenderModel.outlined(block)) {
                    Heading h = (Heading) block;
                    if (source.layout().dividers() && h.level() == 1) {
                        flush(merger, target, pending, source.format(), offset, kinds, false);
                        append(merger, target, dividerPdf(source, h, DocumentRenderModel.sectionsOf(blocks, b)),
                                PageKind.DIVIDER, kinds);
                    }
                    Mark mark = new Mark(h.level(), DocumentRenderModel.text(h));
                    marks.add(mark);
                    pending.add(block, mark);
                } else {
                    pending.add(block, null);
                }
            }
            flush(merger, target, pending, source.format(), offset, kinds, offset + target.getNumberOfPages() == 0);
        }
        List<TocLine> toc = marks.stream().map(m -> new TocLine(m.level, m.text, m.page)).toList();
        return new Rest(out.toByteArray(), kinds, toc);
    }

    /** 모은 글 조각을 그려 잇고, 그 조각 안 제목이 그려진 쪽을 이 PDF 의 쪽 순서로 적는다. force 면 빈 조각도 한 쪽 그린다 */
    private static void flush(PdfMerger merger, PdfDocument target, Chunk chunk, EffectiveFormat format, int offset,
                              List<PageKind> kinds, boolean force) throws IOException {
        if (chunk.isEmpty() && !force) {
            return;
        }
        int before = target.getNumberOfPages();
        append(merger, target, bodyPdf(chunk, format, offset + before == 0), PageKind.BODY, kinds);
        for (Mark mark : chunk.marks) {
            if (mark != null) {
                mark.page = offset + before + Math.max(1, mark.pageInChunk);
            }
        }
        chunk.clear();
    }

    private static void append(PdfMerger merger, PdfDocument target, byte[] part, PageKind kind, List<PageKind> kinds)
            throws IOException {
        try (PdfDocument doc = new PdfDocument(new PdfReader(new ByteArrayInputStream(part)))) {
            int before = target.getNumberOfPages();
            merger.merge(doc, 1, doc.getNumberOfPages());
            for (int i = before; i < target.getNumberOfPages(); i++) {
                kinds.add(kind);
            }
        }
    }

    private static int pages(byte[] pdf) throws IOException {
        try (PdfDocument doc = new PdfDocument(new PdfReader(new ByteArrayInputStream(pdf)))) {
            return doc.getNumberOfPages();
        }
    }

    /** 한 번에 그리는 글 조각. marks 는 블록마다 목차에 적을 제목이면 그 표시, 아니면 null 이다 */
    private static final class Chunk {
        private final List<Block> blocks = new ArrayList<>();
        private final List<Mark> marks = new ArrayList<>();

        void add(Block block, Mark mark) {
            blocks.add(block);
            marks.add(mark);
        }

        boolean isEmpty() {
            return blocks.isEmpty();
        }

        void clear() {
            blocks.clear();
            marks.clear();
        }
    }

    /** 목차에 적을 제목 하나. pageInChunk 는 그린 조각 안의 쪽, page 는 이 PDF 의 쪽 순서다 */
    private static final class Mark {
        private final int level;
        private final String text;
        private int pageInChunk;
        private int page;

        Mark(int level, String text) {
            this.level = level;
            this.text = text;
        }
    }

    /** 제목을 그릴 때 그 쪽을 적는다. 제목이 쪽을 넘겨 나뉘면 앞 조각의 쪽이다 */
    private static final class MarkRenderer extends ParagraphRenderer {
        private final Mark mark;

        MarkRenderer(Paragraph paragraph, Mark mark) {
            super(paragraph);
            this.mark = mark;
        }

        @Override
        public IRenderer getNextRenderer() {
            return new MarkRenderer((Paragraph) modelElement, mark);
        }

        @Override
        public void draw(DrawContext drawContext) {
            if (mark.pageInChunk == 0) {
                mark.pageInChunk = getOccupiedArea().getPageNumber();
            }
            super.draw(drawContext);
        }
    }

    /** 표지와 간지를 뺀 쪽의 바닥 가운데에 "Page N of M". N 은 파일 안의 쪽 순서, M 은 전체 쪽 수다 */
    private static byte[] numberPages(byte[] merged, List<PageKind> kinds, EffectiveFormat format) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocument pdf = new PdfDocument(new PdfReader(new ByteArrayInputStream(merged)), new PdfWriter(out))) {
            PdfFont font = PdfFonts.footerFont(format.bodyFont());
            int total = pdf.getNumberOfPages();
            float size = (float) RenderStyle.footerPt(format);
            float y = (float) (format.marginBottomInch() * EffectiveFormat.POINTS_PER_INCH / 2);
            for (int i = 1; i <= total; i++) {
                if (i > kinds.size() || (kinds.get(i - 1) != PageKind.BODY && kinds.get(i - 1) != PageKind.TOC)) {
                    continue;
                }
                PdfPage page = pdf.getPage(i);
                Rectangle box = page.getPageSize();
                try (Canvas canvas = new Canvas(new PdfCanvas(page), box)) {
                    canvas.showTextAligned(new Paragraph(RenderStyle.pageLabel(i, total)).setFont(font).setFontSize(size),
                            box.getLeft() + box.getWidth() / 2, box.getBottom() + y, TextAlignment.CENTER);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("PDF generation failed", e);
        }
        return out.toByteArray();
    }

    private static Document open(PdfDocument pdf, EffectiveFormat format) {
        PageSize size = new PageSize(format.pageSize().widthPt(), format.pageSize().heightPt());
        pdf.setDefaultPageSize(size);
        Document document = new Document(pdf, size);
        float inch = (float) EffectiveFormat.POINTS_PER_INCH;
        document.setMargins((float) format.marginTopInch() * inch, (float) format.marginRightInch() * inch,
                (float) format.marginBottomInch() * inch, (float) format.marginLeftInch() * inch);
        document.setFontProvider(PdfFonts.provider());
        document.setFontFamily(format.bodyFont().pdfFamily(), RenderStyle.KOREAN_FAMILY);
        document.setFontSize((float) format.bodyFontPt());
        return document;
    }

    /**
     * 간격은 Word 가 쪽을 넘기는 자리와 맞춘다. 이웃한 블록의 뒤 간격과 앞 간격은 큰 쪽 하나만 두고,
     * 새 쪽에서 시작하는 글 조각은 첫 블록의 앞 간격을 두지 않는다(문서 첫머리는 Word 처럼 둔다).
     * iText 는 블록 뒤 간격까지 들어갈 자리를 먼저 떼어 두지만 Word 는 쪽 끝에서 뒤 간격이 모자라도
     * 마지막 줄을 그 쪽에 두므로, 그 간격만큼 아래 여백을 줄여 같은 자리에서 쪽이 넘어가게 한다
     */
    private static byte[] bodyPdf(Chunk chunk, EffectiveFormat format, boolean startsDocument) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Document document = open(new PdfDocument(new PdfWriter(out)), format)) {
            document.setProperty(Property.COLLAPSING_MARGINS, true);
            float after = (float) (format.bodyFontPt() * RenderStyle.PARAGRAPH_AFTER_RATIO);
            document.setBottomMargin(Math.max(0, document.getBottomMargin() - after));
            Painter painter = new Painter(format);
            for (int i = 0; i < chunk.blocks.size(); i++) {
                IBlockElement element = painter.block(chunk.blocks.get(i), 0);
                if (i == 0 && !startsDocument && element instanceof Paragraph p) {
                    p.setMarginTop(0);
                }
                Mark mark = chunk.marks.get(i);
                if (mark != null && element instanceof Paragraph p) {
                    p.setNextRenderer(new MarkRenderer(p, mark));
                }
                document.add(element);
            }
        }
        return out.toByteArray();
    }

    private static byte[] titlePdf(DocumentExportSource.Source source) {
        EffectiveFormat format = source.format();
        DocumentExportSource.TitlePage t = source.titlePage();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Document document = open(new PdfDocument(new PdfWriter(out)), format)) {
            float body = (float) format.bodyFontPt();
            float line = body + (float) RenderStyle.TITLE_LINE_STEP_PT;
            float gap = body * (float) RenderStyle.TITLE_GAP_RATIO;
            document.add(topSpacer(format));
            document.add(titleLine(t.documentName(), body + (float) RenderStyle.TITLE_NAME_STEP_PT, true, gap));
            if (has(t.solicitationNumber())) {
                document.add(titleLine("Solicitation Number: " + t.solicitationNumber(), line, false, gap));
            }
            if (has(t.title())) document.add(titleLine(t.title(), line, false, gap));
            if (has(t.companyName())) document.add(titleLine("Submitted by: " + t.companyName(), line, false, gap));
            document.add(titleLine(t.date(), line, false, gap));
        }
        return out.toByteArray();
    }

    /**
     * 목차 쪽 (CR-210 11차, BIZ-153). 장 제목은 굵게, 절 제목은 들여 쓰고, 줄 끝의 쪽 번호까지 점선으로 잇는다.
     * 줄 간격은 문서 서식과 상관없이 한 줄이다. Word 목차 필드 안의 줄도 같다
     */
    private static byte[] tocPdf(List<TocLine> lines, EffectiveFormat format) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Document document = open(new PdfDocument(new PdfWriter(out)), format)) {
            float body = (float) format.bodyFontPt();
            float leading = body * (float) PdfFonts.lineHeight(format.bodyFont());
            float width = format.pageSize().widthPt() - document.getLeftMargin() - document.getRightMargin();
            Text title = new Text(RenderStyle.TOC_TITLE);
            title.setProperty(Property.FONT_WEIGHT, "bold");
            document.add(new Paragraph(title).setFontSize((float) format.chapterFontPt())
                    .setTextAlignment(TextAlignment.CENTER).setMarginTop(0)
                    .setMarginBottom(body * (float) RenderStyle.TITLE_GAP_RATIO));
            for (TocLine line : lines) {
                float indent = line.level() == 1 ? 0 : (float) RenderStyle.LIST_INDENT_PT;
                Text text = new Text(line.text());
                if (line.level() == 1) text.setProperty(Property.FONT_WEIGHT, "bold");
                Paragraph p = new Paragraph().add(text).add(new Tab()).add(new Text(String.valueOf(line.page())));
                p.addTabStops(new TabStop(width - indent, TabAlignment.RIGHT, new DottedLine()));
                p.setFontSize(body).setFixedLeading(leading).setMarginLeft(indent).setMarginTop(0)
                        .setMarginBottom(body * (float) RenderStyle.TOC_LINE_AFTER_RATIO);
                document.add(p);
            }
        }
        return out.toByteArray();
    }

    /** 간지 (CR-210 11차, BIZ-153). 표지와 같은 높이에 장 제목, 그 아래 그 장의 절 제목, 공고 제목. 쪽 번호는 두지 않는다 */
    private static byte[] dividerPdf(DocumentExportSource.Source source, Heading chapter, List<String> sections) {
        EffectiveFormat format = source.format();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (Document document = open(new PdfDocument(new PdfWriter(out)), format)) {
            float body = (float) format.bodyFontPt();
            float gap = body * (float) RenderStyle.TITLE_GAP_RATIO;
            document.add(topSpacer(format));
            document.add(titleLine(DocumentRenderModel.text(chapter), body + (float) RenderStyle.TITLE_NAME_STEP_PT, true,
                    gap));
            for (String section : sections) {
                document.add(titleLine(section, body, false, body * (float) RenderStyle.DIVIDER_SECTION_GAP_RATIO));
            }
            String notice = source.titlePage() == null ? null : source.titlePage().title();
            if (has(notice)) {
                document.add(titleLine(notice, body, false, 0).setMarginTop(gap));
            }
        }
        return out.toByteArray();
    }

    /** 표지와 간지의 첫 줄을 쪽 위에서 TITLE_TOP_INCH 자리로 내린다 */
    private static Paragraph topSpacer(EffectiveFormat format) {
        return new Paragraph().setMarginTop((float) (RenderStyle.TITLE_TOP_INCH * EffectiveFormat.POINTS_PER_INCH
                - format.marginTopInch() * EffectiveFormat.POINTS_PER_INCH));
    }

    private static Paragraph titleLine(String text, float size, boolean bold, float gapAfter) {
        Text run = new Text(text);
        if (bold) run.setProperty(Property.FONT_WEIGHT, "bold");
        return new Paragraph(run).setFontSize(size).setTextAlignment(TextAlignment.CENTER).setMarginTop(0)
                .setMarginBottom(gapAfter);
    }

    /** 블록을 iText 요소로 바꾼다. 간격과 크기는 RenderStyle 이 Word 와 같이 정한다 */
    private static final class Painter {
        private final EffectiveFormat format;
        private final float body;
        private final float lineRatio;

        Painter(EffectiveFormat format) {
            this.format = format;
            this.body = (float) format.bodyFontPt();
            this.lineRatio = (float) (format.lineSpacing() * PdfFonts.lineHeight(format.bodyFont()));
        }

        IBlockElement block(Block block, int depth) {
            return block(block, depth, body);
        }

        /** size 는 그 자리의 본문 글자 크기다. 표 칸 안에서는 표 글자 크기다 */
        private IBlockElement block(Block block, int depth, float size) {
            if (block instanceof Heading h) {
                Paragraph p = paragraph(h.runs(), true, (float) RenderStyle.headingPt(format, h.level()))
                        .setMarginTop(body * (float) RenderStyle.HEADING_BEFORE_RATIO)
                        .setMarginBottom(body * (float) RenderStyle.HEADING_AFTER_RATIO);
                p.setKeepWithNext(true);
                return p;
            }
            if (block instanceof Para p) {
                return paragraph(p.runs(), false, size).setTextAlignment(align(p.align()))
                        .setMarginTop(0).setMarginBottom(body * (float) RenderStyle.PARAGRAPH_AFTER_RATIO);
            }
            if (block instanceof ListBlock l) {
                return list(l, depth, size);
            }
            if (block instanceof Table t) {
                return table(t);
            }
            Attachment a = (Attachment) block;
            return paragraph(List.of(new Run(RenderStyle.attachmentLine(a.fileName(), a.pageFrom(), a.pageTo()),
                    false, false, false, false)), false, size)
                    .setMarginBottom(body * (float) RenderStyle.PARAGRAPH_AFTER_RATIO);
        }

        /**
         * 줄 높이를 점으로 준다. iText 의 배수 줄 간격은 글자 크기가 아니라 글꼴 높이에 곱해져
         * Word 의 같은 줄 간격보다 한 줄이 약 1할 길어진다
         */
        private Paragraph sized(Paragraph p, float size) {
            return p.setFontSize(size).setFixedLeading(lineRatio * size);
        }

        private Paragraph paragraph(List<Run> runs, boolean bold, float size) {
            Paragraph p = sized(new Paragraph(), size);
            for (Run run : runs) {
                if (run.lineBreak()) {
                    p.add(new Text("\n"));
                    continue;
                }
                Text text = new Text(run.text());
                if (bold || run.bold()) text.setProperty(Property.FONT_WEIGHT, "bold");
                if (run.italic()) text.setProperty(Property.FONT_STYLE, "italic");
                if (run.underline()) text.setUnderline();
                p.add(text);
            }
            return p;
        }

        private com.itextpdf.layout.element.List list(ListBlock l, int depth, float size) {
            com.itextpdf.layout.element.List list = l.ordered()
                    ? new com.itextpdf.layout.element.List(ListNumberingType.DECIMAL)
                    : new com.itextpdf.layout.element.List().setListSymbol(RenderStyle.BULLET);
            if (l.ordered()) list.setItemStartIndex(l.start());
            list.setSymbolIndent((float) RenderStyle.LIST_INDENT_PT / 2);
            list.setMarginLeft(depth == 0 ? 0 : (float) RenderStyle.LIST_INDENT_PT / 2);
            list.setMarginBottom(body * (float) RenderStyle.PARAGRAPH_AFTER_RATIO);
            for (List<Block> itemBlocks : l.items()) {
                ListItem item = new ListItem();
                for (Block b : itemBlocks) {
                    IBlockElement e = block(b, depth + 1, size);
                    if (e instanceof Paragraph p) p.setMarginBottom(0);
                    item.add(e);
                }
                list.add(item);
            }
            return list;
        }

        private com.itextpdf.layout.element.Table table(Table t) {
            float size = (float) format.tableFontPt();
            com.itextpdf.layout.element.Table table = new com.itextpdf.layout.element.Table(
                    UnitValue.createPercentArray(t.columns())).useAllAvailableWidth();
            table.setMarginBottom(body * (float) RenderStyle.PARAGRAPH_AFTER_RATIO);
            int headerRows = 0;
            while (headerRows < t.rows().size() && t.rows().get(headerRows).header()) headerRows++;
            for (int r = 0; r < t.rows().size(); r++) {
                for (DocumentRenderModel.Cell c : t.rows().get(r).cells()) {
                    Cell cell = new Cell(c.rowspan(), c.colspan())
                            .setBorder(new SolidBorder((float) RenderStyle.TABLE_BORDER_PT))
                            .setPadding((float) RenderStyle.CELL_PADDING_PT)
                            .setFontSize(size);
                    if (c.header()) cell.setBackgroundColor(new DeviceGray((float) RenderStyle.HEADER_GRAY));
                    for (Block b : c.blocks()) {
                        IBlockElement e = b instanceof Para p
                                ? paragraph(p.runs(), c.header(), size).setTextAlignment(align(p.align()))
                                : block(b, 1, size);
                        if (e instanceof Paragraph p2) sized(p2, size).setMarginTop(0).setMarginBottom(0);
                        cell.add(e);
                    }
                    if (r < headerRows) table.addHeaderCell(cell);
                    else table.addCell(cell);
                }
            }
            return table;
        }

        private static TextAlignment align(DocumentRenderModel.Align align) {
            return switch (align) {
                case CENTER -> TextAlignment.CENTER;
                case RIGHT -> TextAlignment.RIGHT;
                case JUSTIFY -> TextAlignment.JUSTIFIED;
                default -> TextAlignment.LEFT;
            };
        }
    }

    private static boolean has(String s) {
        return s != null && !s.isBlank();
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
}
