package com.biddingagency.domain.document.service;

import com.biddingagency.TestHelper;
import com.biddingagency.TestPdfs;
import com.biddingagency.domain.document.DocumentExportException;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.reading.service.DocumentReadingService.StoredFile;
import com.biddingagency.integration.storage.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.BDDMockito.given;

/** TC-DOC-480 ~ 482: 문서 PDF 의 붙임 자리에 고객 서류 원본 쪽 (CR-173 2회차, BIZ-137) */
@ExtendWith(MockitoExtension.class)
class DocumentPdfServiceTest {

    @Mock private BidDocumentService bidDocumentService;
    @Mock private DocumentVersionService documentVersionService;
    @Mock private DocumentReadingService readingService;
    @Mock private StorageService storageService;

    private DocumentPdfService service;
    private final UUID documentId = UUID.randomUUID();
    private final UUID clientDocumentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new DocumentPdfService(bidDocumentService, documentVersionService,
                new DocumentPagesService(readingService, storageService, 20));
    }

    private void givenContent(String fileName, int from, int to) {
        BidDocument doc = TestHelper.withId(BidDocument.builder().documentType(DocumentType.TECHNICAL_PROPOSAL).build(),
                documentId);
        BidDocumentVersion version = BidDocumentVersion.builder().document(doc).versionNo(2).contentJson(Map.of(
                "type", "doc", "content", List.of(
                        Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", "Intro"))),
                        Map.of("type", "evidencePages", "attrs", Map.of("reqId", "REQ-1",
                                "clientDocumentId", clientDocumentId.toString(), "fileName", fileName,
                                "pageFrom", from, "pageTo", to)))))
                .build();
        given(bidDocumentService.findById(documentId)).willReturn(doc);
        given(documentVersionService.getLatestVersion(documentId)).willReturn(version);
    }

    @Test
    @DisplayName("TC-DOC-480 PDF_붙임자리원본쪽")
    void PDF_붙임자리원본쪽() throws IOException {
        givenContent("reg.pdf", 2, 3);
        given(readingService.storedFile(clientDocumentId))
                .willReturn(Optional.of(new StoredFile("reg.pdf", "application/pdf", "bid/reg.pdf")));
        given(storageService.load("bid/reg.pdf")).willReturn(TestPdfs.pages("first", "second", "third"));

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
        BidDocument doc = TestHelper.withId(BidDocument.builder().documentType(DocumentType.TECHNICAL_PROPOSAL).build(),
                documentId);
        BidDocumentVersion version = BidDocumentVersion.builder().document(doc).versionNo(1).contentJson(Map.of(
                "type", "doc", "content", List.of(Map.of("type", "paragraph", "content",
                        List.of(Map.of("type", "text", "text", "Construction Business Registration (건설업 등록증)"))))))
                .build();
        given(bidDocumentService.findById(documentId)).willReturn(doc);
        given(documentVersionService.getLatestVersion(documentId)).willReturn(version);

        List<String> pages = TestPdfs.texts(service.export(documentId).content());

        assertThat(pages.get(0)).contains("Construction Business Registration (건설업 등록증)");
    }
}
