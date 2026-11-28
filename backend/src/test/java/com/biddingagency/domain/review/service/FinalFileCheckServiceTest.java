package com.biddingagency.domain.review.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.ClientDocument;
import com.biddingagency.domain.bid.repository.ClientDocumentRepository;
import com.biddingagency.domain.compliance.entity.FulfillmentStatus;
import com.biddingagency.domain.compliance.entity.FulfillmentType;
import com.biddingagency.domain.compliance.entity.RequirementFulfillmentMap;
import com.biddingagency.domain.compliance.repository.RequirementFulfillmentMapRepository;
import com.biddingagency.domain.document.service.RequiredClientDocuments;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.BidPriceService;
import com.biddingagency.domain.bid.service.BidPriceService.Line;
import com.biddingagency.domain.bid.service.BidPriceService.Period;
import com.biddingagency.domain.bid.service.BidPriceService.PriceTable;
import com.biddingagency.domain.document.DocumentExportException;
import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.entity.DocumentType;
import com.biddingagency.domain.document.repository.BidDocumentVersionRepository;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.document.format.SubmissionFormatService;
import com.biddingagency.domain.document.service.DocumentPdfService;
import com.biddingagency.domain.document.service.DocumentPdfService.PageCount;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.setting.service.SystemSettingService;
import com.biddingagency.domain.proposal.entity.BlockType;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalChapter;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.service.DocumentComposition;
import com.biddingagency.domain.proposal.service.DocumentCompositionService;
import com.biddingagency.domain.proposal.service.ProposalAssembleService;
import com.biddingagency.domain.proposal.service.ProposalService;
import com.biddingagency.domain.review.dto.FinalFileCheckDto.View;
import com.biddingagency.domain.review.entity.FinalCheckStatus;
import com.biddingagency.domain.review.entity.FinalFileCheck;
import com.biddingagency.domain.review.repository.FinalFileCheckRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

/**
 * TC-COMP-048 ~ 058, 060 ~ 062, 067 ~ 070, 072: 최종 파일 검사와 그 뒤 바뀜 (CR-174, CR-173 4회차, BIZ-148)
 * TC-COMP-087, 088: 파일에 붙지 않은 필수 서류 (CR-210 8차, BIZ-148)
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FinalFileCheckServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 14, 12, 0);

    @Mock private FinalFileCheckRepository checkRepository;
    @Mock private BidRequestRepository bidRequestRepository;
    @Mock private BidDocumentService bidDocumentService;
    @Mock private BidDocumentVersionRepository versionRepository;
    @Mock private DocumentPdfService documentPdfService;
    @Mock private ProposalAssembleService assembleService;
    @Mock private ProposalService proposalService;
    @Mock private DocumentCompositionService documentCompositionService;
    @Mock private BidPriceService bidPriceService;
    @Mock private BidAnalysisService analysisService;
    @Mock private SystemSettingService systemSettingService;
    @Mock private RequirementFulfillmentMapRepository fulfillmentMapRepository;
    @Mock private ClientDocumentRepository clientDocumentRepository;

    private FinalFileCheckService service;
    private final List<ClientDocument> requiredDocs = new ArrayList<>();
    private final Map<UUID, ClientDocument> clientDocs = new HashMap<>();
    private SubmissionFormatService formats;
    private PageCount pageCount = new PageCount(1, 0, 0, 0, 0);
    private BidRequest bid;
    private BidDocument technical;
    private ProposalSection section;
    private final UUID adminId = UUID.randomUUID();
    private final Map<UUID, List<ProposalBlock>> blocks = new HashMap<>();
    private final List<FinalFileCheck> checks = new ArrayList<>();
    private Map<String, Object> latestJson;
    private Map<String, Object> builtJson;
    private int versionNo = 1;
    private PriceTable price = new PriceTable(BidPriceService.NOT_APPLICABLE, false, List.of(), null);
    private byte[] priceXlsx;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        formats = new SubmissionFormatService(systemSettingService);
        service = new FinalFileCheckService(checkRepository, bidRequestRepository, bidDocumentService,
                versionRepository, documentPdfService, assembleService, proposalService, documentCompositionService,
                bidPriceService, analysisService, formats,
                new RequiredClientDocuments(fulfillmentMapRepository, clientDocumentRepository), new ObjectMapper(), clock);

        Opportunity opportunity = TestHelper.withId(Opportunity.builder().build());
        bid = TestHelper.withId(BidRequest.builder().opportunity(opportunity).state(BidRequestState.REVIEW)
                .stateHistory(new ArrayList<>()).build());
        given(bidRequestRepository.findByIdWithDetails(bid.getId())).willReturn(Optional.of(bid));
        given(documentCompositionService.compose(opportunity.getId())).willReturn(new DocumentComposition(
                List.of(DocumentType.TECHNICAL_PROPOSAL), DocumentType.TECHNICAL_PROPOSAL, Map.of()));

        technical = TestHelper.withId(BidDocument.builder().bidRequest(bid)
                .documentType(DocumentType.TECHNICAL_PROPOSAL).build());
        given(bidDocumentService.findOptionalByBidRequestAndType(bid.getId(), DocumentType.TECHNICAL_PROPOSAL))
                .willReturn(Optional.of(technical));
        given(versionRepository.findLatestVersion(technical.getId())).willAnswer(inv -> Optional.of(
                BidDocumentVersion.builder().document(technical).versionNo(versionNo).contentJson(latestJson).build()));
        given(assembleService.buildDocument(technical.getId())).willAnswer(inv -> builtJson);
        given(documentPdfService.export(technical.getId())).willAnswer(inv -> new DocumentPdfService.Exported(
                "technical_proposal.pdf", new byte[0], pageCount, formats.effective(technical)));

        ProposalChapter chapter = TestHelper.withId(ProposalChapter.builder().documentId(technical.getId()).build());
        section = TestHelper.withId(ProposalSection.builder().chapterId(chapter.getId()).title("Technical Approach").build());
        given(proposalService.getChapters(technical.getId())).willReturn(List.of(chapter));
        given(proposalService.getSections(chapter.getId())).willReturn(List.of(section));
        blocks.put(section.getId(), new ArrayList<>(List.of(block("We provide grounds maintenance."))));
        given(proposalService.getBlocks(any())).willAnswer(inv -> blocks.getOrDefault(inv.<UUID>getArgument(0), List.of()));

        given(bidPriceService.adminTable(bid.getId())).willAnswer(inv -> price);
        given(bidPriceService.adminExport(bid.getId())).willAnswer(inv -> priceXlsx);

        given(checkRepository.save(any())).willAnswer(inv -> {
            FinalFileCheck check = TestHelper.withId(inv.<FinalFileCheck>getArgument(0));
            checks.add(check);
            return check;
        });
        given(checkRepository.findFirstByBidRequestIdOrderByCheckedAtDesc(any()))
                .willAnswer(inv -> checks.isEmpty() ? Optional.empty() : Optional.of(checks.get(checks.size() - 1)));

        given(fulfillmentMapRepository.findByBidRequestId(bid.getId())).willAnswer(inv -> requiredDocs.stream()
                .map(d -> RequirementFulfillmentMap.builder().bidRequest(bid).fulfillmentType(FulfillmentType.CLIENT_DOCUMENT)
                        .clientDocument(d).status(FulfillmentStatus.FULFILLED).build())
                .toList());
        given(clientDocumentRepository.findAllById(any())).willAnswer(inv -> {
            List<ClientDocument> found = new ArrayList<>();
            inv.<Iterable<UUID>>getArgument(0).forEach(id -> {
                if (clientDocs.containsKey(id)) found.add(clientDocs.get(id));
            });
            return found;
        });

        givenVersion(heading(2, "Technical Approach"), paragraph("We provide grounds maintenance."));
    }

    private ClientDocument clientDocument(String fileName, String sha256) {
        ClientDocument doc = TestHelper.withId(ClientDocument.builder().fileName(fileName).pageCount(2)
                .contentSha256(sha256).build());
        clientDocs.put(doc.getId(), doc);
        return doc;
    }

    private static Map<String, Object> evidence(ClientDocument doc) {
        return Map.of("type", "evidencePages", "attrs", Map.of("clientDocumentId", doc.getId().toString(),
                "fileName", doc.getFileName(), "pageFrom", 1, "pageTo", 1));
    }

    private void givenVersion(Map<String, Object>... nodes) {
        latestJson = Map.of("type", "doc", "content", List.of(nodes));
        builtJson = latestJson;
    }

    private void givenPrice(String description, String unitPrice) throws IOException {
        price = new PriceTable("DONE", true, List.of(new Period("BASE", List.of(new Line("0001", description,
                new BigDecimal("12"), "MO", null, new BigDecimal(unitPrice), null)), null)), null);
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Base Period");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("CLIN");
            header.createCell(1).setCellValue("Description");
            header.createCell(2).setCellValue("Quantity");
            Row line = sheet.createRow(1);
            line.createCell(0).setCellValue("0001");
            line.createCell(1).setCellValue(description);
            line.createCell(2).setCellValue(12);
            workbook.write(out);
            priceXlsx = out.toByteArray();
        }
    }

    private ProposalBlock block(String text) {
        return TestHelper.withId(ProposalBlock.builder().sectionId(section.getId()).blockType(BlockType.PARAGRAPH)
                .contentJson(paragraph(text)).build());
    }

    private static Map<String, Object> paragraph(String text) {
        return Map.of("type", "paragraph", "content", List.of(Map.of("type", "text", "text", text)));
    }

    private static Map<String, Object> heading(int level, String text) {
        return Map.of("type", "heading", "attrs", Map.of("level", level),
                "content", List.of(Map.of("type", "text", "text", text)));
    }

    private static Map<String, Object> evidencePages(String text) {
        return Map.of("type", "evidencePages", "attrs", Map.of("fileName", "license.pdf"),
                "content", List.of(Map.of("type", "text", "text", text)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> counts(View view, String fileKind) {
        return (Map<String, Object>) file(view, fileKind).get("counts");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> hits(View view, String fileKind) {
        return (List<Map<String, Object>>) file(view, fileKind).get("hits");
    }

    private static Map<String, Object> file(View view, String fileKind) {
        return view.files().stream().filter(f -> fileKind.equals(f.get("fileKind"))).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("TC-COMP-048 최종검사_자리표시_걸림")
    void 최종검사_자리표시_걸림() {
        givenVersion(heading(2, "Company Data"), paragraph("Our UEI is [Client data required: UEI]."));

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF)).containsExactly(
                Map.entry(FinalFileCheckService.FINAL_PLACEHOLDER, 1L));
        assertThat(hits(view, FinalFileCheckService.DOCUMENT_PDF).get(0))
                .containsEntry("sectionTitle", "Company Data").containsEntry("quote", "[Client data required: UEI]");
    }

    @Test
    @DisplayName("TC-COMP-049 최종검사_괄호밖한글_걸림")
    void 최종검사_괄호밖한글_걸림() {
        givenVersion(heading(2, "Licenses"), paragraph("We hold 건설업 등록증"));

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF))
                .containsEntry(FinalFileCheckService.FINAL_MARKER, 1L);
    }

    @Test
    @DisplayName("TC-COMP-050 최종검사_양식절REQID_걸림")
    void 최종검사_양식절REQID_걸림() {
        givenVersion(heading(2, "SF 1449"), paragraph("Block 17a: offeror name per REQ-003"));

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF))
                .containsEntry(FinalFileCheckService.FINAL_MARKER, 1L);
    }

    @Test
    @DisplayName("TC-COMP-051 최종검사_엑셀칸한글_걸림")
    void 최종검사_엑셀칸한글_걸림() throws IOException {
        givenPrice("조경 용역", "1000.00");

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.PRICE_XLSX))
                .containsExactly(Map.entry(FinalFileCheckService.FINAL_MARKER, 1L));
        assertThat(hits(view, FinalFileCheckService.PRICE_XLSX).get(0)).containsEntry("cell", "B2");
    }

    @Test
    @DisplayName("TC-COMP-052 최종검사_블록없는절_걸림")
    void 최종검사_블록없는절_걸림() {
        blocks.put(section.getId(), new ArrayList<>());

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF))
                .containsExactly(Map.entry(FinalFileCheckService.FINAL_EMPTY, 1L));
        assertThat(hits(view, FinalFileCheckService.DOCUMENT_PDF).get(0)).containsEntry("sectionTitle", "Technical Approach");
    }

    @Test
    @DisplayName("TC-COMP-053 최종검사_붙임쪽없음_걸림")
    void 최종검사_붙임쪽없음_걸림() {
        given(documentPdfService.export(technical.getId()))
                .willThrow(new DocumentExportException(List.of("license.pdf p.2: 파일을 찾지 못했습니다")));

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF))
                .containsExactly(Map.entry(FinalFileCheckService.FINAL_ATTACHMENT, 1L));
    }

    @Test
    @DisplayName("TC-COMP-054 최종검사_붙인원본쪽한글_안셈")
    void 최종검사_붙인원본쪽한글_안셈() {
        givenVersion(heading(2, "Licenses"), paragraph("See the attached license."), evidencePages("건설업 등록증 원본"));

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF)).doesNotContainKey(FinalFileCheckService.FINAL_MARKER);
    }

    @Test
    @DisplayName("TC-COMP-055 최종검사_판이본문과다름_걸림")
    void 최종검사_판이본문과다름_걸림() {
        builtJson = Map.of("type", "doc", "content", List.of(heading(2, "Technical Approach"),
                paragraph("We provide grounds maintenance weekly.")));

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF))
                .containsExactly(Map.entry(FinalFileCheckService.FINAL_BEHIND, 1L));
    }

    @Test
    @DisplayName("TC-COMP-056 최종검사_파일만들기실패_기록")
    void 최종검사_파일만들기실패_기록() {
        given(documentPdfService.export(technical.getId())).willThrow(new RuntimeException("font not found"));

        View view = service.run(bid.getId(), adminId);

        assertThat(view.status()).isEqualTo(FinalCheckStatus.FAILED);
        assertThat(view.failureReason()).contains("TECHNICAL_PROPOSAL");
    }

    @Test
    @DisplayName("TC-COMP-066 최종검사_파일만들기실패_그파일에사유")
    void 최종검사_파일만들기실패_그파일에사유() {
        given(documentPdfService.export(technical.getId())).willThrow(new RuntimeException("font not found"));

        View view = service.run(bid.getId(), adminId);

        assertThat(file(view, "DOCUMENT_PDF").get("failureReason")).isEqualTo("font not found");
    }

    @Test
    @DisplayName("IT-10-134 3 최종검사_파일만들기실패_그파일사유와막는이유")
    void 최종검사_파일만들기실패_그파일사유와막는이유() {
        given(documentPdfService.export(technical.getId())).willThrow(new RuntimeException("font not found"));
        service.run(bid.getId(), adminId);

        View latest = service.latest(bid.getId());

        assertThat(file(latest, "DOCUMENT_PDF").get("failureReason")).isEqualTo("font not found");
        assertThat(FinalFileCheckService.blockers(latest)).containsEntry(FinalFileCheckService.FINAL_FAILED, 1L);
    }

    @Test
    @DisplayName("TC-COMP-057 최종검사_상태밖_거부")
    void 최종검사_상태밖_거부() {
        ReflectionTestUtils.setField(bid, "state", BidRequestState.GENERATING);

        assertThatThrownBy(() -> service.run(bid.getId(), adminId))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        then(checkRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("TC-COMP-058 최종검사_깨끗한파일_걸림없음")
    void 최종검사_깨끗한파일_걸림없음() throws IOException {
        givenPrice("Grounds maintenance", "1000.00");

        View view = service.run(bid.getId(), adminId);

        assertThat(view.files()).extracting(f -> f.get("counts")).containsOnly(Map.of());
        assertThat(checks.get(0).getInputHash()).hasSize(64);
    }

    @Test
    @DisplayName("TC-COMP-060 제출검사_검사뒤판바뀜_STALE하나만")
    void 제출검사_검사뒤판바뀜_STALE하나만() {
        givenVersion(heading(2, "Company Data"), paragraph("Our UEI is [Client data required: UEI]."));
        service.run(bid.getId(), adminId);
        versionNo = 2;

        Map<String, Long> blockers = FinalFileCheckService.blockers(service.latest(bid.getId()));

        assertThat(blockers).containsExactly(Map.entry(FinalFileCheckService.FINAL_STALE, 1L));
    }

    @Test
    @DisplayName("TC-COMP-061 제출검사_검사뒤단가바뀜_STALE")
    void 제출검사_검사뒤단가바뀜_STALE() throws IOException {
        givenPrice("Grounds maintenance", "1000.00");
        service.run(bid.getId(), adminId);
        givenPrice("Grounds maintenance", "1100.00");

        Map<String, Long> blockers = FinalFileCheckService.blockers(service.latest(bid.getId()));

        assertThat(blockers).containsExactly(Map.entry(FinalFileCheckService.FINAL_STALE, 1L));
    }

    @Test
    @DisplayName("TC-COMP-067 최종검사_쪽수제한넘음_걸림")
    void 최종검사_쪽수제한넘음_걸림() {
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 2));
        pageCount = new PageCount(3, 0, 0, 0, 0);

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF)).containsExactly(
                Map.entry(FinalFileCheckService.FINAL_PAGE_LIMIT, 1L));
        assertThat(hits(view, FinalFileCheckService.DOCUMENT_PDF).get(0))
                .containsEntry("pageCount", 3).containsEntry("pageLimit", 2);
    }

    @Test
    @DisplayName("TC-COMP-068 최종검사_표지와붙임빼고셈")
    void 최종검사_표지와붙임빼고셈() {
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 3,
                SubmissionFormatService.PAGE_LIMIT_EXCLUDES, List.of("TITLE_PAGE", "CLIENT_ATTACHMENTS")));
        pageCount = new PageCount(6, 1, 0, 0, 2);

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF))
                .doesNotContainKey(FinalFileCheckService.FINAL_PAGE_LIMIT);
    }

    @Test
    @DisplayName("TC-COMP-069 최종검사_빼는것없으면_표지도셈")
    void 최종검사_빼는것없으면_표지도셈() {
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 3));
        pageCount = new PageCount(4, 1, 0, 0, 0);

        View view = service.run(bid.getId(), adminId);

        assertThat(hits(view, FinalFileCheckService.DOCUMENT_PDF).get(0))
                .containsEntry("code", FinalFileCheckService.FINAL_PAGE_LIMIT).containsEntry("pageCount", 4);
    }

    @Test
    @DisplayName("TC-COMP-070 최종검사_쪽수제한없음_안셈")
    void 최종검사_쪽수제한없음_안셈() {
        pageCount = new PageCount(30, 0, 0, 0, 0);

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF))
                .doesNotContainKey(FinalFileCheckService.FINAL_PAGE_LIMIT);
    }

    @Test
    @DisplayName("TC-COMP-072 제출검사_검사뒤서식바뀜_STALE")
    void 제출검사_검사뒤서식바뀜_STALE() {
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 20));
        service.run(bid.getId(), adminId);
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 10));

        Map<String, Long> blockers = FinalFileCheckService.blockers(service.latest(bid.getId()));

        assertThat(blockers).containsExactly(Map.entry(FinalFileCheckService.FINAL_STALE, 1L));
    }

    @Test
    @DisplayName("IT-10-132 5 검사뒤다시기획으로쪽수제한바뀜_FINAL_STALE")
    void 검사뒤다시기획으로쪽수제한바뀜_FINAL_STALE() {
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 25));
        service.run(bid.getId(), adminId);
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 20));

        assertThat(FinalFileCheckService.blockers(service.latest(bid.getId())))
                .containsKey(FinalFileCheckService.FINAL_STALE);
    }

    @Test
    @DisplayName("IT-10-144 3 쪽수초과_센쪽수는표지와붙임뺀수")
    void 쪽수초과_센쪽수는표지와붙임뺀수() {
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 2,
                SubmissionFormatService.PAGE_LIMIT_EXCLUDES, List.of("TITLE_PAGE", "CLIENT_ATTACHMENTS")));
        pageCount = new PageCount(6, 1, 0, 0, 2);

        View view = service.run(bid.getId(), adminId);

        assertThat(hits(view, FinalFileCheckService.DOCUMENT_PDF).get(0))
                .containsEntry("code", FinalFileCheckService.FINAL_PAGE_LIMIT).containsEntry("pageCount", 3);
    }

    @Test
    @DisplayName("IT-10-145 3 전체쪽은넘어도_표지와붙임빼면제한안_안걸림")
    void 전체쪽은넘어도_표지와붙임빼면제한안_안걸림() {
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 3,
                SubmissionFormatService.PAGE_LIMIT_EXCLUDES, List.of("TITLE_PAGE", "CLIENT_ATTACHMENTS")));
        pageCount = new PageCount(6, 1, 0, 0, 2);

        View view = service.run(bid.getId(), adminId);

        assertThat(counts(view, FinalFileCheckService.DOCUMENT_PDF))
                .doesNotContainKey(FinalFileCheckService.FINAL_PAGE_LIMIT);
    }

    @Test
    @DisplayName("IT-10-164 5 TC-DOC-624 쪽수세기_목차간지_빼는것만뺌")
    void 쪽수세기_목차간지_빼는것만뺌() {
        technical.replaceSubmissionFormat(Map.of(SubmissionFormatService.PAGE_LIMIT, 15,
                SubmissionFormatService.PAGE_LIMIT_EXCLUDES, List.of("TITLE_PAGE", "TABLE_OF_CONTENTS", "DIVIDERS")));
        pageCount = new PageCount(20, 1, 1, 2, 3);

        View view = service.run(bid.getId(), adminId);

        assertThat(hits(view, FinalFileCheckService.DOCUMENT_PDF).get(0))
                .containsEntry("code", FinalFileCheckService.FINAL_PAGE_LIMIT).containsEntry("pageCount", 16);
    }

    @Test
    @DisplayName("TC-COMP-062 제출검사_지문같고걸림없음_FINAL없음")
    void 제출검사_지문같고걸림없음_FINAL없음() throws IOException {
        givenPrice("Grounds maintenance", "1000.00");
        service.run(bid.getId(), adminId);
        givenPrice("Grounds maintenance", "1000.0");

        Map<String, Long> blockers = FinalFileCheckService.blockers(service.latest(bid.getId()));

        assertThat(blockers).isEmpty();
    }

    @Test
    @DisplayName("IT-10-160 1 TC-COMP-087 최종검사_붙지않은필수서류_걸림")
    void 최종검사_붙지않은필수서류_걸림() {
        ClientDocument attached = clientDocument("license.pdf", "aaa");
        ClientDocument required = clientDocument("insurance.pdf", "bbb");
        ClientDocument copy = clientDocument("insurance_copy.pdf", "bbb");
        ClientDocument missing = clientDocument("resume.pdf", "ccc");
        requiredDocs.addAll(List.of(attached, required, missing));
        givenVersion(heading(2, "Technical Approach"), paragraph("We provide grounds maintenance."),
                evidence(attached), evidence(copy));

        View view = service.run(bid.getId(), adminId);

        assertThat(List.<Object>of(counts(view, FinalFileCheckService.CLIENT_DOCUMENTS),
                hits(view, FinalFileCheckService.CLIENT_DOCUMENTS).stream().map(h -> h.get("quote")).toList(),
                FinalFileCheckService.blockers(view)))
                .containsExactly(Map.of(FinalFileCheckService.FINAL_UNATTACHED, 1L), List.of("resume.pdf"),
                        Map.of(FinalFileCheckService.FINAL_UNATTACHED, 1L));
    }

    @Test
    @DisplayName("IT-10-160 2 TC-COMP-088 최종검사_필수서류칸바뀜_다시검사")
    void 최종검사_필수서류칸바뀜_다시검사() {
        ClientDocument attached = clientDocument("license.pdf", "aaa");
        requiredDocs.add(attached);
        givenVersion(heading(2, "Technical Approach"), paragraph("We provide grounds maintenance."), evidence(attached));
        service.run(bid.getId(), adminId);
        requiredDocs.add(clientDocument("resume.pdf", "ccc"));

        Map<String, Long> blockers = FinalFileCheckService.blockers(service.latest(bid.getId()));

        assertThat(blockers).containsExactly(Map.entry(FinalFileCheckService.FINAL_STALE, 1L));
    }
}
