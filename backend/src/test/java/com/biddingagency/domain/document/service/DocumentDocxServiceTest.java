package com.biddingagency.domain.document.service;

import com.biddingagency.TestHelper;
import com.biddingagency.TestPdfs;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.ClientDocument;
import com.biddingagency.domain.bid.repository.ClientDocumentRepository;
import com.biddingagency.domain.compliance.entity.FulfillmentStatus;
import com.biddingagency.domain.compliance.entity.FulfillmentType;
import com.biddingagency.domain.compliance.entity.RequirementFulfillmentMap;
import com.biddingagency.domain.compliance.repository.RequirementFulfillmentMapRepository;
import com.biddingagency.domain.document.DocumentExportException;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.format.SubmissionFormatService;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.reading.service.DocumentReadingService.StoredFile;
import com.biddingagency.domain.setting.service.SystemSettingService;
import com.biddingagency.integration.storage.StorageService;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTText;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.biddingagency.domain.document.render.TipTapJson.doc;
import static com.biddingagency.domain.document.render.TipTapJson.evidencePages;
import static com.biddingagency.domain.document.render.TipTapJson.heading;
import static com.biddingagency.domain.document.render.TipTapJson.paragraph;
import static com.biddingagency.domain.document.render.TipTapJson.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.BDDMockito.given;

/**
 * TC-DOC-571 ~ 575: 문서 서식대로 그린 고쳐 쓰기용 Word 파일 (CR-173 4회차, BIZ-153)
 * TC-DOC-615: 필수 서류의 처음 붙임 줄은 전체 쪽 범위 (CR-210 8차, BIZ-137)
 * TC-DOC-628: 평가받는 문서의 표지, 목차, 간지는 문서 PDF 와 같다 (CR-210 11차, BIZ-153)
 */
@ExtendWith(MockitoExtension.class)
class DocumentDocxServiceTest {

    @Mock private BidDocumentService bidDocumentService;
    @Mock private DocumentVersionService documentVersionService;
    @Mock private DocumentReadingService readingService;
    @Mock private StorageService storageService;
    @Mock private SystemSettingService systemSettingService;
    @Mock private RequirementFulfillmentMapRepository fulfillmentMapRepository;
    @Mock private ClientDocumentRepository clientDocumentRepository;

    private DocumentDocxService service;
    private DocumentPdfService pdfService;
    private final UUID documentId = UUID.randomUUID();
    private final UUID clientDocumentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        DocumentPagesService pages = new DocumentPagesService(readingService, storageService, 20);
        DocumentExportSource source = new DocumentExportSource(bidDocumentService, documentVersionService, pages,
                new SubmissionFormatService(systemSettingService),
                new RequiredClientDocuments(fulfillmentMapRepository, clientDocumentRepository),
                Clock.systemDefaultZone());
        pdfService = new DocumentPdfService(source, pages);
        service = new DocumentDocxService(source, pdfService);
    }

    /** 본문 그리기만 보는 시험은 평가받지 않는 문서라 표지, 목차, 간지가 없다 */
    private void givenVersion(Map<String, Object> format, Map<String, Object> content) {
        givenVersion(DocumentType.COMPANY_PROFILE, format, content);
    }

    private void givenVersion(DocumentType type, Map<String, Object> format, Map<String, Object> content) {
        BidDocument doc = TestHelper.withId(BidDocument.builder().documentType(type).build(), documentId);
        doc.replaceSubmissionFormat(format);
        given(bidDocumentService.findById(documentId)).willReturn(doc);
        given(documentVersionService.getLatestVersion(documentId)).willReturn(
                BidDocumentVersion.builder().document(doc).versionNo(1).contentJson(content).build());
    }

    private XWPFDocument export() throws IOException {
        return new XWPFDocument(new ByteArrayInputStream(service.export(documentId).content()));
    }

    private static boolean allBold(XWPFParagraph p) {
        return !p.getRuns().isEmpty() && p.getRuns().stream().allMatch(XWPFRun::isBold);
    }

    @Test
    @DisplayName("TC-DOC-571 Word_제목과표")
    void Word_제목과표() throws IOException {
        givenVersion(Map.of(), doc(heading(1, "1. Technical Approach"), heading(2, "1.1 Staffing"),
                table(List.of("Role", "Name"), List.of("PM", "Kim"), List.of("QC", "Lee"))));

        try (XWPFDocument docx = export()) {
            XWPFTable t = docx.getTables().get(0);
            long boldHeadings = docx.getParagraphs().stream()
                    .filter(p -> !p.getText().isBlank()).filter(DocumentDocxServiceTest::allBold).count();
            boolean headerBold = t.getRow(0).getTableCells().stream()
                    .allMatch(c -> c.getParagraphs().stream().allMatch(DocumentDocxServiceTest::allBold));
            assertThat(List.<Object>of(boldHeadings, docx.getTables().size(), t.getNumberOfRows(), headerBold))
                    .containsExactly(2L, 1, 3, true);
        }
    }

    @Test
    @DisplayName("TC-DOC-572 Word_글꼴이름원래")
    void Word_글꼴이름원래() throws IOException {
        givenVersion(Map.of("bodyFont", "TIMES_NEW_ROMAN", "bodyFontPt", 12), doc(paragraph("Body text")));

        try (XWPFDocument docx = export()) {
            XWPFRun run = docx.getParagraphs().get(0).getRuns().get(0);
            assertThat(List.<Object>of(run.getFontFamily(), run.getFontSizeAsDouble()))
                    .containsExactly("Times New Roman", 12.0);
        }
    }

    @Test
    @DisplayName("TC-DOC-573 Word_용지와여백")
    void Word_용지와여백() throws IOException {
        givenVersion(Map.of("pageSize", "LETTER", "marginsInch", Map.of("top", 1.0, "bottom", 1.0, "left", 1.0,
                "right", 1.0)), doc(paragraph("Body text")));

        try (XWPFDocument docx = export()) {
            CTPageSz size = docx.getDocument().getBody().getSectPr().getPgSz();
            CTPageMar mar = docx.getDocument().getBody().getSectPr().getPgMar();
            assertThat(List.of(size.getW().toString(), size.getH().toString(), mar.getTop().toString(),
                    mar.getBottom().toString(), mar.getLeft().toString(), mar.getRight().toString()))
                    .containsExactly("12240", "15840", "1440", "1440", "1440", "1440");
        }
    }

    @Test
    @DisplayName("TC-DOC-574 Word_붙임자리한줄")
    void Word_붙임자리한줄() throws IOException {
        givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "reg.pdf", 2, 3)));
        given(readingService.storedFile(clientDocumentId))
                .willReturn(Optional.of(new StoredFile("reg.pdf", "application/pdf", "bid/reg.pdf")));
        given(storageService.load("bid/reg.pdf")).willReturn(TestPdfs.pages("first", "second", "third"));

        try (XWPFDocument docx = export()) {
            List<String> texts = docx.getParagraphs().stream().map(XWPFParagraph::getText)
                    .filter(t -> !t.isBlank()).toList();
            assertThat(List.<Object>of(texts, docx.getAllPictures().size()))
                    .containsExactly(List.of("Intro", "Attachment: reg.pdf (pages 2-3)"), 0);
        }
    }

    @Test
    @DisplayName("TC-DOC-575 Word_붙임못찾음_거부")
    void Word_붙임못찾음_거부() {
        givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "reg.pdf", 2, 3)));
        given(readingService.storedFile(clientDocumentId)).willReturn(Optional.empty());

        DocumentExportException e = catchThrowableOfType(() -> service.export(documentId), DocumentExportException.class);

        assertThat(e.getAttachments()).containsExactly("reg.pdf 2~3쪽: 서류 파일을 찾지 못했습니다");
    }

    @Test
    @DisplayName("IT-10-159 4 TC-DOC-615 Word_필수서류_첫줄전체범위")
    void Word_필수서류_첫줄전체범위() throws IOException {
        BidRequest bid = TestHelper.withId(BidRequest.builder().build());
        BidDocument doc = TestHelper.withId(BidDocument.builder().bidRequest(bid)
                .documentType(DocumentType.COMPANY_PROFILE).build(), documentId);
        doc.replaceSubmissionFormat(Map.of());
        given(bidDocumentService.findById(documentId)).willReturn(doc);
        given(documentVersionService.getLatestVersion(documentId)).willReturn(BidDocumentVersion.builder().document(doc)
                .versionNo(1).contentJson(doc(paragraph("Intro"), evidencePages(clientDocumentId, "req.pdf", 2, 3),
                        paragraph("Middle"), evidencePages(clientDocumentId, "req.pdf", 4, 4))).build());
        ClientDocument req = TestHelper.withId(ClientDocument.builder().fileName("req.pdf").pageCount(5)
                .contentSha256("aaa").build(), clientDocumentId);
        given(fulfillmentMapRepository.findByBidRequestId(bid.getId())).willReturn(List.of(RequirementFulfillmentMap
                .builder().bidRequest(bid).fulfillmentType(FulfillmentType.CLIENT_DOCUMENT).clientDocument(req)
                .status(FulfillmentStatus.FULFILLED).build()));
        given(clientDocumentRepository.findAllById(org.mockito.ArgumentMatchers.any())).willReturn(List.of(req));
        given(readingService.storedFile(clientDocumentId))
                .willReturn(Optional.of(new StoredFile("req.pdf", "application/pdf", "bid/req.pdf")));
        given(storageService.load("bid/req.pdf")).willReturn(TestPdfs.pages("p1", "p2", "p3", "p4", "p5"));

        try (XWPFDocument docx = export()) {
            List<String> texts = docx.getParagraphs().stream().map(XWPFParagraph::getText)
                    .filter(t -> !t.isBlank()).toList();
            assertThat(texts).containsExactly("Intro", "Attachment: req.pdf (pages 1-5)", "Middle",
                    "Attachment: req.pdf (page 4)");
        }
    }

    @Test
    @DisplayName("TC-DOC-628 Word_표지목차간지_PDF와같음")
    void Word_표지목차간지_PDF와같음() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of(), doc(DocumentPdfServiceTest.twoChapters()));
        List<String> pdfToc = DocumentPdfServiceTest.tocLines(
                        TestPdfs.texts(pdfService.export(documentId).content()).subList(1, 2)).stream()
                .map(e -> e.getKey() + "\t" + e.getValue()).toList();

        try (XWPFDocument docx = export()) {
            List<XWPFParagraph> paragraphs = docx.getParagraphs();
            List<String> instr = paragraphs.stream().flatMap(p -> p.getCTP().getRList().stream())
                    .flatMap(r -> r.getInstrTextList().stream()).map(CTText::getStringValue).toList();
            List<String> entries = paragraphs.stream().filter(p -> p.getCTP().getRList().stream()
                            .flatMap(r -> r.getInstrTextList().stream()).anyMatch(t -> t.getStringValue().contains("PAGEREF")))
                    .map(XWPFParagraph::getText).toList();
            List<String> outline = paragraphs.stream()
                    .filter(p -> p.getCTP().isSetPPr() && p.getCTP().getPPr().isSetOutlineLvl())
                    .map(p -> p.getCTP().getPPr().getOutlineLvl().getVal() + " " + p.getText()).toList();
            List<Integer> chapterBefore = paragraphs.stream()
                    .filter(p -> p.getCTP().isSetPPr() && p.getCTP().getPPr().isSetOutlineLvl()
                            && p.getCTP().getPPr().getOutlineLvl().getVal().intValue() == 0)
                    .map(XWPFParagraph::getSpacingBefore).toList();

            List<CTSectPr> sections = new ArrayList<>();
            List<String> firstLines = new ArrayList<>();
            boolean opened = true;
            for (IBodyElement element : docx.getBodyElements()) {
                if (!(element instanceof XWPFParagraph p)) continue;
                if (opened && !p.getText().isBlank()) {
                    firstLines.add(p.getText());
                    opened = false;
                }
                if (p.getCTP().isSetPPr() && p.getCTP().getPPr().isSetSectPr()) {
                    sections.add(p.getCTP().getPPr().getSectPr());
                    opened = true;
                }
            }
            sections.add(docx.getDocument().getBody().getSectPr());
            List<String> firstFooters = sections.stream().filter(CTSectPr::isSetTitlePg)
                    .map(s -> new XWPFHeaderFooterPolicy(docx, s).getFirstPageFooter().getText().strip()).toList();

            assertThat(instr).anyMatch(i -> i.contains("TOC \\o \"1-2\""));
            assertThat(List.of(pdfToc.size(), entries)).containsExactly(6, pdfToc);
            assertThat(outline).containsExactly("0 1. Technical Approach", "1 1.1 Staffing", "1 1.2 Schedule",
                    "0 2. Management Plan", "1 2.1 Quality Control", "1 2.2 Safety");
            assertThat(firstLines).containsExactly("Technical Proposal", "Table of Contents", "1. Technical Approach",
                    "2. Management Plan");
            assertThat(sections.stream().map(CTSectPr::isSetTitlePg).toList()).containsExactly(true, false, true, true);
            assertThat(firstFooters).containsExactly("", "", "");
            assertThat(chapterBefore).containsExactly(0, 0);
        }
    }
}
