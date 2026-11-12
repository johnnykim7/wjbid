package com.biddingagency.domain.proposal.service;

import com.biddingagency.TestHelper;
import com.biddingagency.TestPdfs;
import com.biddingagency.domain.proposal.entity.BlockType;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.repository.ProposalBlockRepository;
import com.biddingagency.domain.proposal.service.ProposalService.BlockInput;
import com.biddingagency.domain.reading.service.DocumentPagesService;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.reading.service.DocumentReadingService.EvidenceFile;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;

/** TC-DOC-474 ~ 477, 483: 증빙 블록의 붙임 (CR-173 2회차, BIZ-137) */
@ExtendWith(MockitoExtension.class)
class EvidenceAttachServiceTest {

    @Mock private DocumentReadingService readingService;
    @Mock private StorageService storageService;
    @Mock private ProposalBlockRepository blockRepository;

    private EvidenceAttachService service;
    private final UUID bidRequestId = UUID.randomUUID();
    private final UUID documentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new EvidenceAttachService(readingService,
                new DocumentPagesService(readingService, storageService, 20), blockRepository);
        lenient().when(readingService.evidenceFiles(any(), any())).thenReturn(Map.of(
                "R-1", new EvidenceFile("R-1", documentId, "reg.pdf", "application/pdf", "bid/reg.pdf", List.of())));
    }

    private static Map<String, Object> evidenceLine(String reqId, int from, int to) {
        return Map.of("reqId", reqId, "answerForm", "EVIDENCE",
                "evidence", List.of(Map.of("readingId", "R-1", "pageFrom", from, "pageTo", to)));
    }

    private static ProposalSection section(Map<String, Object> plan) {
        return TestHelper.withId(ProposalSection.builder().title("Registration").planJson(plan).build());
    }

    private static BlockInput evidenceBlock(Map<String, Object> sourceEvidence) {
        return new BlockInput(BlockType.EVIDENCE, Map.of("type", "paragraph"), sourceEvidence);
    }

    @Test
    @DisplayName("TC-DOC-474 증빙블록_기획쪽실음")
    void 증빙블록_기획쪽실음() {
        ProposalSection section = section(Map.of("checklist", List.of(evidenceLine("REQ-1", 2, 3))));

        EvidenceAttachService.Result result = service.attach(bidRequestId, section,
                List.of(evidenceBlock(Map.of("reqId", "REQ-1", "pageFrom", 9))));

        assertThat(result.blocks().get(0).sourceEvidence().get("attachments")).isEqualTo(List.of(Map.of(
                "readingId", "R-1", "clientDocumentId", documentId.toString(), "fileName", "reg.pdf",
                "pageFrom", 2, "pageTo", 3)));
    }

    @Test
    @DisplayName("TC-DOC-475 증빙블록_기획에없는줄_거부")
    void 증빙블록_기획에없는줄_거부() {
        ProposalSection section = section(Map.of("checklist", List.of(evidenceLine("REQ-1", 2, 3))));

        EvidenceAttachService.Result result = service.attach(bidRequestId, section, List.of(
                evidenceBlock(Map.of("reqId", "REQ-1")), evidenceBlock(Map.of("reqId", "REQ-9"))));

        assertThat(result.reasons()).anyMatch(r -> r.contains("REQ-9"));
    }

    @Test
    @DisplayName("TC-DOC-476 증빙블록_빠진줄_거부")
    void 증빙블록_빠진줄_거부() {
        ProposalSection section = section(Map.of("checklist", List.of(
                evidenceLine("REQ-1", 2, 3), evidenceLine("REQ-2", 1, 1))));

        EvidenceAttachService.Result result = service.attach(bidRequestId, section,
                List.of(evidenceBlock(Map.of("reqId", "REQ-1"))));

        assertThat(result.reasons()).containsExactly(
                "blocks: 증빙 블록이 없는 증빙 줄이 있습니다. 줄마다 증빙 블록 하나를 쓰세요: REQ-2");
    }

    @Test
    @DisplayName("TC-DOC-477 증빙블록_기획없는절_지금그대로")
    void 증빙블록_기획없는절_지금그대로() {
        Map<String, Object> source = Map.of("reqId", "REQ-1", "note", "as written");

        EvidenceAttachService.Result result = service.attach(bidRequestId, section(null),
                List.of(evidenceBlock(source)));

        assertThat(result.blocks().get(0).sourceEvidence()).isEqualTo(source);
    }

    @Test
    @DisplayName("TC-DOC-483 붙임쪽보기_그쪽만")
    void 붙임쪽보기_그쪽만() throws IOException {
        UUID blockId = UUID.randomUUID();
        ProposalBlock block = ProposalBlock.builder().blockType(BlockType.EVIDENCE).sourceEvidence(Map.of(
                "reqId", "REQ-1", "attachments", List.of(Map.of("readingId", "R-1",
                        "clientDocumentId", documentId.toString(), "fileName", "reg.pdf", "pageFrom", 2, "pageTo", 3))))
                .build();
        given(blockRepository.findById(blockId)).willReturn(Optional.of(block));
        given(readingService.storedFile(documentId))
                .willReturn(Optional.of(new StoredFile("reg.pdf", "application/pdf", "bid/reg.pdf")));
        given(storageService.load("bid/reg.pdf")).willReturn(TestPdfs.pages("first", "second", "third"));

        byte[] pdf = service.attachmentPdf(blockId, 0);

        assertThat(TestPdfs.texts(pdf)).containsExactly("second", "third");
    }
}
