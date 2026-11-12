package com.biddingagency.domain.reading.service;

import com.biddingagency.TestPdfs;
import com.biddingagency.domain.reading.service.DocumentReadingService.EvidenceFile;
import com.biddingagency.integration.storage.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;

/** TC-DOC-471 ~ 473: 고객 서류 쪽 글 읽기 (CR-173 2회차, BIZ-136) */
@ExtendWith(MockitoExtension.class)
class DocumentPagesServiceTest {

    private static final String READING = "R-1";
    private static final String URL = "bid/reg.pdf";

    @Mock private DocumentReadingService readingService;
    @Mock private StorageService storageService;

    private DocumentPagesService service;
    private final UUID bidRequestId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new DocumentPagesService(readingService, storageService, 20);
        EvidenceFile file = new EvidenceFile(READING, UUID.randomUUID(), "reg.pdf", "application/pdf", URL, List.of(
                Map.of("key", "등록번호", "value", "2024-1", "page", "2"),
                Map.of("key", "대표", "value", "김", "page", "5")));
        lenient().when(readingService.evidenceFiles(bidRequestId, List.of(READING))).thenReturn(Map.of(READING, file));
        lenient().when(storageService.load(URL)).thenReturn(TestPdfs.pages("first", "second", "third"));
    }

    @Test
    @DisplayName("TC-DOC-471 서류쪽글_쪽마다글과사실")
    void 서류쪽글_쪽마다글과사실() {
        DocumentPagesService.Pages read = service.pages(bidRequestId, List.of(READING), READING, 2, 3);

        assertThat(List.<Object>of(read.totalPages(),
                read.pages().stream().map(p -> p.get("page")).toList(),
                read.pages().stream().map(p -> p.get("text")).toList(),
                ((List<?>) read.pages().get(0).get("facts")).size(),
                ((List<?>) read.pages().get(1).get("facts")).size()))
                .containsExactly(3, List.of(2, 3), List.of("second", "third"), 1, 0);
    }

    @Test
    @DisplayName("TC-DOC-472 서류쪽글_근거서류아님_사유")
    void 서류쪽글_근거서류아님_사유() {
        DocumentPagesService.Pages read = service.pages(bidRequestId, List.of(READING), "R-9", 1, 1);

        assertThat(read.error()).isEqualTo("이 절의 근거 서류가 아닙니다: R-9");
    }

    @Test
    @DisplayName("TC-DOC-473 서류쪽글_쪽수초과_사유")
    void 서류쪽글_쪽수초과_사유() {
        DocumentPagesService.Pages read = service.pages(bidRequestId, List.of(READING), READING, 3, 4);

        assertThat(read.error()).isEqualTo("reg.pdf 의 쪽수는 3쪽입니다: pageTo 4");
    }
}
