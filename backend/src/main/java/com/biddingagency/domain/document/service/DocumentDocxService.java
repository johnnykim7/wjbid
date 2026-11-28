package com.biddingagency.domain.document.service;

import com.biddingagency.domain.document.format.EffectiveFormat;
import com.biddingagency.domain.document.render.DocumentRenderModel;
import com.biddingagency.domain.document.render.DocumentRenderModel.Attachment;
import com.biddingagency.domain.document.render.DocumentRenderModel.Block;
import com.biddingagency.domain.document.render.DocumentRenderModel.Heading;
import com.biddingagency.domain.document.render.DocumentRenderModel.ListBlock;
import com.biddingagency.domain.document.render.DocumentRenderModel.Para;
import com.biddingagency.domain.document.render.DocumentRenderModel.Run;
import com.biddingagency.domain.document.render.DocumentRenderModel.Table;
import com.biddingagency.domain.document.render.RenderStyle;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.UnderlinePatterns;
import org.apache.poi.xwpf.usermodel.XWPFAbstractNum;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFNumbering;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.poi.xwpf.usermodel.XWPFRun.FontCharRange;
import org.apache.xmlbeans.impl.xb.xmlschema.SpaceAttribute;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAbstractNum;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBookmark;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLvl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTNum;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTNumLvl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTShd;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTabStop;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblWidth;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTText;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STFldCharType;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STJc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STShd;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTabJc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTabTlc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 문서 Word 파일 다운로드 (CR-173 4회차, BID-EDIT-003, BIZ-153). 고쳐 쓰기용이고 제출 파일은 PDF 다.
 *
 * PDF 와 같은 버전, 같은 문서 서식, 같은 노드 해석으로 그린다. 글꼴은 원래 이름을 적어 사용자 PC 의 그 글꼴로 보이고,
 * 고객 서류 붙임 자리에는 파일 이름과 쪽 범위를 한 줄로 적는다(원본 쪽은 넣지 않는다).
 * CR-210 11차: 평가받는 문서는 문서 PDF 와 같은 표지, 목차, 간지를 둔다. 목차 필드 안의 쪽 번호는 문서 PDF 목차 쪽의 번호다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentDocxService {

    public static final String CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final int TWIPS_PER_POINT = 20;
    /** Word 줄 간격 1.0 은 240 */
    private static final int LINE_UNIT = 240;
    private static final int LIST_LEVELS = 3;

    /** Word 가 기본으로 넣는 목차 필드. 개요 수준 1, 2 의 문단을 목차 줄로 센다 */
    static final String TOC_FIELD = " TOC \\o \"1-2\" \\h \\z \\u ";

    private final DocumentExportSource exportSource;
    private final DocumentPdfService pdfService;

    public record Exported(String fileName, byte[] content) {
    }

    @Transactional(readOnly = true)
    public Exported export(UUID documentId) {
        DocumentExportSource.Source source = exportSource.load(documentId);
        List<DocumentPdfService.TocLine> toc = pdfService.tableOfContents(source);
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new Writer(doc, source.format()).write(source, toc);
            doc.write(out);
            return new Exported(source.baseName() + ".docx", out.toByteArray());
        } catch (IOException e) {
            log.error("Failed to generate DOCX for document {}", documentId, e);
            throw new RuntimeException("DOCX generation failed", e);
        }
    }

    private static final class Writer {
        private final XWPFDocument doc;
        private final EffectiveFormat format;
        private final double body;
        private final XWPFNumbering numbering;
        private BigInteger bulletAbstract;
        private BigInteger decimalAbstract;

        Writer(XWPFDocument doc, EffectiveFormat format) {
            this.doc = doc;
            this.format = format;
            this.body = format.bodyFontPt();
            this.numbering = doc.createNumbering();
        }

        /**
         * 표지, 목차, 본문, 간지와 그 장은 저마다 구역이다(CR-210 11차). 구역은 새 쪽에서 시작하고, 표지와 간지는
         * 구역의 첫 쪽이라 첫 쪽 바닥글(빈 것)을 쓴다. 쪽 번호는 구역을 넘어 이어진다. 간지 뒤의 장은 같은 구역에서 쪽을 넘겨 시작한다
         */
        void write(DocumentExportSource.Source source, List<DocumentPdfService.TocLine> toc) {
            page(source.titlePage() != null || source.layout().dividers());
            if (source.titlePage() != null) {
                open(Section.COVER);
                titlePage(source.titlePage());
            }
            if (!toc.isEmpty()) {
                open(Section.TOC);
                tableOfContents(toc);
            }
            List<Block> blocks = source.blocks();
            int outlined = 0;
            for (int i = 0; i < blocks.size(); i++) {
                Block block = blocks.get(i);
                boolean pageTop = true;
                if (source.layout().dividers() && block instanceof Heading h && h.level() == 1) {
                    open(Section.DIVIDER);
                    divider(source, h, DocumentRenderModel.sectionsOf(blocks, i));
                    pageBreakNext = true;
                } else if (section == Section.COVER || section == Section.TOC) {
                    open(Section.BODY);
                } else {
                    pageTop = false;
                }
                int start = doc.getBodyElements().size();
                if (DocumentRenderModel.outlined(block)) {
                    outlined++;
                    heading((Heading) block, toc.isEmpty() ? null : outlined);
                } else {
                    block(block, 0, null);
                }
                if (pageTop && (block instanceof Heading || block instanceof Para)
                        && doc.getBodyElements().get(start) instanceof XWPFParagraph first) {
                    // 문서 PDF 는 새 쪽 머리 문단의 앞 간격을 두지 않는다. Word 가 구역 나눔이나 쪽 넘김 뒤 앞 간격을 두는지에 기대지 않는다
                    first.setSpacingBefore(0);
                }
            }
            titlePg(doc.getDocument().getBody().getSectPr(), section.firstPage);
        }

        /** 열린 구역이 담은 것. firstPage 면 구역의 첫 쪽(표지, 간지)에 쪽 번호가 없다 */
        private enum Section {
            NONE(false), COVER(true), TOC(false), BODY(false), DIVIDER(true);

            private final boolean firstPage;

            Section(boolean firstPage) {
                this.firstPage = firstPage;
            }
        }

        private Section section = Section.NONE;
        private boolean pageBreakNext;

        /** 지금 구역을 마지막 문단에서 닫고 다음 구역을 연다. 쓴 것이 없으면 닫을 구역이 없다 */
        private void open(Section next) {
            List<IBodyElement> elements = doc.getBodyElements();
            if (!elements.isEmpty()) {
                XWPFParagraph last = elements.get(elements.size() - 1) instanceof XWPFParagraph p ? p : doc.createParagraph();
                CTPPr ppr = last.getCTP().isSetPPr() ? last.getCTP().getPPr() : last.getCTP().addNewPPr();
                CTSectPr copy = (CTSectPr) doc.getDocument().getBody().getSectPr().copy();
                titlePg(copy, section.firstPage);
                ppr.setSectPr(copy);
            }
            section = next;
            pageBreakNext = false;
        }

        private static void titlePg(CTSectPr sect, boolean on) {
            if (on && !sect.isSetTitlePg()) sect.addNewTitlePg();
            if (!on && sect.isSetTitlePg()) sect.unsetTitlePg();
        }

        private void page(boolean firstPages) {
            CTSectPr sect = doc.getDocument().getBody().isSetSectPr()
                    ? doc.getDocument().getBody().getSectPr() : doc.getDocument().getBody().addNewSectPr();
            CTPageSz size = sect.isSetPgSz() ? sect.getPgSz() : sect.addNewPgSz();
            size.setW(BigInteger.valueOf(format.pageSize().widthTwip()));
            size.setH(BigInteger.valueOf(format.pageSize().heightTwip()));
            CTPageMar mar = sect.isSetPgMar() ? sect.getPgMar() : sect.addNewPgMar();
            mar.setTop(twips(format.marginTopInch()));
            mar.setBottom(twips(format.marginBottomInch()));
            mar.setLeft(twips(format.marginLeftInch()));
            mar.setRight(twips(format.marginRightInch()));
            BigInteger footerDistance = twips(format.marginBottomInch() / 2);
            mar.setFooter(footerDistance);
            mar.setHeader(footerDistance);

            XWPFFooter footer = doc.createFooter(HeaderFooterType.DEFAULT);
            XWPFParagraph p = footer.createParagraph();
            p.setAlignment(ParagraphAlignment.CENTER);
            double footerPt = RenderStyle.footerPt(format);
            text(p, "Page ", footerPt);
            field(p, "PAGE", footerPt);
            text(p, " of ", footerPt);
            field(p, "NUMPAGES", footerPt);
            if (firstPages) {
                // 표지와 간지(구역의 첫 쪽)에는 쪽 번호를 두지 않는다. PDF 와 같다
                doc.createFooter(HeaderFooterType.FIRST).createParagraph();
            }
        }

        /** 장 제목과 절 제목은 개요 수준(0, 1)을 달아 Word 가 목차를 다시 셀 수 있게 하고, 목차 줄이 가리키는 책갈피를 둔다 */
        private void heading(Heading h, Integer bookmark) {
            XWPFParagraph p = headingParagraph(h);
            CTPPr ppr = p.getCTP().isSetPPr() ? p.getCTP().getPPr() : p.getCTP().addNewPPr();
            ppr.addNewOutlineLvl().setVal(BigInteger.valueOf(h.level() - 1L));
            if (bookmark == null) {
                runs(p, h.runs(), true, RenderStyle.headingPt(format, h.level()));
                return;
            }
            CTBookmark start = p.getCTP().addNewBookmarkStart();
            start.setId(BigInteger.valueOf(bookmark));
            start.setName(bookmarkName(bookmark));
            runs(p, h.runs(), true, RenderStyle.headingPt(format, h.level()));
            p.getCTP().addNewBookmarkEnd().setId(BigInteger.valueOf(bookmark));
        }

        private XWPFParagraph headingParagraph(Heading h) {
            XWPFParagraph p = newParagraph();
            spacing(p, body * RenderStyle.HEADING_BEFORE_RATIO, body * RenderStyle.HEADING_AFTER_RATIO);
            p.setKeepNext(true);
            return p;
        }

        private static String bookmarkName(int n) {
            return String.format("_Toc%08d", n);
        }

        /** 본문 문단. 간지 뒤 첫 문단은 쪽을 넘겨 시작한다 */
        private XWPFParagraph newParagraph() {
            XWPFParagraph p = doc.createParagraph();
            if (pageBreakNext) {
                p.setPageBreak(true);
                pageBreakNext = false;
            }
            return p;
        }

        /**
         * 목차 (CR-210 11차, BIZ-153). Word 목차 필드 안에 문서 PDF 목차 쪽과 같은 줄과 쪽 번호를 넣는다.
         * 줄마다 쪽 번호는 제목 책갈피를 가리키는 PAGEREF 필드라 Word 에서 쪽 번호만 업데이트하면 Word 의 쪽으로 다시 센다
         */
        private void tableOfContents(List<DocumentPdfService.TocLine> lines) {
            XWPFParagraph title = doc.createParagraph();
            title.setAlignment(ParagraphAlignment.CENTER);
            spacing(title, 0, body * RenderStyle.TITLE_GAP_RATIO);
            XWPFRun run = title.createRun();
            run.setText(RenderStyle.TOC_TITLE);
            run.setBold(true);
            font(run, format.chapterFontPt());

            long textWidth = format.pageSize().widthTwip()
                    - twips(format.marginLeftInch()).longValue() - twips(format.marginRightInch()).longValue();
            for (int i = 0; i < lines.size(); i++) {
                DocumentPdfService.TocLine line = lines.get(i);
                XWPFParagraph p = doc.createParagraph();
                p.setSpacingBefore(0);
                p.setSpacingAfter((int) Math.round(body * RenderStyle.TOC_LINE_AFTER_RATIO * TWIPS_PER_POINT));
                p.setSpacingBetween(1.0, LineSpacingRule.AUTO);
                if (line.level() > 1) {
                    p.setIndentationLeft((int) Math.round(RenderStyle.LIST_INDENT_PT * TWIPS_PER_POINT));
                }
                CTPPr ppr = p.getCTP().isSetPPr() ? p.getCTP().getPPr() : p.getCTP().addNewPPr();
                CTTabStop stop = ppr.addNewTabs().addNewTab();
                stop.setVal(STTabJc.RIGHT);
                stop.setLeader(STTabTlc.DOT);
                stop.setPos(BigInteger.valueOf(textWidth));
                if (i == 0) {
                    fieldChar(p, STFldCharType.BEGIN);
                    instr(p, TOC_FIELD);
                    fieldChar(p, STFldCharType.SEPARATE);
                }
                XWPFRun text = p.createRun();
                text.setText(line.text());
                text.setBold(line.level() == 1);
                font(text, body);
                XWPFRun tab = p.createRun();
                tab.addTab();
                font(tab, body);
                fieldChar(p, STFldCharType.BEGIN);
                instr(p, " PAGEREF " + bookmarkName(i + 1) + " \\h ");
                fieldChar(p, STFldCharType.SEPARATE);
                XWPFRun number = p.createRun();
                number.setText(String.valueOf(line.page()));
                font(number, body);
                fieldChar(p, STFldCharType.END);
            }
            XWPFParagraph end = doc.createParagraph();
            spacing(end, 0, 0);
            fieldChar(end, STFldCharType.END);
        }

        private void fieldChar(XWPFParagraph p, STFldCharType.Enum type) {
            p.createRun().getCTR().addNewFldChar().setFldCharType(type);
        }

        private void instr(XWPFParagraph p, String instr) {
            CTText text = p.createRun().getCTR().addNewInstrText();
            text.setStringValue(instr);
            text.setSpace(SpaceAttribute.Space.PRESERVE);
        }

        /** 간지 (CR-210 11차). PDF 간지와 같은 글이다 */
        private void divider(DocumentExportSource.Source source, Heading chapter, List<String> sections) {
            XWPFParagraph spacer = doc.createParagraph();
            spacer.setSpacingBefore((int) Math.round((RenderStyle.TITLE_TOP_INCH - format.marginTopInch())
                    * EffectiveFormat.TWIPS_PER_INCH));
            titleLine(DocumentRenderModel.text(chapter), body + RenderStyle.TITLE_NAME_STEP_PT, true);
            for (String s : sections) {
                XWPFParagraph p = titleLine(s, body, false);
                spacing(p, 0, body * RenderStyle.DIVIDER_SECTION_GAP_RATIO);
            }
            String notice = source.titlePage() == null ? null : source.titlePage().title();
            if (has(notice)) {
                XWPFParagraph p = titleLine(notice, body, false);
                spacing(p, body * RenderStyle.TITLE_GAP_RATIO, 0);
            }
        }

        private void text(XWPFParagraph p, String text, double size) {
            XWPFRun run = p.createRun();
            run.setText(text);
            font(run, size);
        }

        private void field(XWPFParagraph p, String instr, double size) {
            var fld = p.getCTP().addNewFldSimple();
            fld.setInstr(instr);
            var r = fld.addNewR();
            r.addNewT().setStringValue("1");
            var rPr = r.addNewRPr();
            var fonts = rPr.addNewRFonts();
            fonts.setAscii(format.bodyFont().wordName());
            fonts.setHAnsi(format.bodyFont().wordName());
            long halfPoints = Math.round(size * 2);
            rPr.addNewSz().setVal(BigInteger.valueOf(halfPoints));
        }

        private void titlePage(DocumentExportSource.TitlePage t) {
            XWPFParagraph spacer = doc.createParagraph();
            spacer.setSpacingBefore((int) Math.round((RenderStyle.TITLE_TOP_INCH - format.marginTopInch())
                    * EffectiveFormat.TWIPS_PER_INCH));
            double line = body + RenderStyle.TITLE_LINE_STEP_PT;
            titleLine(t.documentName(), body + RenderStyle.TITLE_NAME_STEP_PT, true);
            if (has(t.solicitationNumber())) titleLine("Solicitation Number: " + t.solicitationNumber(), line, false);
            if (has(t.title())) titleLine(t.title(), line, false);
            if (has(t.companyName())) titleLine("Submitted by: " + t.companyName(), line, false);
            titleLine(t.date(), line, false);
        }

        private XWPFParagraph titleLine(String text, double size, boolean bold) {
            XWPFParagraph p = doc.createParagraph();
            p.setAlignment(ParagraphAlignment.CENTER);
            spacing(p, 0, body * RenderStyle.TITLE_GAP_RATIO);
            XWPFRun run = p.createRun();
            run.setText(text);
            run.setBold(bold);
            font(run, size);
            return p;
        }

        private void block(Block block, int depth, ListContext list) {
            if (block instanceof Heading h) {
                XWPFParagraph p = doc.createParagraph();
                spacing(p, body * RenderStyle.HEADING_BEFORE_RATIO, body * RenderStyle.HEADING_AFTER_RATIO);
                p.setKeepNext(true);
                runs(p, h.runs(), true, RenderStyle.headingPt(format, h.level()));
                return;
            }
            if (block instanceof Para para) {
                XWPFParagraph p = doc.createParagraph();
                p.setAlignment(align(para.align()));
                spacing(p, 0, list == null ? body * RenderStyle.PARAGRAPH_AFTER_RATIO : 0);
                if (list != null) list.apply(p);
                runs(p, para.runs(), false, body);
                return;
            }
            if (block instanceof ListBlock l) {
                list(l, depth);
                return;
            }
            if (block instanceof Table t) {
                table(t);
                return;
            }
            Attachment a = (Attachment) block;
            XWPFParagraph p = doc.createParagraph();
            spacing(p, 0, body * RenderStyle.PARAGRAPH_AFTER_RATIO);
            runs(p, List.of(new Run(RenderStyle.attachmentLine(a.fileName(), a.pageFrom(), a.pageTo()),
                    false, false, false, false)), false, body);
        }

        private void runs(XWPFParagraph p, List<Run> runs, boolean bold, double size) {
            for (Run r : runs) {
                XWPFRun run = p.createRun();
                if (r.lineBreak()) {
                    run.addBreak();
                    continue;
                }
                run.setText(r.text());
                run.setBold(bold || r.bold());
                run.setItalic(r.italic());
                if (r.underline()) run.setUnderline(UnderlinePatterns.SINGLE);
                font(run, size);
            }
        }

        private void font(XWPFRun run, double size) {
            run.setFontFamily(format.bodyFont().wordName(), FontCharRange.ascii);
            run.setFontFamily(format.bodyFont().wordName(), FontCharRange.hAnsi);
            run.setFontFamily(RenderStyle.KOREAN_FAMILY, FontCharRange.eastAsia);
            run.setFontSize(size);
        }

        private void spacing(XWPFParagraph p, double beforePt, double afterPt) {
            p.setSpacingBefore((int) Math.round(beforePt * TWIPS_PER_POINT));
            p.setSpacingAfter((int) Math.round(afterPt * TWIPS_PER_POINT));
            p.setSpacingBetween(format.lineSpacing(), LineSpacingRule.AUTO);
        }

        /** 목록 하나에 번호 매김 하나. 번호 목록은 목록마다 1(또는 시작 번호)부터 센다 */
        private record ListContext(BigInteger numId, int level) {
            void apply(XWPFParagraph p) {
                p.setNumID(numId);
                p.setNumILvl(BigInteger.valueOf(level));
            }
        }

        private void list(ListBlock l, int depth) {
            BigInteger numId = numbering.addNum(l.ordered() ? decimalAbstract() : bulletAbstract());
            if (l.ordered() && l.start() != 1) {
                CTNum num = numbering.getNum(numId).getCTNum();
                CTNumLvl override = num.addNewLvlOverride();
                override.setIlvl(BigInteger.ZERO);
                override.addNewStartOverride().setVal(BigInteger.valueOf(l.start()));
            } else if (l.ordered()) {
                CTNum num = numbering.getNum(numId).getCTNum();
                CTNumLvl override = num.addNewLvlOverride();
                override.setIlvl(BigInteger.ZERO);
                override.addNewStartOverride().setVal(BigInteger.ONE);
            }
            ListContext ctx = new ListContext(numId, Math.min(depth, LIST_LEVELS - 1));
            for (List<Block> item : l.items()) {
                boolean first = true;
                for (Block b : item) {
                    List<Run> runs = b instanceof Para p ? p.runs() : b instanceof Heading h ? h.runs() : null;
                    if (runs == null) {
                        block(b, depth + 1, null);
                    } else if (first) {
                        block(new Para(runs, DocumentRenderModel.Align.LEFT), depth, ctx);
                    } else {
                        // 항목 안 둘째 문단은 번호 없이 항목 글 자리에 맞춘다
                        XWPFParagraph p = doc.createParagraph();
                        spacing(p, 0, 0);
                        p.setIndentationLeft((int) Math.round(RenderStyle.LIST_INDENT_PT * (ctx.level() + 1)
                                * TWIPS_PER_POINT));
                        runs(p, runs, false, body);
                    }
                    first = false;
                }
            }
            XWPFParagraph after = doc.getParagraphs().isEmpty() ? null : doc.getParagraphs().get(doc.getParagraphs().size() - 1);
            if (after != null && depth == 0) {
                after.setSpacingAfter((int) Math.round(body * RenderStyle.PARAGRAPH_AFTER_RATIO * TWIPS_PER_POINT));
            }
        }

        private BigInteger bulletAbstract() {
            if (bulletAbstract == null) bulletAbstract = abstractNum(false);
            return bulletAbstract;
        }

        private BigInteger decimalAbstract() {
            if (decimalAbstract == null) decimalAbstract = abstractNum(true);
            return decimalAbstract;
        }

        private BigInteger abstractNum(boolean ordered) {
            CTAbstractNum ct = CTAbstractNum.Factory.newInstance();
            BigInteger id = BigInteger.valueOf(numbering.getAbstractNums().size() + 1L);
            ct.setAbstractNumId(id);
            for (int level = 0; level < LIST_LEVELS; level++) {
                CTLvl lvl = ct.addNewLvl();
                lvl.setIlvl(BigInteger.valueOf(level));
                lvl.addNewStart().setVal(BigInteger.ONE);
                lvl.addNewNumFmt().setVal(ordered ? STNumberFormat.DECIMAL : STNumberFormat.BULLET);
                lvl.addNewLvlText().setVal(ordered ? "%" + (level + 1) + "." : RenderStyle.BULLET);
                lvl.addNewLvlJc().setVal(STJc.LEFT);
                var ind = lvl.addNewPPr().addNewInd();
                int indent = (int) Math.round(RenderStyle.LIST_INDENT_PT * (level + 1) * TWIPS_PER_POINT);
                ind.setLeft(BigInteger.valueOf(indent));
                ind.setHanging(BigInteger.valueOf(Math.round(RenderStyle.LIST_INDENT_PT * TWIPS_PER_POINT)));
                if (!ordered) {
                    var fonts = lvl.addNewRPr().addNewRFonts();
                    fonts.setAscii(format.bodyFont().wordName());
                    fonts.setHAnsi(format.bodyFont().wordName());
                }
            }
            return numbering.addAbstractNum(new XWPFAbstractNum(ct, numbering));
        }

        /**
         * 칸 합침은 가로는 gridSpan, 세로는 vMerge 로 적는다. 세로로 합친 칸은 아래 줄마다 이어지는 빈 칸을 둔다
         */
        private void table(Table t) {
            int columns = t.columns();
            List<int[]> occupied = new ArrayList<>(); // 줄마다 열이 위 칸의 세로 합침으로 남은 줄 수
            List<List<Placed>> grid = new ArrayList<>();
            for (int r = 0; r < t.rows().size(); r++) {
                if (occupied.size() <= r) occupied.add(new int[columns]);
                List<Placed> placed = new ArrayList<>();
                int col = 0;
                for (DocumentRenderModel.Cell c : t.rows().get(r).cells()) {
                    while (col < columns && occupied.get(r)[col] > 0) {
                        placed.add(new Placed(null, col, 1, true));
                        col++;
                    }
                    if (col >= columns) break;
                    int span = Math.min(c.colspan(), columns - col);
                    placed.add(new Placed(c, col, span, false));
                    for (int k = 1; k < c.rowspan(); k++) {
                        while (occupied.size() <= r + k) occupied.add(new int[columns]);
                        for (int j = col; j < col + span; j++) occupied.get(r + k)[j] = 1;
                    }
                    col += span;
                }
                while (col < columns) {
                    placed.add(new Placed(null, col, 1, occupied.get(r)[col] > 0));
                    col++;
                }
                grid.add(placed);
            }

            XWPFTable table = doc.createTable(grid.size(), 1);
            CTTblPr tblPr = table.getCTTbl().getTblPr() == null ? table.getCTTbl().addNewTblPr() : table.getCTTbl().getTblPr();
            CTTblWidth width = tblPr.isSetTblW() ? tblPr.getTblW() : tblPr.addNewTblW();
            long textWidth = format.pageSize().widthTwip()
                    - twips(format.marginLeftInch()).longValue() - twips(format.marginRightInch()).longValue();
            long columnWidth = textWidth / columns;
            width.setType(STTblWidth.DXA);
            width.setW(BigInteger.valueOf(columnWidth * columns));
            var tblGrid = table.getCTTbl().getTblGrid() == null ? table.getCTTbl().addNewTblGrid() : table.getCTTbl().getTblGrid();
            while (tblGrid.sizeOfGridColArray() > 0) tblGrid.removeGridCol(0);
            for (int c = 0; c < columns; c++) {
                tblGrid.addNewGridCol().setW(BigInteger.valueOf(columnWidth));
            }
            int cellMargin = (int) Math.round(RenderStyle.CELL_PADDING_PT * TWIPS_PER_POINT);
            table.setCellMargins(cellMargin, cellMargin, cellMargin, cellMargin);
            int borderEighths = (int) Math.round(RenderStyle.TABLE_BORDER_PT * 8);
            table.setTopBorder(XWPFTable.XWPFBorderType.SINGLE, borderEighths, 0, "000000");
            table.setBottomBorder(XWPFTable.XWPFBorderType.SINGLE, borderEighths, 0, "000000");
            table.setLeftBorder(XWPFTable.XWPFBorderType.SINGLE, borderEighths, 0, "000000");
            table.setRightBorder(XWPFTable.XWPFBorderType.SINGLE, borderEighths, 0, "000000");
            table.setInsideHBorder(XWPFTable.XWPFBorderType.SINGLE, borderEighths, 0, "000000");
            table.setInsideVBorder(XWPFTable.XWPFBorderType.SINGLE, borderEighths, 0, "000000");

            double size = format.tableFontPt();
            for (int r = 0; r < grid.size(); r++) {
                XWPFTableRow row = table.getRow(r);
                boolean headerRow = t.rows().get(r).header();
                if (headerRow) row.setRepeatHeader(true);
                List<Placed> placed = grid.get(r);
                for (int i = 0; i < placed.size(); i++) {
                    XWPFTableCell cell = i == 0 ? row.getCell(0) : row.addNewTableCell();
                    Placed p = placed.get(i);
                    CTTcPr tcPr = cell.getCTTc().isSetTcPr() ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
                    CTTblWidth tcW = tcPr.isSetTcW() ? tcPr.getTcW() : tcPr.addNewTcW();
                    tcW.setType(STTblWidth.DXA);
                    tcW.setW(BigInteger.valueOf(columnWidth * p.span()));
                    if (p.span() > 1) tcPr.addNewGridSpan().setVal(BigInteger.valueOf(p.span()));
                    if (p.continued()) {
                        tcPr.addNewVMerge().setVal(STMerge.CONTINUE);
                    } else if (p.cell() != null && p.cell().rowspan() > 1) {
                        tcPr.addNewVMerge().setVal(STMerge.RESTART);
                    }
                    XWPFParagraph first = cell.getParagraphs().get(0);
                    spacing(first, 0, 0);
                    if (p.cell() == null) continue;
                    if (p.cell().header()) {
                        CTShd shd = tcPr.addNewShd();
                        shd.setVal(STShd.CLEAR);
                        shd.setColor("auto");
                        shd.setFill(RenderStyle.headerGrayHex());
                    }
                    cellBlocks(cell, first, p.cell(), size);
                }
            }
            XWPFParagraph after = doc.createParagraph();
            spacing(after, 0, body * RenderStyle.PARAGRAPH_AFTER_RATIO);
        }

        private record Placed(DocumentRenderModel.Cell cell, int column, int span, boolean continued) {
        }

        /** 칸 안은 문단만 그린다. 칸 안의 목록과 제목은 문단으로, 칸 안의 표는 글만 살린다 */
        private void cellBlocks(XWPFTableCell cell, XWPFParagraph first, DocumentRenderModel.Cell c, double size) {
            List<List<Run>> paragraphs = new ArrayList<>();
            List<DocumentRenderModel.Align> aligns = new ArrayList<>();
            flatten(c.blocks(), paragraphs, aligns);
            for (int i = 0; i < paragraphs.size(); i++) {
                XWPFParagraph p = i == 0 ? first : cell.addParagraph();
                spacing(p, 0, 0);
                p.setAlignment(align(aligns.get(i)));
                runs(p, paragraphs.get(i), c.header(), size);
            }
        }

        private void flatten(List<Block> blocks, List<List<Run>> out, List<DocumentRenderModel.Align> aligns) {
            for (Block b : blocks) {
                if (b instanceof Para p) {
                    out.add(p.runs());
                    aligns.add(p.align());
                } else if (b instanceof Heading h) {
                    out.add(h.runs().stream().map(r -> new Run(r.text(), true, r.italic(), r.underline(), r.lineBreak()))
                            .toList());
                    aligns.add(DocumentRenderModel.Align.LEFT);
                } else if (b instanceof ListBlock l) {
                    int n = l.start();
                    for (List<Block> item : l.items()) {
                        List<List<Run>> inner = new ArrayList<>();
                        List<DocumentRenderModel.Align> innerAligns = new ArrayList<>();
                        flatten(item, inner, innerAligns);
                        String mark = l.ordered() ? (n++) + ". " : RenderStyle.BULLET + " ";
                        for (int i = 0; i < inner.size(); i++) {
                            List<Run> runs = new ArrayList<>();
                            if (i == 0) runs.add(new Run(mark, false, false, false, false));
                            runs.addAll(inner.get(i));
                            out.add(runs);
                            aligns.add(DocumentRenderModel.Align.LEFT);
                        }
                    }
                } else if (b instanceof Table t) {
                    for (DocumentRenderModel.Row row : t.rows()) {
                        for (DocumentRenderModel.Cell cell : row.cells()) {
                            flatten(cell.blocks(), out, aligns);
                        }
                    }
                } else if (b instanceof Attachment a) {
                    out.add(List.of(new Run(RenderStyle.attachmentLine(a.fileName(), a.pageFrom(), a.pageTo()),
                            false, false, false, false)));
                    aligns.add(DocumentRenderModel.Align.LEFT);
                }
            }
        }

        private static ParagraphAlignment align(DocumentRenderModel.Align align) {
            return switch (align) {
                case CENTER -> ParagraphAlignment.CENTER;
                case RIGHT -> ParagraphAlignment.RIGHT;
                case JUSTIFY -> ParagraphAlignment.BOTH;
                default -> ParagraphAlignment.LEFT;
            };
        }

        private static BigInteger twips(double inch) {
            return BigInteger.valueOf(Math.round(inch * EffectiveFormat.TWIPS_PER_INCH));
        }

        private static boolean has(String s) {
            return s != null && !s.isBlank();
        }
    }
}
