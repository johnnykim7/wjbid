package com.biddingagency.domain.proposal.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.opportunity.entity.AttachmentDownloadStatus;
import com.biddingagency.domain.opportunity.entity.OpportunityAttachment;
import com.biddingagency.domain.opportunity.repository.OpportunityAttachmentRepository;
import com.biddingagency.integration.storage.StorageService;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Paragraph;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

/** TC-DOC-425 ~ 429, 460 ~ 462: 정부 양식 절의 양식 원문과 쪽 글을 공고 첨부에서 뽑는다 (CR-173, BIZ-133) */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FormSourceServiceTest {

    private static final String FILE = "Attachment_1_RFP.pdf";
    private static final String STORAGE_URL = "minio://attachments/rfp.pdf";

    @Mock private OpportunityAttachmentRepository attachmentRepository;
    @Mock private StorageService storageService;

    private FormSourceService service;
    private final UUID opportunityId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new FormSourceService(attachmentRepository, storageService, 20);
        OpportunityAttachment attachment = TestHelper.withId(OpportunityAttachment.builder()
                .fileName(FILE).storageUrl(STORAGE_URL).downloadStatus(AttachmentDownloadStatus.SUCCESS).build());
        given(attachmentRepository.findByOpportunityIdAndDownloadStatus(opportunityId, AttachmentDownloadStatus.SUCCESS))
                .willReturn(List.of(attachment));
    }

    /** 쪽마다 글 한 줄. null 이면 글 없는 쪽이다 */
    private static byte[] pdf(String... pages) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfDocument pdf = new PdfDocument(new PdfWriter(out));
        for (int i = 0; i < pages.length; i++) {
            pdf.addNewPage();
        }
        try (Document doc = new Document(pdf)) {
            for (int i = 0; i < pages.length; i++) {
                if (pages[i] != null) doc.add(new Paragraph(pages[i]).setFixedPosition(i + 1, 50, 700, 400));
            }
        }
        return out.toByteArray();
    }

    private static Map<String, Object> range(String file, int from, int to) {
        return Map.of("sourceFile", file, "pageFrom", from, "pageTo", to);
    }

    @Test
    @DisplayName("TC-DOC-425 양식원문_첨부쪽글_저장")
    void 양식원문_첨부쪽글_저장() throws Exception {
        given(storageService.load(STORAGE_URL)).willReturn(pdf("Cover page", "SF 1449 block 17a", "Offeror name ____"));

        FormSourceService.Extracted extracted = service.extract(opportunityId, range("attachments/" + FILE, 2, 3));

        String text = (String) extracted.formSource().get("text");
        assertThat(List.of(text.contains("SF 1449 block 17a"), text.contains("Offeror name ____"), text.contains("Cover page")))
                .containsExactly(true, true, false);
    }

    @Test
    @DisplayName("TC-DOC-426 양식원문_첨부에없는파일_사유")
    void 양식원문_첨부에없는파일_사유() {
        FormSourceService.Extracted extracted = service.extract(opportunityId, range("SF30_Amendment.pdf", 1, 1));

        assertThat(List.<Object>of(extracted.formSource() == null, extracted.error().contains("SF30_Amendment.pdf")))
                .containsExactly(true, true);
    }

    @Test
    @DisplayName("TC-DOC-427 양식원문_쪽수넘음_사유")
    void 양식원문_쪽수넘음_사유() throws Exception {
        given(storageService.load(STORAGE_URL)).willReturn(pdf("one", "two", "three"));

        FormSourceService.Extracted extracted = service.extract(opportunityId, range(FILE, 2, 4));

        assertThat(List.<Object>of(extracted.formSource() == null, extracted.error().contains("3쪽")))
                .containsExactly(true, true);
    }

    @Test
    @DisplayName("TC-DOC-428 양식원문_20쪽넘음_사유")
    void 양식원문_20쪽넘음_사유() {
        FormSourceService.Extracted extracted = service.extract(opportunityId, range(FILE, 1, 21));

        assertThat(List.<Object>of(extracted.formSource() == null, extracted.error().contains("20쪽")))
                .containsExactly(true, true);
    }

    @Test
    @DisplayName("TC-DOC-429 양식원문_뽑은글없음_사유")
    void 양식원문_뽑은글없음_사유() throws Exception {
        given(storageService.load(STORAGE_URL)).willReturn(pdf("text page", null));

        FormSourceService.Extracted extracted = service.extract(opportunityId, range(FILE, 2, 2));

        assertThat(List.<Object>of(extracted.formSource() == null, extracted.error().contains("뽑은 글이 없습니다")))
                .containsExactly(true, true);
    }

    @Test
    @DisplayName("TC-DOC-460 쪽글읽기_범위안_쪽마다글")
    void 쪽글읽기_범위안_쪽마다글() throws Exception {
        given(storageService.load(STORAGE_URL)).willReturn(pdf("Cover page", "52.204-24 Representation", "52.204-26 Covered"));

        FormSourceService.Pages read = service.pages(opportunityId, range("attachments/" + FILE, 2, 3));

        assertThat(List.<Object>of(read.totalPages(), read.pages().get(0).get("page"), read.pages().get(0).get("text"),
                read.pages().get(1).get("page"), read.pages().get(1).get("text"), read.pages().size()))
                .containsExactly(3, 2, "52.204-24 Representation", 3, "52.204-26 Covered", 2);
    }

    @Test
    @DisplayName("TC-DOC-461 쪽글읽기_20쪽넘음_사유")
    void 쪽글읽기_20쪽넘음_사유() {
        FormSourceService.Pages read = service.pages(opportunityId, range(FILE, 1, 21));

        assertThat(List.<Object>of(read.pages() == null, read.error().contains("20쪽")))
                .containsExactly(true, true);
    }

    @Test
    @DisplayName("TC-DOC-462 쪽글읽기_첨부에없는파일_사유")
    void 쪽글읽기_첨부에없는파일_사유() {
        FormSourceService.Pages read = service.pages(opportunityId, range("SF30_Amendment.pdf", 1, 1));

        assertThat(List.<Object>of(read.pages() == null, read.error().contains("SF30_Amendment.pdf")))
                .containsExactly(true, true);
    }
}
