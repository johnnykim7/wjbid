package com.biddingagency.domain.proposal.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.entity.BidFormInput;
import com.biddingagency.domain.bid.repository.BidFormInputRepository;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.repository.RequirementFulfillmentMapRepository;
import com.biddingagency.domain.compliance.service.ComplianceFixture;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.proposal.entity.FormInputType;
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
 * TC-DOC-436 ~ 451, 457 ~ 459: 정부 양식 절의 채움 검사와 본문 (CR-173, BIZ-132, BIZ-134, BIZ-135).
 * TC-DOC-750 ~ 759, 765: 고객이 정할 칸에 고객의 답을 넣은 본문 (CR-229, BIZ-177)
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
    @Mock private BidFormInputRepository formInputRepository;

    private final ComplianceFixture f = new ComplianceFixture();
    private FormFillService service;
    private ProposalSection section;
    private final List<ProposalBlock> savedBlocks = new ArrayList<>();

    @BeforeEach
    void setUp() {
        ProposalService proposalService = new ProposalService(chapterRepository, sectionRepository, blockRepository,
                verificationLogService, fulfillmentMapRepository);
        service = new FormFillService(proposalService, bidDocumentService, bidRequestService, documentReadingService,
                documentCompositionService, verificationLogService, formInputRepository);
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
        save(client("CAGE Code:", "CAGE code is not on file"));

        assertThat(List.<Object>of(boldTexts(), allText().endsWith("CAGE Code: [Client data required: CAGE code is not on file]")))
                .containsExactly(List.of("[Client data required: CAGE code is not on file]"), true);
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

    // ─── 고객의 답 (CR-229) ──────────────────────────────────────────

    /** 채움을 한 번 저장해 칸의 열쇠를 얻고, 고객의 답을 둔 뒤 같은 채움을 다시 저장한 본문 */
    private String bodyWith(String text, BidFormInput.BidFormInputBuilder answer, Map<String, Object>... fills) {
        section = formSection(text);
        assertThat(save(fills).status()).isEqualTo("SAVED");
        answered(0, answer);
        savedBlocks.clear();
        assertThat(save(fills).status()).isEqualTo("SAVED");
        return allText();
    }

    private void answered(int fieldIndex, BidFormInput.BidFormInputBuilder answer) {
        FormInputLayout.Field field = FormFillService.fields(section).get(fieldIndex);
        given(formInputRepository.findByBidRequestId(f.bidRequest.getId())).willReturn(List.of(
                answer.fieldKey(field.key()).inputType(field.type()).slotCount(field.slots().size()).build()));
    }

    private static BidFormInput.BidFormInputBuilder values(String... values) {
        return BidFormInput.builder().valuesJson(List.of(values));
    }

    private static BidFormInput.BidFormInputBuilder choice(int index) {
        return BidFormInput.builder().choiceIndex(index);
    }

    private FormInputType firstType() {
        return FormFillService.fields(section).get(0).type();
    }

    private int unanswered() {
        return FormFillService.unansweredCount(section, service.answers(f.bidRequest.getId()));
    }

    @Test
    @DisplayName("TC-DOC-750 서명자리_양식원문그대로_자리표시없음")
    void 서명자리_양식원문그대로_자리표시없음() {
        save(client("Signature:", "Signature by authorized officer"), client("Date:", "Date of signature by the offeror"));

        assertThat(FormFillService.fields(section)).extracting(FormInputLayout.Field::type)
                .containsExactly(FormInputType.SIGNATURE, FormInputType.SIGNATURE);
        assertThat(plainText()).isEqualTo(FORM);
        assertThat(unanswered()).isZero();
    }

    @Test
    @DisplayName("TC-DOC-751 빈상자둘이어짐_선택_선택한상자에X")
    void 빈상자둘이어짐_선택_선택한상자에X() {
        String body = bodyWith("The Offeror represents that it [ ] will, [ ] will not provide covered equipment.",
                choice(1), client("The Offeror represents that it", "The offeror decides this"));

        assertThat(body).isEqualTo("The Offeror represents that it [ ] will, [X] will not provide covered equipment.");
        assertThat(firstType()).isEqualTo(FormInputType.CHOICE);
        assertThat(FormFillService.fields(section).get(0).slots()).hasSize(2);
    }

    @Test
    @DisplayName("TC-DOC-752 YesNo밑줄_선택_선택한밑줄에X")
    void YesNo밑줄_선택_선택한밑줄에X() {
        String body = bodyWith("Is this item imported? Yes ____ No ____", choice(0),
                client("Is this item imported?", "The offeror decides this"));

        assertThat(body).isEqualTo("Is this item imported? Yes [X] No ____");
        assertThat(firstType()).isEqualTo(FormInputType.CHOICE);
    }

    @Test
    @DisplayName("TC-DOC-753 한줄밑줄여럿_빈칸마다값")
    void 한줄밑줄여럿_빈칸마다값() {
        String body = bodyWith("Regular Gasoline: Unit Price $____ Tax $____ Total $____", values("1.20", "0.30", "1.50"),
                client("Regular Gasoline:", "The offeror sets the amounts"));

        assertThat(body).isEqualTo("Regular Gasoline: Unit Price $1.20 Tax $0.30 Total $1.50");
        assertThat(boldTexts()).containsExactly("1.20", "0.30", "1.50");
        assertThat(FormFillService.fields(section).get(0).slots()).extracting(FormInputLayout.Slot::label)
                .containsExactly("Regular Gasoline: Unit Price $", "Tax $", "Total $");
    }

    @Test
    @DisplayName("TC-DOC-754 밑줄없음_채울자리바로뒤에값")
    void 밑줄없음_채울자리바로뒤에값() {
        String body = bodyWith("Name of Offeror:\nAddress", values("Sample Trading Co."),
                client("Name of Offeror:", "The offeror enters the name"));

        assertThat(body).isEqualTo("Name of Offeror: Sample Trading Co.\nAddress");
        assertThat(firstType()).isEqualTo(FormInputType.AFTER);
        assertThat(boldTexts()).containsExactly(" Sample Trading Co.");
    }

    @Test
    @DisplayName("TC-DOC-755 빈칸일부만답함_답한칸이고비운밑줄은원문")
    void 빈칸일부만답함_답한칸이고비운밑줄은원문() {
        String body = bodyWith("Unit Price $____ Tax $____ Total $____", values("0", "", "120.00"),
                client("Unit Price", "The offeror sets the amounts"));

        assertThat(body).isEqualTo("Unit Price $0 Tax $____ Total $120.00");
        assertThat(unanswered()).isZero();
    }

    @Test
    @DisplayName("TC-DOC-756 비워둠_양식원문그대로")
    void 비워둠_양식원문그대로() {
        String form = "Unit Price $____ Tax $____ Total $____";
        String body = bodyWith(form, BidFormInput.builder().leftBlank(true),
                client("Unit Price", "The offeror sets the amounts"));

        assertThat(body).isEqualTo(form);
        assertThat(boldTexts()).isEmpty();
        assertThat(unanswered()).isZero();
    }

    @Test
    @DisplayName("TC-DOC-757 AI가절을다시씀_같은칸이면답이다시들어감")
    void AI가절을다시씀_같은칸이면답이다시들어감() {
        section = formSection("(a) Place of performance for this offer: ______");
        save(client("(a) Place of performance for this offer:", "Not in the company file"));
        answered(0, values("Pyeongtaek, Korea"));
        savedBlocks.clear();

        save(client("performance for this offer:", "The offeror must state the place of performance"));

        assertThat(allText()).isEqualTo("(a) Place of performance for this offer: Pyeongtaek, Korea");
    }

    @Test
    @DisplayName("TC-DOC-758 칸종류나밑줄수가달라짐_답을쓰지않고자리표시")
    void 칸종류나밑줄수가달라짐_답을쓰지않고자리표시() {
        section = formSection("Unit Price $____ Tax $____ Total $____");
        save(client("Unit Price", "The offeror sets the amounts"));
        answered(0, values("1", "2", "3"));
        savedBlocks.clear();

        save(client("Unit Price", "The offeror sets the amounts"), client("Total $", "The offeror sets the total"));

        assertThat(allText()).startsWith("Unit Price $[Client data required: The offeror sets the amounts] Tax $____");
        assertThat(unanswered()).isEqualTo(2);
    }

    @Test
    @DisplayName("TC-DOC-759 AI가근거값으로채움_AI값을씀")
    void AI가근거값으로채움_AI값을씀() {
        section = formSection("UEI: ______");
        save(client("UEI:", "UEI is not on file"));
        answered(0, values("CUSTOMERVALUE"));
        savedBlocks.clear();

        save(fill("UEI:", "TEXT", "XBY4J73A66M4", "COMPANY", "uei"));

        assertThat(allText()).isEqualTo("UEI: XBY4J73A66M4");
        assertThat(FormFillService.fields(section)).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-765 saveFormFills_labelKo_고객칸에만남음")
    void saveFormFills_labelKo_고객칸에만남음() {
        Map<String, Object> named = client("CAGE Code:", "CAGE code is not on file");
        named.put("labelKo", "케이지 코드 " + "가".repeat(120));
        Map<String, Object> company = fill("UEI:", "TEXT", "XBY4J73A66M4", "COMPANY", "uei");
        company.put("labelKo", "고유 식별 번호");

        FormFillService.Result result = save(named, client("Offeror Name:", "Legal name is not on file"), company);

        assertThat(result.status()).isEqualTo("SAVED");
        assertThat(FormFillService.fields(section)).extracting(FormInputLayout.Field::labelKo)
                .containsExactly(null, "케이지 코드 " + "가".repeat(93));
        assertThat(section.getFormFillsJson()).filteredOn(m -> m.containsKey("labelKo")).hasSize(1);
    }
}
