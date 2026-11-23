package com.biddingagency.domain.proposal.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.repository.RequirementFulfillmentMapRepository;
import com.biddingagency.domain.compliance.service.ComplianceFixture;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.entity.VerificationTargetType;
import com.biddingagency.domain.proposal.repository.ProposalBlockRepository;
import com.biddingagency.domain.proposal.repository.ProposalChapterRepository;
import com.biddingagency.domain.proposal.repository.ProposalSectionRepository;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

/**
 * TC-DOC-436 ~ 451, 457 ~ 459: 정부 양식 절의 채움 검사와 본문 (CR-173, BIZ-132, BIZ-134, BIZ-135)
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FormFillServiceTest {

    private static final String FORM = "SECTION K\nOfferor Name: ______\nUEI: ______\n"
            + "(i) will (ii) will not provide covered telecommunications\nSignature: ______ Date: ______"
            + FormSourceService.PAGE_BREAK + "Page two\nCAGE Code: ______";
    private static final String READING_ID = UUID.randomUUID().toString();

    @Mock private ProposalChapterRepository chapterRepository;
    @Mock private ProposalSectionRepository sectionRepository;
    @Mock private ProposalBlockRepository blockRepository;
    @Mock private RequirementFulfillmentMapRepository fulfillmentMapRepository;
    @Mock private VerificationLogService verificationLogService;
    @Mock private BidDocumentService bidDocumentService;
    @Mock private BidRequestService bidRequestService;
    @Mock private DocumentReadingService documentReadingService;
    @Mock private DocumentCompositionService documentCompositionService;

    private final ComplianceFixture f = new ComplianceFixture();
    private FormFillService service;
    private ProposalSection section;
    private final List<ProposalBlock> savedBlocks = new ArrayList<>();

    @BeforeEach
    void setUp() {
        ProposalService proposalService = new ProposalService(chapterRepository, sectionRepository, blockRepository,
                verificationLogService, fulfillmentMapRepository);
        service = new FormFillService(proposalService, bidDocumentService, bidRequestService, documentReadingService,
                documentCompositionService, verificationLogService);
        section = formSection(FORM);
        given(chapterRepository.findById(f.chapter.getId())).willReturn(Optional.of(f.chapter));
        given(bidDocumentService.findById(f.document.getId())).willReturn(f.document);
        given(bidRequestService.findByIdWithDetails(f.bidRequest.getId())).willReturn(f.bidRequest);
        Notice notice = Notice.builder().opportunity(f.opportunity).extractedFactsJsonRaw(
                "[{\"key\":\"placeOfPerformance\",\"value\":\"Camp Humphreys, Korea\"},"
                        + "{\"key\":\"coveredTelecom\",\"value\":\"Offeror will not provide covered telecommunications\"},"
                        + "{\"key\":\"placeKo\",\"value\":\"평택\"}]").build();
        given(documentCompositionService.designNotice(f.opportunityId())).willReturn(Optional.of(notice));
        given(documentReadingService.sourceDocuments(f.bidRequest.getId(), List.of(READING_ID))).willReturn(List.of(Map.of(
                "readingId", READING_ID, "fileName", "sam_registration.pdf",
                "facts", List.of(Map.of("key", "legalName", "value", "WOOJIN E&C CO., LTD.")))));
        given(verificationLogService.nextAttempt(VerificationTargetType.PROPOSAL_SECTION, section.getId())).willReturn(3);
        given(blockRepository.save(any())).willAnswer(call -> {
            savedBlocks.add(call.getArgument(0));
            return call.getArgument(0);
        });
    }

    private ProposalSection formSection(String text) {
        Map<String, Object> formSource = new LinkedHashMap<>();
        formSource.put("sourceFile", "RFP.pdf");
        formSource.put("pageFrom", 5);
        formSource.put("pageTo", 6);
        formSource.put("text", text);
        ProposalSection s = TestHelper.withId(ProposalSection.builder().chapterId(f.chapter.getId())
                .title("FAR 52.204-24").formSourceJson(text == null ? null : formSource).build());
        given(sectionRepository.findById(s.getId())).willReturn(Optional.of(s));
        return s;
    }

    private static Map<String, Object> fill(String anchor, String kind, String value, String source, String sourceKey) {
        Map<String, Object> m = new HashMap<>();
        m.put("anchor", anchor);
        m.put("kind", kind);
        m.put("value", value);
        m.put("source", source);
        m.put("sourceKey", sourceKey);
        return m;
    }

    private static Map<String, Object> client(String anchor, String reason) {
        Map<String, Object> m = fill(anchor, "TEXT", "", "CLIENT", null);
        m.put("reason", reason);
        return m;
    }

    private static Map<String, Object> fact(String anchor, String readingId, String key, String value) {
        Map<String, Object> m = fill(anchor, "TEXT", value, "FACT", key);
        m.put("readingId", readingId);
        return m;
    }

    private FormFillService.Result save(Map<String, Object>... fills) {
        return service.save(section.getId(), List.of(fills));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> nodes(ProposalBlock block) {
        return (List<Map<String, Object>>) block.getContentJson().get("content");
    }

    private List<String> boldTexts() {
        List<String> out = new ArrayList<>();
        for (ProposalBlock b : savedBlocks) {
            for (Map<String, Object> n : nodes(b)) {
                if (n.containsKey("marks")) out.add((String) n.get("text"));
            }
        }
        return out;
    }

    private String plainText() {
        List<String> pages = new ArrayList<>();
        for (ProposalBlock b : savedBlocks) {
            StringBuilder sb = new StringBuilder();
            for (Map<String, Object> n : nodes(b)) {
                if (!n.containsKey("marks")) sb.append(n.get("text"));
            }
            pages.add(sb.toString());
        }
        return String.join(FormSourceService.PAGE_BREAK, pages);
    }

    private String allText() {
        StringBuilder sb = new StringBuilder();
        for (ProposalBlock b : savedBlocks) {
            for (Map<String, Object> n : nodes(b)) sb.append(n.get("text"));
        }
        return sb.toString();
    }

    @Test
    @DisplayName("TC-DOC-436 채움_자리없음_거부")
    void 채움_자리없음_거부() {
        FormFillService.Result result = save(fill("Phone Number:", "TEXT", "Woojin E&C", "COMPANY", "companyName"));

        assertThat(List.<Object>of(result.status(), String.join(" ", result.reasons()).contains("Phone Number:")))
                .containsExactly("REJECTED", true);
    }

    @Test
    @DisplayName("TC-DOC-437 채움_자리두번_거부")
    void 채움_자리두번_거부() {
        FormFillService.Result result = save(fill("will", "CHECK", "", "NOTICE", "coveredTelecom"));

        assertThat(List.<Object>of(result.status(), String.join(" ", result.reasons()).contains("\"will\"")))
                .containsExactly("REJECTED", true);
    }

    @Test
    @DisplayName("TC-DOC-438 채움_회원칸값다름_거부")
    void 채움_회원칸값다름_거부() {
        assertThat(save(fill("UEI:", "TEXT", "ABC123DEF456", "COMPANY", "uei")).status()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("TC-DOC-439 채움_고객서류사실값_통과")
    void 채움_고객서류사실값_통과() {
        assertThat(save(fact("Offeror Name:", READING_ID, "legalName", "WOOJIN E&C CO., LTD.")).status()).isEqualTo("SAVED");
    }

    @Test
    @DisplayName("TC-DOC-440 채움_남의서류사실_거부")
    void 채움_남의서류사실_거부() {
        String otherReading = UUID.randomUUID().toString();

        assertThat(save(fact("Offeror Name:", otherReading, "legalName", "WOOJIN E&C CO., LTD.")).status()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("TC-DOC-441 채움_공고사실값다름_거부")
    void 채움_공고사실값다름_거부() {
        assertThat(save(fill("Offeror Name:", "TEXT", "Osan AB", "NOTICE", "placeOfPerformance")).status()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("TC-DOC-442 채움_서명자리_고객칸아님_거부")
    void 채움_서명자리_고객칸아님_거부() {
        FormFillService.Result result = save(fill("Signature:", "TEXT", "Woojin E&C", "COMPANY", "companyName"));

        assertThat(List.<Object>of(result.status(), String.join(" ", result.reasons()).contains("서명")))
                .containsExactly("REJECTED", true);
    }

    @Test
    @DisplayName("TC-DOC-443 채움_고객칸이유없음_거부")
    void 채움_고객칸이유없음_거부() {
        assertThat(save(client("Signature:", " ")).status()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("TC-DOC-444 채움_빈목록_거부")
    void 채움_빈목록_거부() {
        assertThat(service.save(section.getId(), List.of()).status()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("TC-DOC-445 채움_양식원문없는절_거부")
    void 채움_양식원문없는절_거부() {
        ProposalSection plain = formSection(null);

        assertThatThrownBy(() -> service.save(plain.getId(), List.of(client("Signature:", "Signature by authorized officer"))))
                .isInstanceOf(IllegalArgumentException.class);
        then(blockRepository).should(never()).deleteBySectionId(any());
    }

    @Test
    @DisplayName("TC-DOC-446 본문_TEXT_다음밑줄을값으로")
    void 본문_TEXT_다음밑줄을값으로() {
        save(fill("Offeror Name:", "TEXT", "Woojin E&C", "COMPANY", "companyName"));

        assertThat(List.<Object>of(boldTexts(), allText().contains("Offeror Name: Woojin E&C\nUEI: ______")))
                .containsExactly(List.of("Woojin E&C"), true);
    }

    @Test
    @DisplayName("TC-DOC-447 본문_CHECK_앞에표시")
    void 본문_CHECK_앞에표시() {
        save(fill("(ii) will not", "CHECK", "", "NOTICE", "coveredTelecom"));

        assertThat(List.<Object>of(boldTexts(), allText().contains("(i) will [X] (ii) will not provide")))
                .containsExactly(List.of("[X] "), true);
    }

    @Test
    @DisplayName("TC-DOC-448 본문_CLIENT_자리표시")
    void 본문_CLIENT_자리표시() {
        save(client("Signature:", "Signature by authorized officer"));

        assertThat(List.<Object>of(boldTexts(), allText().contains("Signature: [Client data required: Signature by authorized officer] Date: ______")))
                .containsExactly(List.of("[Client data required: Signature by authorized officer]"), true);
    }

    @Test
    @DisplayName("TC-DOC-449 본문_채우지않은글_원문그대로")
    void 본문_채우지않은글_원문그대로() {
        save(fill("UEI:", "TEXT", "XBY4J73A66M4", "COMPANY", "uei"));

        assertThat(plainText()).isEqualTo(FORM.replace("UEI: ______", "UEI: "));
    }

    @Test
    @DisplayName("TC-DOC-450 저장_통과_작성끝_검증기록")
    void 저장_통과_작성끝_검증기록() {
        section.markDrafting();

        save(fill("CAGE Code:", "TEXT", "438PF", "COMPANY", "cageCode"), client("Date:", "Date of signature by the offeror"));

        assertThat(List.<Object>of(section.getStatus(), section.getFormFillsJson().size(), savedBlocks.size()))
                .containsExactly(SectionStatus.DRAFTED, 2, 2);
        then(verificationLogService).should().recordRule(eq(VerificationTargetType.PROPOSAL_SECTION), eq(section.getId()),
                eq(List.of()), any(), eq(3));
    }

    @Test
    @DisplayName("TC-DOC-451 저장_탈락_상태그대로_검증기록")
    void 저장_탈락_상태그대로_검증기록() {
        section.markDrafting();

        save(fill("UEI:", "TEXT", "ABC123DEF456", "COMPANY", "uei"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> findings = ArgumentCaptor.forClass(List.class);
        then(verificationLogService).should().recordRule(eq(VerificationTargetType.PROPOSAL_SECTION), eq(section.getId()),
                findings.capture(), any(), eq(3));
        assertThat(List.<Object>of(section.getStatus(), savedBlocks.size(), findings.getValue().get(0).contains("ABC123DEF456")))
                .containsExactly(SectionStatus.DRAFTING, 0, true);
    }

    @Test
    @DisplayName("TC-DOC-457 채움_한글값_거부")
    void 채움_한글값_거부() {
        FormFillService.Result result = save(fill("Offeror Name:", "TEXT", "평택", "NOTICE", "placeKo"));

        assertThat(List.<Object>of(result.status(), String.join(" ", result.reasons()).contains("한글")))
                .containsExactly("REJECTED", true);
    }

    @Test
    @DisplayName("TC-DOC-458 저장_양식원문있는절_본문블록거부")
    void 저장_양식원문있는절_본문블록거부() {
        ProposalService proposalService = new ProposalService(chapterRepository, sectionRepository, blockRepository,
                verificationLogService, fulfillmentMapRepository);

        assertThatThrownBy(() -> proposalService.replaceBlocks(section.getId(), List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("save_form_fills");
    }

    @Test
    @DisplayName("TC-DOC-459 다시검사_출처값바뀜_다시작성대상")
    void 다시검사_출처값바뀜_다시작성대상() {
        save(fill("UEI:", "TEXT", "XBY4J73A66M4", "COMPANY", "uei"));
        ReflectionTestUtils.setField(f.member, "uei", "NEWUEI000001");

        FormFillService.Result result = service.recheck(section.getId());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> findings = ArgumentCaptor.forClass(List.class);
        then(verificationLogService).should(org.mockito.Mockito.times(2)).recordRule(eq(VerificationTargetType.PROPOSAL_SECTION),
                eq(section.getId()), findings.capture(), any(), eq(3));
        assertThat(List.<Object>of(result.status(), section.getStatus(), findings.getAllValues().get(1).isEmpty()))
                .containsExactly("REJECTED", SectionStatus.NEEDS_REGEN, false);
    }

    @Test
    @DisplayName("IT-11-037 5 TC-DOC-600 지금출처로다시검사_기록과상태그대로")
    void 지금출처로다시검사_기록과상태그대로() {
        save(fill("UEI:", "TEXT", "XBY4J73A66M4", "COMPANY", "uei"));
        SectionStatus before = section.getStatus();
        List<String> same = service.currentReasons(section);
        ReflectionTestUtils.setField(f.member, "uei", "NEWUEI000001");

        List<String> changed = service.currentReasons(section);

        then(verificationLogService).should(org.mockito.Mockito.times(1)).recordRule(eq(VerificationTargetType.PROPOSAL_SECTION),
                eq(section.getId()), any(), any(), eq(3));
        assertThat(List.<Object>of(same.isEmpty(), changed.isEmpty(), section.getStatus()))
                .containsExactly(true, false, before);
    }
}
