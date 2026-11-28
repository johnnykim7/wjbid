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
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.reading.service.DocumentReadingService.StoredFile;
import com.biddingagency.domain.setting.service.SystemSettingService;
import com.biddingagency.integration.storage.StorageService;
import com.itextpdf.kernel.geom.Rectangle;
import com.itextpdf.kernel.geom.Vector;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.EventType;
import com.itextpdf.kernel.pdf.canvas.parser.PdfCanvasProcessor;
import com.itextpdf.kernel.pdf.canvas.parser.data.IEventData;
import com.itextpdf.kernel.pdf.canvas.parser.data.TextRenderInfo;
import com.itextpdf.kernel.pdf.canvas.parser.listener.IEventListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static com.biddingagency.domain.document.render.TipTapJson.doc;
import static com.biddingagency.domain.document.render.TipTapJson.evidencePages;
import static com.biddingagency.domain.document.render.TipTapJson.heading;
import static com.biddingagency.domain.document.render.TipTapJson.paragraph;
import static com.biddingagency.domain.document.render.TipTapJson.table;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.BDDMockito.given;

/**
 * TC-DOC-480 ~ 482, 502: 문서 PDF 의 붙임 자리에 고객 서류 원본 쪽 (CR-173 2회차, BIZ-137)
 * TC-DOC-559, 560, 561, 564 ~ 570, 576 ~ 580: 문서 서식대로 그린 문서 PDF (CR-173 4회차, BIZ-153)
 * TC-DOC-608 ~ 610: 같은 고객 서류 쪽은 한 문서 PDF 에 한 번만 잇기 (CR-210 7차, BIZ-137)
 * TC-DOC-611 ~ 614: 필수 서류는 처음 붙임 자리에 전체 (CR-210 8차, BIZ-137)
 * TC-DOC-616 ~ 623, 625 ~ 627: 평가받는 문서의 표지, 목차 쪽, 장 간지 (CR-210 11차, BIZ-153)
 */
@ExtendWith(MockitoExtension.class)
class DocumentPdfServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final Clock CLOCK = Clock.fixed(LocalDate.of(2026, 11, 15).atStartOfDay(ZONE).toInstant(), ZONE);

    @Mock private BidDocumentService bidDocumentService;
    @Mock private DocumentVersionService documentVersionService;
    @Mock private DocumentReadingService readingService;
    @Mock private StorageService storageService;
    @Mock private SystemSettingService systemSettingService;
    @Mock private RequirementFulfillmentMapRepository fulfillmentMapRepository;
    @Mock private ClientDocumentRepository clientDocumentRepository;

    private DocumentPdfService service;
    private final UUID documentId = UUID.randomUUID();
    private final UUID clientDocumentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        DocumentPagesService pages = new DocumentPagesService(readingService, storageService, 20);
        service = new DocumentPdfService(new DocumentExportSource(bidDocumentService, documentVersionService, pages,
                new SubmissionFormatService(systemSettingService),
                new RequiredClientDocuments(fulfillmentMapRepository, clientDocumentRepository), CLOCK), pages);
    }

    private static ClientDocument clientDocument(UUID id, String fileName, Integer pageCount, String sha256) {
        return TestHelper.withId(ClientDocument.builder().fileName(fileName).pageCount(pageCount)
                .contentSha256(sha256).build(), id);
    }

    /** required 는 필수 서류 칸에 매핑된 서류, known 은 붙임이 가리키는 서류 */
    private void givenRequired(BidDocument doc, List<ClientDocument> required, List<ClientDocument> known) {
        given(fulfillmentMapRepository.findByBidRequestId(doc.getBidRequest().getId())).willReturn(required.stream()
                .map(d -> RequirementFulfillmentMap.builder().bidRequest(doc.getBidRequest())
                        .fulfillmentType(FulfillmentType.CLIENT_DOCUMENT).clientDocument(d)
                        .status(FulfillmentStatus.FULFILLED).build())
                .toList());
        given(clientDocumentRepository.findAllById(org.mockito.ArgumentMatchers.any())).willReturn(known);
    }

    private void givenContent(String fileName, int from, int to) {
        givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, fileName, from, to)));
    }

    /** 문서 서식과 버전 내용. 본문 그리기만 보는 시험은 평가받지 않는 문서라 표지, 목차 쪽, 간지가 없다 */
    private BidDocument givenVersion(Map<String, Object> format, Map<String, Object> content) {
        return givenVersion(DocumentType.COMPANY_PROFILE, format, content);
    }

    private BidDocument givenVersion(DocumentType type, Map<String, Object> format, Map<String, Object> content) {
        Opportunity opportunity = Opportunity.builder().solicitationNumber("W91QVN-26-R-0001")
                .title("Grounds Maintenance Services").build();
        BidRequest bid = TestHelper.withId(BidRequest.builder().opportunity(opportunity)
                .member(Member.builder().companyName("Sample Contractor LLC").build()).build());
        BidDocument doc = TestHelper.withId(BidDocument.builder().bidRequest(bid)
                .documentType(type).build(), documentId);
        doc.replaceSubmissionFormat(format);
        BidDocumentVersion version = BidDocumentVersion.builder().document(doc).versionNo(2).contentJson(content).build();
        given(bidDocumentService.findById(documentId)).willReturn(doc);
        given(documentVersionService.getLatestVersion(documentId)).willReturn(version);
        return doc;
    }

    private void givenClientPdf(String... pageTexts) {
        given(readingService.storedFile(clientDocumentId))
                .willReturn(Optional.of(new StoredFile("reg.pdf", "application/pdf", "bid/reg.pdf")));
        given(storageService.load("bid/reg.pdf")).willReturn(TestPdfs.pages(pageTexts));
    }

    private static Map<String, Object> margins(double inch) {
        return Map.of("top", inch, "bottom", inch, "left", inch, "right", inch);
    }

    /** 쪽 위 글 조각과 그 시작 x, 바탕선 y, 글자 크기, 글꼴 이름 */
    private record Chunk(String text, float x, float y, float size, String font) {
    }

    private static List<Chunk> chunks(byte[] pdfBytes, int pageNo) throws IOException {
        List<Chunk> out = new ArrayList<>();
        try (PdfDocument pdf = new PdfDocument(new PdfReader(new ByteArrayInputStream(pdfBytes)))) {
            new PdfCanvasProcessor(new IEventListener() {
                @Override
                public void eventOccurred(IEventData data, EventType type) {
                    if (type != EventType.RENDER_TEXT) return;
                    TextRenderInfo info = (TextRenderInfo) data;
                    Vector start = info.getBaseline().getStartPoint();
                    out.add(new Chunk(info.getText(), start.get(Vector.I1), start.get(Vector.I2), info.getFontSize(), info.getFont().getFontProgram().getFontNames().getFontName()));
                }

                @Override
                public Set<EventType> getSupportedEvents() {
                    return Set.of(EventType.RENDER_TEXT);
                }
            }).processPageContent(pdf.getPage(pageNo));
        }
        return out;
    }

    private static List<float[]> pageSizes(byte[] pdfBytes) throws IOException {
        List<float[]> sizes = new ArrayList<>();
        try (PdfDocument pdf = new PdfDocument(new PdfReader(new ByteArrayInputStream(pdfBytes)))) {
            for (int p = 1; p <= pdf.getNumberOfPages(); p++) {
                Rectangle size = pdf.getPage(p).getPageSize();
                sizes.add(new float[]{Math.round(size.getWidth()), Math.round(size.getHeight())});
            }
        }
        return sizes;
    }

    private static Map<String, Object> cellTable() {
        return table(List.of("Role", "Name"), List.of("PM", "Kim"), List.of("QC", "Lee"));
    }

    @Test
    @DisplayName("TC-DOC-480 PDF_붙임자리원본쪽")
    void PDF_붙임자리원본쪽() throws IOException {
        givenContent("reg.pdf", 2, 3);
        givenClientPdf("first", "second", "third");

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages.subList(1, pages.size())).containsExactly("second", "third");
    }

    @Test
    @DisplayName("TC-DOC-481 PDF_파일없음_409")
    void PDF_파일없음_409() {
        givenContent("reg.pdf", 2, 3);
        given(readingService.storedFile(clientDocumentId)).willReturn(Optional.empty());

        DocumentExportException e = catchThrowableOfType(() -> service.export(documentId), DocumentExportException.class);

        assertThat(e.getAttachments()).containsExactly("reg.pdf 2~3쪽: 서류 파일을 찾지 못했습니다");
    }

    @Test
    @DisplayName("TC-DOC-482 PDF_그림서류한쪽")
    void PDF_그림서류한쪽() throws IOException {
        givenContent("tax.png", 1, 1);
        given(readingService.storedFile(clientDocumentId))
                .willReturn(Optional.of(new StoredFile("tax.png", "image/png", "bid/tax.png")));
        given(storageService.load("bid/tax.png")).willReturn(TestPdfs.png());

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages).hasSize(2);
    }

    @Test
    @DisplayName("TC-DOC-502 PDF_괄호한글_그려짐")
    void PDF_괄호한글_그려짐() throws IOException {
        givenVersion(Map.of(), doc(paragraph("Construction Business Registration (건설업 등록증)")));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages.get(0)).contains("Construction Business Registration (건설업 등록증)");
    }

    @Test
    @DisplayName("TC-DOC-559 PDF_Letter용지")
    void PDF_Letter용지() throws IOException {
        givenVersion(Map.of("pageSize", "LETTER"), doc(heading(1, "1. Technical Approach"), paragraph("Body")));

        List<float[]> sizes = pageSizes(service.export(documentId).content());

        assertThat(sizes).allSatisfy(size -> assertThat(size).containsExactly(612f, 792f));
    }

    @Test
    @DisplayName("TC-DOC-560 PDF_A4용지와여백")
    void PDF_A4용지와여백() throws IOException {
        givenVersion(Map.of("pageSize", "A4", "marginsInch", margins(0.75)),
                doc(heading(1, "1. Technical Approach"), paragraph("Body text starts at the left margin.")));

        byte[] pdf = service.export(documentId).content();

        float left = (float) chunks(pdf, 1).stream().filter(c -> !c.text().isBlank())
                .mapToDouble(Chunk::x).min().orElseThrow();
        assertThat(List.of(pageSizes(pdf).get(0)[0], pageSizes(pdf).get(0)[1], (float) Math.round(left)))
                .containsExactly(595f, 842f, 54f);
    }

    @Test
    @DisplayName("TC-DOC-561 PDF_표칸글")
    void PDF_표칸글() throws IOException {
        givenVersion(Map.of(), doc(cellTable()));

        String text = TestPdfs.texts(service.export(documentId).content()).get(0);

        assertThat(text).contains("Role", "Name", "PM", "Kim", "QC", "Lee");
    }

    @Test
    @DisplayName("TC-DOC-564 PDF_쪽번호PageNofM")
    void PDF_쪽번호PageNofM() throws IOException {
        givenVersion(Map.of(), doc(IntStream.range(0, 80)
                .mapToObj(i -> paragraph("Paragraph " + i + " of the technical approach."))
                .toArray(Map[]::new)));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages).satisfiesExactly(
                p -> assertThat(p).endsWith("Page 1 of 3"),
                p -> assertThat(p).endsWith("Page 2 of 3"),
                p -> assertThat(p).endsWith("Page 3 of 3"));
    }

    @Test
    @DisplayName("TC-DOC-565 PDF_표지요구있음_첫쪽표지")
    void PDF_표지요구있음_첫쪽표지() throws IOException {
        givenVersion(Map.of("titlePageRequired", true), doc(heading(1, "1. Technical Approach"), paragraph("Body")));

        String first = TestPdfs.texts(service.export(documentId).content()).get(0);

        assertThat(first).contains("Company Profile", "W91QVN-26-R-0001", "Grounds Maintenance Services",
                "Sample Contractor LLC", "November 15, 2026");
    }

    @Test
    @DisplayName("TC-DOC-566 PDF_표지요구없음_표지없음")
    void PDF_표지요구없음_표지없음() throws IOException {
        givenVersion(Map.of(), doc(heading(1, "1. Technical Approach"), paragraph("Body")));

        String first = TestPdfs.texts(service.export(documentId).content()).get(0);

        assertThat(first).startsWith("1. Technical Approach");
    }

    @Test
    @DisplayName("TC-DOC-567 PDF_지정글꼴심음")
    void PDF_지정글꼴심음() throws IOException {
        givenVersion(Map.of("bodyFont", "ARIAL"), doc(paragraph("Construction Business Registration (건설업 등록증)")));

        List<String> fonts = chunks(service.export(documentId).content(), 1).stream().map(Chunk::font).toList();

        assertThat(List.of(fonts.stream().anyMatch(f -> f.contains("LiberationSans")),
                fonts.stream().anyMatch(f -> f.contains("NanumGothic")))).containsExactly(true, true);
    }

    @Test
    @DisplayName("TC-DOC-568 PDF_표글자최소크기")
    void PDF_표글자최소크기() throws IOException {
        givenVersion(Map.of("bodyFontPt", 12, "tableFontMinPt", 11), doc(cellTable()));

        List<Chunk> chunks = chunks(service.export(documentId).content(), 1);

        assertThat(chunks.stream().filter(c -> c.text().contains("Kim")).findFirst().orElseThrow().size())
                .isEqualTo(11f);
    }

    @Test
    @DisplayName("TC-DOC-569 PDF_표글자최소없음_본문크기")
    void PDF_표글자최소없음_본문크기() throws IOException {
        givenVersion(Map.of("bodyFontPt", 12), doc(cellTable()));

        List<Chunk> chunks = chunks(service.export(documentId).content(), 1);

        assertThat(chunks.stream().filter(c -> c.text().contains("Kim")).findFirst().orElseThrow().size())
                .isEqualTo(12f);
    }

    private float sizeOf(String word) throws IOException {
        return chunks(service.export(documentId).content(), 1).stream().filter(c -> c.text().contains(word))
                .findFirst().orElseThrow().size();
    }

    @Test
    @DisplayName("IT-10-139 5 버린본문크기_PDF기본12pt")
    void 버린본문크기_PDF기본12pt() throws IOException {
        Map<String, Object> stored = new java.util.HashMap<>(Map.of("pageSize", "LETTER"));
        stored.put("bodyFontPt", null);
        givenVersion(stored, doc(paragraph("Body text after the size was dropped.")));

        assertThat(sizeOf("Body")).isEqualTo(12f);
    }

    @Test
    @DisplayName("IT-10-140 3 서식여백_PDF본문왼쪽여백")
    void 서식여백_PDF본문왼쪽여백() throws IOException {
        givenVersion(Map.of("pageSize", "LETTER", "marginsInch", margins(0.75)),
                doc(heading(1, "1. Technical Approach"), paragraph("Body text starts at the left margin.")));

        float left = (float) chunks(service.export(documentId).content(), 1).stream().filter(c -> !c.text().isBlank())
                .mapToDouble(Chunk::x).min().orElseThrow();
        assertThat(Math.round(left)).isEqualTo(54);
    }

    @Test
    @DisplayName("IT-10-140 4 서식본문크기_PDF본문글자")
    void 서식본문크기_PDF본문글자() throws IOException {
        givenVersion(Map.of("bodyFont", "CALIBRI", "bodyFontPt", 11), doc(paragraph("Body text in the format size.")));

        assertThat(sizeOf("Body")).isEqualTo(11f);
    }

    @Test
    @DisplayName("IT-10-140 5 표글자_본문2pt작은크기와최소중큰쪽")
    void 표글자_본문2pt작은크기와최소중큰쪽() throws IOException {
        givenVersion(Map.of("bodyFontPt", 12, "tableFontMinPt", 9), doc(cellTable()));
        float smallerStep = sizeOf("Kim");
        givenVersion(Map.of("bodyFontPt", 11, "tableFontMinPt", 10), doc(cellTable()));
        float largerMin = sizeOf("Kim");

        assertThat(List.of(smallerStep, largerMin)).containsExactly(10f, 10f);
    }

    @Test
    @DisplayName("TC-DOC-570 PDF_붙임원본쪽이음")
    void PDF_붙임원본쪽이음() throws IOException {
        givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "reg.pdf", 2, 3),
                paragraph("Closing")));
        givenClientPdf("first", "second", "third");

        DocumentPdfService.Exported exported = service.export(documentId);
        List<String> pages = TestPdfs.texts(exported.content());

        assertThat(List.<Object>of(pages.size(), pages.get(1), pages.get(2), exported.pages().attachmentPages()))
                .containsExactly(4, "second", "third", 2);
    }

    @Test
    @DisplayName("TC-DOC-576 PDF_줄간격_Word한줄높이")
    void PDF_줄간격_Word한줄높이() throws IOException {
        givenVersion(Map.of("bodyFont", "TIMES_NEW_ROMAN", "bodyFontPt", 12, "lineSpacing", 1.5),
                doc(paragraph("Our approach schedules mowing, edging and trimming by zone so that every zone is "
                        + "serviced within the frequency stated in the Performance Work Statement and verified by "
                        + "the site supervisor against the quality control checklist.")));

        List<Float> baselines = chunks(service.export(documentId).content(), 1).stream()
                .filter(c -> c.size() == 12f).map(Chunk::y).distinct().toList();

        assertThat(baselines.get(0) - baselines.get(1)).isCloseTo(20.7f, within(0.1f));
    }

    @Test
    @DisplayName("TC-DOC-577 PDF_한문단쪽넘김_Word와같은줄수")
    void PDF_한문단쪽넘김_Word와같은줄수() throws IOException {
        givenVersion(Map.of("pageSize", "LETTER", "marginsInch", 1.0, "bodyFont", "TIMES_NEW_ROMAN", "bodyFontPt", 12,
                "lineSpacing", 1.0), doc(paragraph(String.join(" ", Collections.nCopies(400, "zone service verified")))));

        long lines = chunks(service.export(documentId).content(), 1).stream()
                .filter(c -> c.size() == 12f).map(Chunk::y).distinct().count();

        assertThat(lines).isEqualTo(46);
    }

    @Test
    @DisplayName("TC-DOC-578 PDF_표지뒤첫제목_앞간격없음")
    void PDF_표지뒤첫제목_앞간격없음() throws IOException {
        Map<String, Object> content = doc(heading(1, "1. Technical Approach"), paragraph("Body"));
        givenVersion(Map.of("bodyFontPt", 12), content);
        float atStart = firstBaseline(service.export(documentId).content(), 1, 14f);
        givenVersion(Map.of("bodyFontPt", 12, "titlePageRequired", true), content);
        float afterTitle = firstBaseline(service.export(documentId).content(), 2, 14f);

        assertThat(afterTitle - atStart).isCloseTo(12f, within(0.1f));
    }

    @Test
    @DisplayName("TC-DOC-579 PDF_이웃블록간격_큰쪽하나")
    void PDF_이웃블록간격_큰쪽하나() throws IOException {
        givenVersion(Map.of("bodyFont", "TIMES_NEW_ROMAN", "bodyFontPt", 12),
                doc(heading(1, "1. Technical Approach"), heading(2, "1.1 Staffing"), paragraph("Body")));

        byte[] pdf = service.export(documentId).content();

        assertThat(firstBaseline(pdf, 1, 14f) - firstBaseline(pdf, 1, 13f)).isCloseTo(27.3f, within(0.3f));
    }

    @Test
    @DisplayName("TC-DOC-580 PDF_쪽끝줄_뒤간격모자라도그쪽")
    void PDF_쪽끝줄_뒤간격모자라도그쪽() throws IOException {
        String threeLines = "Our approach schedules mowing, edging and trimming by zone so that every zone is serviced "
                + "within the frequency stated in the Performance Work Statement, and the site supervisor verifies each "
                + "zone against the quality control checklist.";
        givenVersion(Map.of("pageSize", "LETTER", "marginsInch", 1.0, "bodyFont", "TIMES_NEW_ROMAN", "bodyFontPt", 12,
                "lineSpacing", 1.0), doc(IntStream.range(0, 40).mapToObj(i -> paragraph(threeLines)).toArray(Map[]::new)));

        long lines = chunks(service.export(documentId).content(), 1).stream()
                .filter(c -> c.size() == 12f).map(Chunk::y).distinct().count();

        assertThat(lines).isEqualTo(41);
    }

    @Test
    @DisplayName("IT-10-158 1,2 TC-DOC-608 PDF_같은쪽두자리_처음만잇고뒤는가리킴")
    void PDF_같은쪽두자리_처음만잇고뒤는가리킴() throws IOException {
        givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "reg.pdf", 2, 3),
                paragraph("Middle"), evidencePages(clientDocumentId, "reg.pdf", 2, 3), paragraph("End")));
        givenClientPdf("first", "second", "third");

        DocumentPdfService.Exported exported = service.export(documentId);
        List<String> pages = TestPdfs.texts(exported.content());

        assertThat(List.<Object>of(pages.size(), pages.get(1), pages.get(2), exported.pages().attachmentPages()))
                .containsExactly(4, "second", "third", 2);
        assertThat(pages.get(3)).contains("Middle",
                "Attachment: reg.pdf (pages 2-3) is included on pages 2-3 of this document", "End");
    }

    @Test
    @DisplayName("IT-10-158 3 TC-DOC-609 PDF_일부겹침_새쪽만잇음")
    void PDF_일부겹침_새쪽만잇음() throws IOException {
        givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "reg.pdf", 2, 3),
                paragraph("Middle"), evidencePages(clientDocumentId, "reg.pdf", 2, 4)));
        givenClientPdf("first", "second", "third", "fourth");

        DocumentPdfService.Exported exported = service.export(documentId);
        List<String> pages = TestPdfs.texts(exported.content());

        assertThat(List.<Object>of(pages.size(), pages.get(1), pages.get(2), pages.get(4),
                exported.pages().attachmentPages())).containsExactly(5, "second", "third", "fourth", 3);
        assertThat(pages.get(3)).contains("Middle",
                "Attachment: reg.pdf (pages 2-3) is included on pages 2-3 of this document");
    }

    @Test
    @DisplayName("IT-10-158 4 TC-DOC-610 PDF_다른서류같은쪽번호_둘다잇음")
    void PDF_다른서류같은쪽번호_둘다잇음() throws IOException {
        UUID otherDocumentId = UUID.randomUUID();
        givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "reg.pdf", 2, 2),
                evidencePages(otherDocumentId, "tax.pdf", 2, 2)));
        givenClientPdf("first", "second", "third");
        given(readingService.storedFile(otherDocumentId))
                .willReturn(Optional.of(new StoredFile("tax.pdf", "application/pdf", "bid/tax.pdf")));
        given(storageService.load("bid/tax.pdf")).willReturn(TestPdfs.pages("one", "two"));

        DocumentPdfService.Exported exported = service.export(documentId);
        List<String> pages = TestPdfs.texts(exported.content());

        assertThat(pages.subList(1, pages.size())).containsExactly("second", "two");
        assertThat(String.join("\n", pages)).doesNotContain("is included on");
    }

    @Test
    @DisplayName("IT-10-159 1 TC-DOC-611 PDF_필수서류_처음자리에전체")
    void PDF_필수서류_처음자리에전체() throws IOException {
        BidDocument doc = givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "req.pdf", 2, 3),
                paragraph("Middle"), evidencePages(clientDocumentId, "req.pdf", 4, 4)));
        ClientDocument req = clientDocument(clientDocumentId, "req.pdf", 5, "aaa");
        givenRequired(doc, List.of(req), List.of(req));
        givenClientPdf("p1", "p2", "p3", "p4", "p5");

        DocumentPdfService.Exported exported = service.export(documentId);
        List<String> pages = TestPdfs.texts(exported.content());

        assertThat(List.<Object>of(pages.size(), pages.subList(1, 6), exported.pages().attachmentPages()))
                .containsExactly(7, List.of("p1", "p2", "p3", "p4", "p5"), 5);
        assertThat(pages.get(6)).contains("Middle",
                "Attachment: req.pdf (page 4) is included on page 5 of this document");
    }

    @Test
    @DisplayName("IT-10-159 2 TC-DOC-612 PDF_같은내용다른올림_하나로봄")
    void PDF_같은내용다른올림_하나로봄() throws IOException {
        UUID copyId = UUID.randomUUID();
        BidDocument doc = givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "req.pdf", 1, 1),
                paragraph("Middle"), evidencePages(copyId, "copy.pdf", 1, 1)));
        ClientDocument req = clientDocument(clientDocumentId, "req.pdf", 3, "same");
        ClientDocument copy = clientDocument(copyId, "copy.pdf", 3, "same");
        givenRequired(doc, List.of(req, copy), List.of(req, copy));
        givenClientPdf("first", "second", "third");

        DocumentPdfService.Exported exported = service.export(documentId);
        List<String> pages = TestPdfs.texts(exported.content());

        assertThat(List.<Object>of(pages.size(), pages.subList(1, 4), exported.pages().attachmentPages()))
                .containsExactly(5, List.of("first", "second", "third"), 3);
        assertThat(pages.get(4)).contains("Middle",
                "Attachment: copy.pdf (page 1) is included on page 2 of this document");
    }

    @Test
    @DisplayName("IT-10-159 3 TC-DOC-613 PDF_근거서류_인용쪽만")
    void PDF_근거서류_인용쪽만() throws IOException {
        BidDocument doc = givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "evi.pdf", 2, 3)));
        ClientDocument evidence = clientDocument(clientDocumentId, "evi.pdf", 5, "evi");
        givenRequired(doc, List.of(clientDocument(UUID.randomUUID(), "req.pdf", 4, "req")), List.of(evidence));
        givenClientPdf("p1", "p2", "p3", "p4", "p5");

        DocumentPdfService.Exported exported = service.export(documentId);
        List<String> pages = TestPdfs.texts(exported.content());

        assertThat(List.<Object>of(pages.subList(1, pages.size()), exported.pages().attachmentPages()))
                .containsExactly(List.of("p2", "p3"), 2);
    }

    @Test
    @DisplayName("TC-DOC-614 PDF_쪽수모르는필수서류_인용쪽만")
    void PDF_쪽수모르는필수서류_인용쪽만() throws IOException {
        BidDocument doc = givenVersion(Map.of(), doc(paragraph("Intro"), evidencePages(clientDocumentId, "req.pdf", 2, 2)));
        ClientDocument req = clientDocument(clientDocumentId, "req.pdf", null, "aaa");
        givenRequired(doc, List.of(req), List.of(req));
        givenClientPdf("first", "second", "third");

        DocumentPdfService.Exported exported = service.export(documentId);
        List<String> pages = TestPdfs.texts(exported.content());

        assertThat(List.<Object>of(pages.subList(1, pages.size()), exported.pages().attachmentPages()))
                .containsExactly(List.of("second"), 1);
    }

    private static float firstBaseline(byte[] pdf, int pageNo, float size) throws IOException {
        return chunks(pdf, pageNo).stream().filter(c -> c.size() == size).map(Chunk::y).findFirst().orElseThrow();
    }

    private static final Pattern TOC_LINE = Pattern.compile("(.+?)\\s+(\\d+)");
    private static final Pattern PAGE_LABEL = Pattern.compile("Page (\\d+) of \\d+$");

    /** 장 둘, 장마다 절 둘 */
    @SuppressWarnings("unchecked")
    static Map<String, Object>[] twoChapters() {
        return new Map[]{heading(1, "1. Technical Approach"), heading(2, "1.1 Staffing"), paragraph("Staffing body."),
                heading(2, "1.2 Schedule"), paragraph("Schedule body."), heading(1, "2. Management Plan"),
                heading(2, "2.1 Quality Control"), paragraph("Quality body."), heading(2, "2.2 Safety"),
                paragraph("Safety body.")};
    }

    /** 목차 쪽 글의 목차 줄(제목 글, 쪽 번호). 목차 제목 줄과 쪽 번호 줄은 뺀다 */
    static List<Map.Entry<String, Integer>> tocLines(List<String> tocPages) {
        List<Map.Entry<String, Integer>> out = new ArrayList<>();
        for (String page : tocPages) {
            for (String line : page.split("\n")) {
                Matcher m = TOC_LINE.matcher(line.strip());
                if (!line.strip().startsWith("Page ") && m.matches()) {
                    out.add(Map.entry(m.group(1), Integer.parseInt(m.group(2))));
                }
            }
        }
        return out;
    }

    /** 쪽 끝에 "Page N of M" 이 있는 쪽. 표지와 간지에는 없다 */
    private static boolean numbered(String page) {
        return PAGE_LABEL.matcher(page.strip()).find();
    }

    /** 목차 줄마다 적힌 쪽 번호의 쪽이 그 번호의 "Page N of M" 을 달고 그 제목을 담고 있다 */
    private static void assertTocPages(List<String> pages, List<Map.Entry<String, Integer>> lines) {
        assertThat(lines).allSatisfy(line -> {
            String page = pages.get(line.getValue() - 1);
            Matcher m = PAGE_LABEL.matcher(page.strip());
            assertThat(List.of(page.contains(line.getKey()), m.find() && m.group(1).equals(line.getValue().toString())))
                    .as(line.toString()).containsExactly(true, true);
        });
    }

    @Test
    @DisplayName("TC-DOC-616 PDF_평가받는문서_표지늘")
    void PDF_평가받는문서_표지늘() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of(), doc(twoChapters()));

        String first = TestPdfs.texts(service.export(documentId).content()).get(0);

        assertThat(first).contains("Technical Proposal", "W91QVN-26-R-0001", "Grounds Maintenance Services",
                "Sample Contractor LLC", "November 15, 2026").doesNotContain("Page");
    }

    @Test
    @DisplayName("TC-DOC-617 PDF_목차쪽_장절과쪽번호")
    void PDF_목차쪽_장절과쪽번호() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of(), doc(twoChapters()));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());
        List<Map.Entry<String, Integer>> lines = tocLines(pages.subList(1, 2));

        assertThat(pages.get(1)).startsWith("Table of Contents");
        assertThat(lines).extracting(Map.Entry::getKey).containsExactly("1. Technical Approach", "1.1 Staffing",
                "1.2 Schedule", "2. Management Plan", "2.1 Quality Control", "2.2 Safety");
        assertTocPages(pages, lines);
    }

    @Test
    @DisplayName("TC-DOC-618 PDF_간지_장앞_쪽번호없음")
    void PDF_간지_장앞_쪽번호없음() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of(), doc(twoChapters()));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages).hasSize(6);
        assertThat(pages.get(2)).contains("1. Technical Approach", "1.1 Staffing", "1.2 Schedule",
                "Grounds Maintenance Services").doesNotContain("Staffing body.");
        assertThat(pages.get(3)).startsWith("1. Technical Approach");
        assertThat(pages.get(4)).contains("2. Management Plan", "2.1 Quality Control", "2.2 Safety",
                "Grounds Maintenance Services").doesNotContain("Quality body.");
        assertThat(pages.get(5)).startsWith("2. Management Plan");
        assertThat(pages.stream().map(DocumentPdfServiceTest::numbered).toList())
                .containsExactly(false, true, false, true, false, true);
    }

    @Test
    @DisplayName("IT-10-165 2 TC-DOC-619 PDF_장하나_간지없음")
    void PDF_장하나_간지없음() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of(), doc(heading(1, "1. Technical Approach"),
                heading(2, "1.1 Staffing"), paragraph("Staffing body."), heading(2, "1.2 Schedule"),
                paragraph("Schedule body.")));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages).hasSize(3);
        assertThat(pages.get(0)).contains("Technical Proposal");
        assertThat(pages.get(1)).startsWith("Table of Contents");
        assertThat(tocLines(pages.subList(1, 2))).hasSize(3);
        assertThat(pages.get(2)).startsWith("1. Technical Approach");
    }

    @Test
    @DisplayName("IT-10-165 3 TC-DOC-620 PDF_제목없음_표지만")
    void PDF_제목없음_표지만() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of(), doc(paragraph("First paragraph of the approach."),
                paragraph("Second paragraph of the approach.")));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages).hasSize(2);
        assertThat(pages.get(0)).contains("Technical Proposal");
        assertThat(pages.get(1)).startsWith("First paragraph of the approach.");
    }

    @Test
    @DisplayName("IT-10-165 4 TC-DOC-621 PDF_첫장앞글_목차뒤간지앞")
    void PDF_첫장앞글_목차뒤간지앞() throws IOException {
        List<Map<String, Object>> nodes = new ArrayList<>(List.of(paragraph("Executive summary text.")));
        nodes.addAll(List.of(twoChapters()));
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of(), doc(nodes.toArray(Map[]::new)));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages).hasSize(7);
        assertThat(pages.get(1)).startsWith("Table of Contents");
        assertThat(pages.get(2)).startsWith("Executive summary text.");
        assertThat(List.of(numbered(pages.get(3)), pages.get(3).contains("1.1 Staffing"))).containsExactly(false, true);
        assertThat(pages.get(4)).startsWith("1. Technical Approach");
        assertTocPages(pages, tocLines(pages.subList(1, 2)));
    }

    @Test
    @DisplayName("TC-DOC-622 PDF_쪽수제한_빼주지않으면_목차간지없음")
    void PDF_쪽수제한_빼주지않으면_목차간지없음() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of("pageLimit", 25, "pageLimitExcludes", List.of("TITLE_PAGE")),
                doc(twoChapters()));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages.get(0)).contains("Technical Proposal");
        assertThat(pages.subList(1, pages.size())).isNotEmpty()
                .allSatisfy(p -> assertThat(List.of(numbered(p), p.startsWith("Table of Contents")))
                        .containsExactly(true, false));
    }

    @Test
    @DisplayName("TC-DOC-623 PDF_쪽수제한_빼주면_목차간지")
    void PDF_쪽수제한_빼주면_목차간지() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of("pageLimit", 25,
                "pageLimitExcludes", List.of("TITLE_PAGE", "TABLE_OF_CONTENTS", "DIVIDERS")), doc(twoChapters()));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages.get(1)).startsWith("Table of Contents");
        assertThat(pages.stream().map(DocumentPdfServiceTest::numbered).toList())
                .containsExactly(false, true, false, true, false, true);
    }

    @Test
    @DisplayName("TC-DOC-625 PDF_평가받지않는문서_그대로")
    void PDF_평가받지않는문서_그대로() throws IOException {
        givenVersion(DocumentType.GOVERNMENT_FORMS, Map.of(), doc(twoChapters()));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages.get(0)).startsWith("1. Technical Approach");
        assertThat(pages).allSatisfy(p -> assertThat(List.of(numbered(p), p.startsWith("Table of Contents")))
                .containsExactly(true, false));
    }

    @Test
    @DisplayName("TC-DOC-626 PDF_앞에이은쪽_표지목차넣은번호")
    void PDF_앞에이은쪽_표지목차넣은번호() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of(), doc(heading(1, "1. Technical Approach"),
                paragraph("Intro"), evidencePages(clientDocumentId, "reg.pdf", 1, 1), heading(1, "2. Management Plan"),
                paragraph("Later"), evidencePages(clientDocumentId, "reg.pdf", 1, 1)));
        givenClientPdf("Registration page one");

        List<String> pages = TestPdfs.texts(service.export(documentId).content());
        List<Integer> placed = IntStream.range(0, pages.size()).filter(i -> pages.get(i).contains("Registration page one"))
                .mapToObj(i -> i + 1).toList();

        assertThat(placed).containsExactly(5);
        assertThat(pages.get(pages.size() - 1)).contains("2. Management Plan",
                "Attachment: reg.pdf (page 1) is included on page 5 of this document");
    }

    @Test
    @DisplayName("TC-DOC-627 PDF_목차여러쪽_번호밀림")
    void PDF_목차여러쪽_번호밀림() throws IOException {
        givenVersion(DocumentType.TECHNICAL_PROPOSAL, Map.of(), doc(IntStream.rangeClosed(1, 40).boxed()
                .flatMap(i -> Stream.of(heading(1, String.format("Chapter %02d", i)), paragraph("Body of the chapter.")))
                .toArray(Map[]::new)));

        List<String> pages = TestPdfs.texts(service.export(documentId).content());
        int firstDivider = IntStream.range(1, pages.size()).filter(i -> !numbered(pages.get(i))).findFirst().orElseThrow();
        List<Map.Entry<String, Integer>> lines = tocLines(pages.subList(1, firstDivider));

        assertThat(List.of(firstDivider - 1 >= 2, lines.size())).containsExactly(true, 40);
        assertTocPages(pages, lines);
    }
}
