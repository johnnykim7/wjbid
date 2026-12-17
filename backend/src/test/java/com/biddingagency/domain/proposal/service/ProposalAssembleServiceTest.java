package com.biddingagency.domain.proposal.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.entity.DocumentStatus;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.render.DocumentRenderModel;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.document.service.DocumentVersionService;
import com.biddingagency.domain.event.DocumentGeneratedEvent;
import com.biddingagency.domain.proposal.entity.BlockType;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.service.ProposalAssembleService.ReassembleBlocker;
import com.biddingagency.domain.proposal.service.ProposalAssembleService.Reassembly;
import com.biddingagency.domain.proposal.service.ProposalService.ChapterWithSections;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 제안서 묶기 (CR-169, TC-DOC-239~242), 관리자 다시 묶기 (CR-210 13차, TC-DOC-632~638).
 */
@ExtendWith(MockitoExtension.class)
class ProposalAssembleServiceTest {

    @Mock private ProposalService proposalService;
    @Mock private DocumentVersionService documentVersionService;
    @Mock private BidDocumentService bidDocumentService;
    @Mock private FormFillService formFillService;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks private ProposalAssembleService assembleService;

    private final UUID documentId = UUID.randomUUID();

    private static ProposalChapter chapter(String label, String title) {
        return TestHelper.withId(ProposalChapter.builder().factorLabel(label).factorTitle(title).build());
    }

    private static ProposalSection section(String label, String title) {
        return TestHelper.withId(ProposalSection.builder().subfactorLabel(label).title(title).build());
    }

    private static ProposalBlock block(Map<String, Object> node) {
        return ProposalBlock.builder().contentJson(node).build();
    }

    private static Map<String, Object> paragraph(String text) {
        return Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", text)));
    }

    private static Map<String, Object> heading(int level, String text) {
        return Map.of("type", "heading", "attrs", Map.of("level", level),
                "content", List.of(Map.of("type", "text", "text", text)));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> content(Map<String, Object> doc) {
        return (List<Map<String, Object>>) doc.get("content");
    }

    @Test
    @DisplayName("TC-DOC-239 장절블록_순서대로_장제목1단_절제목2단_라벨없으면제목만")
    void 장절블록_묶기_순서와제목() {
        ProposalChapter c1 = chapter("I", "Technical Approach");
        ProposalChapter c2 = chapter(null, "Past Performance");
        ProposalSection s11 = section("A", "Staffing");
        ProposalSection s12 = section(null, "Schedule");
        ProposalSection s21 = section("A", "Contracts");
        ProposalSection s22 = section(" ", "References");
        given(proposalService.getTree(documentId)).willReturn(List.of(
                new ChapterWithSections(c1, List.of(s11, s12)),
                new ChapterWithSections(c2, List.of(s21, s22))));
        given(proposalService.getBlocks(s11.getId())).willReturn(List.of(block(paragraph("p1")), block(paragraph("p2"))));
        given(proposalService.getBlocks(s12.getId())).willReturn(List.of(block(paragraph("p3")), block(paragraph("p4"))));
        given(proposalService.getBlocks(s21.getId())).willReturn(List.of(block(paragraph("p5")), block(paragraph("p6"))));
        given(proposalService.getBlocks(s22.getId())).willReturn(List.of(block(paragraph("p7")), block(paragraph("p8"))));

        Map<String, Object> doc = assembleService.buildDocument(documentId);

        assertThat(content(doc)).containsExactly(
                heading(1, "I. Technical Approach"),
                heading(2, "A Staffing"), paragraph("p1"), paragraph("p2"),
                heading(2, "Schedule"), paragraph("p3"), paragraph("p4"),
                heading(1, "Past Performance"),
                heading(2, "A Contracts"), paragraph("p5"), paragraph("p6"),
                heading(2, "References"), paragraph("p7"), paragraph("p8"));
    }

    @Test
    @DisplayName("TC-DOC-240 블록없는절_제목만남고_다음절로이어짐")
    void 블록없는절_묶기_제목만() {
        ProposalSection empty = section("A", "Staffing");
        ProposalSection next = section("B", "Schedule");
        given(proposalService.getTree(documentId)).willReturn(List.of(
                new ChapterWithSections(chapter("I", "Technical"), List.of(empty, next))));
        given(proposalService.getBlocks(empty.getId())).willReturn(List.of());
        given(proposalService.getBlocks(next.getId())).willReturn(List.of(block(paragraph("p1"))));

        Map<String, Object> doc = assembleService.buildDocument(documentId);

        assertThat(content(doc)).containsExactly(
                heading(1, "I. Technical"), heading(2, "A Staffing"), heading(2, "B Schedule"), paragraph("p1"));
    }

    @Test
    @DisplayName("TC-DOC-241 doc로싼블록_안의내용만붙음")
    void doc로싼블록_묶기_안만붙임() {
        ProposalSection s = section("A", "Staffing");
        given(proposalService.getTree(documentId)).willReturn(List.of(
                new ChapterWithSections(chapter("I", "Technical"), List.of(s))));
        given(proposalService.getBlocks(s.getId())).willReturn(List.of(
                block(Map.of("type", "doc", "content", List.of(paragraph("p1"), paragraph("p2"))))));

        Map<String, Object> doc = assembleService.buildDocument(documentId);

        assertThat(content(doc)).extracting(n -> n.get("type")).doesNotContain("doc");
    }

    @Test
    @DisplayName("TC-DOC-242 빈버전1위에_새버전저장_편집자는작성시킨관리자_완료이벤트1회")
    void 묶기_새버전_편집자와알림() {
        UUID admin = UUID.randomUUID();
        BidRequest bidRequest = TestHelper.withId(BidRequest.builder().build());
        BidDocument document = TestHelper.withId(BidDocument.builder()
                .bidRequest(bidRequest).documentType(DocumentType.TECHNICAL_PROPOSAL).currentVersionNo(2).build(), documentId);
        BidDocumentVersion v2 = BidDocumentVersion.builder().document(document).versionNo(2).build();
        given(proposalService.getTree(documentId)).willReturn(List.of());
        given(documentVersionService.saveVersion(eq(documentId), anyMap(), any(), eq(admin))).willReturn(v2);

        assembleService.assemble(documentId, admin);

        ArgumentCaptor<DocumentGeneratedEvent> event = ArgumentCaptor.forClass(DocumentGeneratedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().getVersionNo()).isEqualTo(2);
    }

    @Test
    @DisplayName("TC-DOC-479 묶기_증빙블록뒤붙임노드")
    void 묶기_증빙블록뒤붙임노드() {
        UUID reg = UUID.randomUUID();
        UUID tax = UUID.randomUUID();
        ProposalSection s = section("A", "Registration");
        ProposalBlock evidence = ProposalBlock.builder().blockType(BlockType.EVIDENCE).contentJson(paragraph("registered"))
                .sourceEvidence(Map.of("reqId", "REQ-1", "attachments", List.of(
                        Map.of("readingId", "R-1", "clientDocumentId", reg.toString(), "fileName", "reg.pdf",
                                "pageFrom", 2, "pageTo", 3),
                        Map.of("readingId", "R-2", "clientDocumentId", tax.toString(), "fileName", "tax.png",
                                "pageFrom", 1, "pageTo", 1))))
                .build();
        given(proposalService.getTree(documentId)).willReturn(List.of(
                new ChapterWithSections(chapter("I", "Admin"), List.of(s))));
        given(proposalService.getBlocks(s.getId())).willReturn(List.of(evidence, block(paragraph("after"))));

        Map<String, Object> doc = assembleService.buildDocument(documentId);

        assertThat(content(doc)).containsExactly(
                heading(1, "I. Admin"), heading(2, "A Registration"), paragraph("registered"),
                Map.of("type", "evidencePages", "attrs", Map.of("reqId", "REQ-1", "clientDocumentId", reg.toString(),
                        "fileName", "reg.pdf", "pageFrom", 2, "pageTo", 3)),
                Map.of("type", "evidencePages", "attrs", Map.of("reqId", "REQ-1", "clientDocumentId", tax.toString(),
                        "fileName", "tax.png", "pageFrom", 1, "pageTo", 1)),
                paragraph("after"));
    }

    @Test
    @DisplayName("IT-10-166 3 TC-DOC-630 묶기_블록안제목_절아래단계로_높낮이살림")
    void 묶기_블록안제목_절아래단계로() {
        ProposalSection s1 = section("F1.1", "Permits");
        ProposalSection s2 = section("F1.2", "Holding Area");
        ProposalSection s3 = section("F1.3", "Experience");
        given(proposalService.getTree(documentId)).willReturn(List.of(
                new ChapterWithSections(chapter("F1", "TECHNICAL"), List.of(s1, s2, s3))));
        given(proposalService.getBlocks(s1.getId())).willReturn(List.of(
                block(heading(2, "Permit Table")), block(heading(3, "Detail")), block(paragraph("p1"))));
        given(proposalService.getBlocks(s2.getId())).willReturn(List.of(
                block(heading(3, "Already Low")), block(paragraph("p2"))));
        given(proposalService.getBlocks(s3.getId())).willReturn(List.of(
                block(Map.of("type", "heading", "content", List.of(Map.of("type", "text", "text", "No Level")))),
                block(heading(2, "Second")), block(heading(6, "Deepest"))));

        Map<String, Object> doc = assembleService.buildDocument(documentId);
        List<DocumentRenderModel.Block> blocks = DocumentRenderModel.parse(doc);

        assertThat(content(doc)).containsExactly(
                heading(1, "F1. TECHNICAL"),
                heading(2, "F1.1 Permits"), heading(3, "Permit Table"), heading(4, "Detail"), paragraph("p1"),
                heading(2, "F1.2 Holding Area"), heading(3, "Already Low"), paragraph("p2"),
                heading(2, "F1.3 Experience"), heading(3, "No Level"), heading(4, "Second"), heading(6, "Deepest"));
        assertThat(blocks.stream().filter(DocumentRenderModel::outlined)
                .map(b -> DocumentRenderModel.text((DocumentRenderModel.Heading) b)).toList())
                .containsExactly("F1. TECHNICAL", "F1.1 Permits", "F1.2 Holding Area", "F1.3 Experience");
        assertThat(DocumentRenderModel.sectionsOf(blocks, 0))
                .containsExactly("F1.1 Permits", "F1.2 Holding Area", "F1.3 Experience");
    }

    @Test
    @DisplayName("IT-10-166 4 TC-DOC-631 묶기_블록저장내용그대로_다른속성살림")
    void 묶기_블록저장내용그대로() {
        ProposalSection s = section("A", "Staffing");
        Map<String, Object> attrs = new LinkedHashMap<>(Map.of("level", 2, "textAlign", "center"));
        Map<String, Object> stored = new LinkedHashMap<>(Map.of("type", "heading", "attrs", attrs,
                "content", List.of(Map.of("type", "text", "text", "Crew"))));
        given(proposalService.getTree(documentId)).willReturn(List.of(
                new ChapterWithSections(chapter("I", "Technical"), List.of(s))));
        given(proposalService.getBlocks(s.getId())).willReturn(List.of(block(stored)));

        Map<String, Object> doc = assembleService.buildDocument(documentId);

        assertThat(content(doc).get(2)).isEqualTo(Map.of("type", "heading",
                "attrs", Map.of("level", 3, "textAlign", "center"),
                "content", List.of(Map.of("type", "text", "text", "Crew"))));
        assertThat(stored.get("attrs")).isEqualTo(Map.of("level", 2, "textAlign", "center"));
    }

    private BidDocument reviewDocument(BidRequestState state, DocumentStatus status) {
        BidRequest bidRequest = TestHelper.withId(BidRequest.builder().state(state).build());
        BidDocument document = TestHelper.withId(BidDocument.builder().bidRequest(bidRequest)
                .documentType(DocumentType.TECHNICAL_PROPOSAL).currentVersionNo(3).status(status).build(), documentId);
        given(bidDocumentService.findById(documentId)).willReturn(document);
        return document;
    }

    private ProposalSection oneSection(SectionStatus status) {
        ProposalSection s = TestHelper.withId(ProposalSection.builder().subfactorLabel("A").title("Staffing").status(status).build());
        given(proposalService.getTree(documentId)).willReturn(List.of(
                new ChapterWithSections(chapter("I", "Technical"), List.of(s))));
        return s;
    }

    private static BidDocumentVersion version(BidDocument document, int no, Map<String, Object> content) {
        return BidDocumentVersion.builder().document(document).versionNo(no).contentJson(content).build();
    }

    @Test
    @DisplayName("IT-10-167 4,5 TC-DOC-632 다시묶기_다르면_새버전저장_완료이벤트없음")
    void 다시묶기_다르면_새버전저장() {
        UUID admin = UUID.randomUUID();
        BidDocument document = reviewDocument(BidRequestState.REVIEW, DocumentStatus.DRAFT);
        ProposalSection s = oneSection(SectionStatus.DRAFTED);
        given(proposalService.getBlocks(s.getId())).willReturn(List.of(block(heading(1, "Crew")), block(paragraph("p1"))));
        given(documentVersionService.findLatestVersion(documentId)).willReturn(Optional.of(version(document, 3,
                Map.of("type", "doc", "content", List.of(heading(1, "I. Technical"), heading(2, "A Staffing"),
                        heading(1, "Crew"), paragraph("p1"))))));
        given(documentVersionService.saveVersion(eq(documentId), anyMap(), any(), eq(admin)))
                .willAnswer(inv -> version(document, 4, inv.getArgument(1)));

        Reassembly result = assembleService.reassemble(documentId, admin);

        ArgumentCaptor<Map<String, Object>> saved = ArgumentCaptor.forClass(Map.class);
        verify(documentVersionService).saveVersion(eq(documentId), saved.capture(), eq(ProposalAssembleService.CHANGE_SUMMARY), eq(admin));
        assertThat(result).isEqualTo(new Reassembly(null, 4, true));
        assertThat(saved.getValue()).isEqualTo(assembleService.buildDocument(documentId));
        assertThat(content(saved.getValue())).containsExactly(
                heading(1, "I. Technical"), heading(2, "A Staffing"), heading(3, "Crew"), paragraph("p1"));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("IT-10-168 7,8 TC-DOC-633 다시묶기_같으면_새버전없음")
    void 다시묶기_같으면_새버전없음() {
        BidDocument document = reviewDocument(BidRequestState.REVIEW, DocumentStatus.DRAFT);
        ProposalSection s = oneSection(SectionStatus.VERIFIED);
        given(proposalService.getBlocks(s.getId())).willReturn(List.of(block(paragraph("p1"))));
        Map<String, Object> reordered = new LinkedHashMap<>();
        reordered.put("content", List.of(heading(1, "I. Technical"), heading(2, "A Staffing"), paragraph("p1")));
        reordered.put("type", "doc");
        given(documentVersionService.findLatestVersion(documentId)).willReturn(Optional.of(version(document, 3, reordered)));

        Reassembly result = assembleService.reassemble(documentId, UUID.randomUUID());

        assertThat(result).isEqualTo(new Reassembly(null, 3, false));
        verify(documentVersionService, never()).saveVersion(any(), anyMap(), any(), any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @DisplayName("IT-10-168 7,8 TC-DOC-634 다시묶기_관리자검토아님_거절")
    void 다시묶기_관리자검토아님_거절() {
        BidDocument document = reviewDocument(BidRequestState.CONFIRMED, DocumentStatus.DRAFT);
        oneSection(SectionStatus.DRAFTED);
        given(documentVersionService.findLatestVersion(documentId)).willReturn(Optional.of(version(document, 3, Map.of())));

        Reassembly result = assembleService.reassemble(documentId, UUID.randomUUID());

        assertThat(result).isEqualTo(new Reassembly(ReassembleBlocker.NOT_IN_REVIEW, 3, false));
        verify(documentVersionService, never()).saveVersion(any(), anyMap(), any(), any());
    }

    @Test
    @DisplayName("IT-10-168 7,8 TC-DOC-635 다시묶기_잠긴문서_거절")
    void 다시묶기_잠긴문서_거절() {
        BidDocument document = reviewDocument(BidRequestState.REVIEW, DocumentStatus.LOCKED);
        oneSection(SectionStatus.DRAFTED);
        given(documentVersionService.findLatestVersion(documentId)).willReturn(Optional.of(version(document, 3, Map.of())));

        Reassembly result = assembleService.reassemble(documentId, UUID.randomUUID());

        assertThat(result).isEqualTo(new Reassembly(ReassembleBlocker.DOCUMENT_LOCKED, 3, false));
        verify(documentVersionService, never()).saveVersion(any(), anyMap(), any(), any());
    }

    @Test
    @DisplayName("IT-10-168 7,8 TC-DOC-636 다시묶기_작성중절_거절")
    void 다시묶기_작성중절_거절() {
        BidDocument document = reviewDocument(BidRequestState.REVIEW, DocumentStatus.DRAFT);
        ProposalSection done = TestHelper.withId(ProposalSection.builder().title("Done").status(SectionStatus.VERIFIED).build());
        ProposalSection drafting = TestHelper.withId(ProposalSection.builder().title("Writing").status(SectionStatus.DRAFTING).build());
        given(proposalService.getTree(documentId)).willReturn(List.of(
                new ChapterWithSections(chapter("I", "Technical"), List.of(done, drafting))));
        given(documentVersionService.findLatestVersion(documentId)).willReturn(Optional.of(version(document, 3, Map.of())));

        Reassembly result = assembleService.reassemble(documentId, UUID.randomUUID());

        assertThat(result).isEqualTo(new Reassembly(ReassembleBlocker.SECTION_DRAFTING, 3, false));
        verify(documentVersionService, never()).saveVersion(any(), anyMap(), any(), any());
    }

    @Test
    @DisplayName("IT-10-168 7,8 TC-DOC-637 다시묶기_장없음_거절")
    void 다시묶기_장없음_거절() {
        BidDocument document = reviewDocument(BidRequestState.REVIEW, DocumentStatus.DRAFT);
        given(proposalService.getTree(documentId)).willReturn(List.of());
        given(documentVersionService.findLatestVersion(documentId)).willReturn(Optional.of(version(document, 3, Map.of())));

        Reassembly result = assembleService.reassemble(documentId, UUID.randomUUID());

        assertThat(result).isEqualTo(new Reassembly(ReassembleBlocker.DOCUMENT_EMPTY, 3, false));
        verify(documentVersionService, never()).saveVersion(any(), anyMap(), any(), any());
    }

    @Test
    @DisplayName("IT-10-168 9 TC-DOC-638 다시묶기_버전없는문서_1버전저장")
    void 다시묶기_버전없는문서_1버전저장() {
        UUID admin = UUID.randomUUID();
        BidDocument document = reviewDocument(BidRequestState.REVIEW, DocumentStatus.DRAFT);
        ProposalSection s = oneSection(SectionStatus.DRAFTED);
        given(proposalService.getBlocks(s.getId())).willReturn(List.of(block(paragraph("p1"))));
        given(documentVersionService.findLatestVersion(documentId)).willReturn(Optional.empty());
        given(documentVersionService.saveVersion(eq(documentId), anyMap(), any(), eq(admin)))
                .willAnswer(inv -> version(document, 1, inv.getArgument(1)));

        Reassembly result = assembleService.reassemble(documentId, admin);

        assertThat(result).isEqualTo(new Reassembly(null, 1, true));
        verifyNoInteractions(eventPublisher);
    }
}
