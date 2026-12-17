package com.biddingagency.domain.proposal.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.bid.BidRequestNotFoundException;
import com.biddingagency.domain.bid.entity.BidFormInput;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidFormInputRepository;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.bid.service.BidRequestService;
import com.biddingagency.domain.compliance.repository.RequirementFulfillmentMapRepository;
import com.biddingagency.domain.compliance.service.ComplianceFixture;
import com.biddingagency.domain.document.entity.BidDocumentVersion;
import com.biddingagency.domain.document.service.BidDocumentService;
import com.biddingagency.domain.document.service.DocumentVersionService;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.proposal.FormInputError;
import com.biddingagency.domain.proposal.FormInputException;
import com.biddingagency.domain.proposal.entity.FormInputType;
import com.biddingagency.domain.proposal.entity.ProposalBlock;
import com.biddingagency.domain.proposal.entity.ProposalSection;
import com.biddingagency.domain.proposal.entity.SectionStatus;
import com.biddingagency.domain.proposal.repository.ProposalBlockRepository;
import com.biddingagency.domain.proposal.repository.ProposalChapterRepository;
import com.biddingagency.domain.proposal.repository.ProposalSectionRepository;
import com.biddingagency.domain.proposal.service.FormInputService.Answer;
import com.biddingagency.domain.proposal.service.FormInputService.FieldView;
import com.biddingagency.domain.proposal.service.FormInputService.FormInputs;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.setting.entity.SettingKey;
import com.biddingagency.domain.setting.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * TC-DOC-758, 760 ~ 764: 정부 양식 입력의 조회와 저장 (CR-229, BIZ-177, BIZ-164).
 * 저장소만 흉내 내고 본문 만들기와 묶기는 실제 서비스를 쓴다
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FormInputServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String FORM = "Place of Performance: ______\nThe offeror [ ] intends, [ ] does not intend to use other plants.\n"
            + "Unit Price $____ Tax $____ Total $____\nSignature: ______";

    @Mock private ProposalChapterRepository chapterRepository;
    @Mock private ProposalSectionRepository sectionRepository;
    @Mock private ProposalBlockRepository blockRepository;
    @Mock private RequirementFulfillmentMapRepository fulfillmentMapRepository;
    @Mock private VerificationLogService verificationLogService;
    @Mock private BidDocumentService bidDocumentService;
    @Mock private BidRequestService bidRequestService;
    @Mock private BidRequestRepository bidRequestRepository;
    @Mock private DocumentReadingService documentReadingService;
    @Mock private DocumentCompositionService documentCompositionService;
    @Mock private DocumentVersionService documentVersionService;
    @Mock private SystemSettingService systemSettingService;
    @Mock private BidFormInputRepository inputRepository;
    @Mock private ApplicationEventPublisher eventPublisher;

    private final ComplianceFixture f = new ComplianceFixture();
    private final UUID bidRequestId = f.bidRequest.getId();
    private final List<ProposalSection> sections = new ArrayList<>();
    private final Map<UUID, List<ProposalBlock>> blocks = new HashMap<>();
    private final Map<String, BidFormInput> inputs = new LinkedHashMap<>();
    private final List<BidDocumentVersion> versions = new ArrayList<>();
    private ProposalAssembleService assembleService;
    private FormInputService service;

    @BeforeEach
    void setUp() {
        ProposalService proposalService = new ProposalService(chapterRepository, sectionRepository, blockRepository,
                verificationLogService, fulfillmentMapRepository);
        FormFillService fillService = new FormFillService(proposalService, bidDocumentService, bidRequestService,
                documentReadingService, documentCompositionService, verificationLogService, inputRepository);
        assembleService = new ProposalAssembleService(proposalService, documentVersionService, bidDocumentService,
                fillService, eventPublisher);
        service = new FormInputService(bidRequestRepository, bidRequestService, bidDocumentService, proposalService,
                fillService, assembleService, inputRepository, systemSettingService,
                Clock.fixed(Instant.parse("2026-12-18T00:00:00Z"), SEOUL));
        state(BidRequestState.REVIEW);
        given(bidRequestService.findAccessible(bidRequestId, f.member)).willReturn(f.bidRequest);
        given(bidDocumentService.findByBidRequest(bidRequestId)).willReturn(List.of(f.document));
        given(bidDocumentService.findById(f.document.getId())).willReturn(f.document);
        given(chapterRepository.findByDocumentIdOrderByOrderNoAsc(f.document.getId())).willReturn(List.of(f.chapter));
        given(sectionRepository.findByChapterIdOrderByOrderNoAsc(f.chapter.getId())).willReturn(sections);
        given(blockRepository.findBySectionIdOrderByOrderNoAsc(any()))
                .willAnswer(call -> List.copyOf(blocks.getOrDefault(call.<UUID>getArgument(0), List.of())));
        willAnswer(call -> blocks.remove(call.<UUID>getArgument(0))).given(blockRepository).deleteBySectionId(any());
        given(blockRepository.save(any())).willAnswer(call -> {
            ProposalBlock block = call.getArgument(0);
            blocks.computeIfAbsent(block.getSectionId(), id -> new ArrayList<>()).add(block);
            return block;
        });
        given(inputRepository.findByBidRequestId(bidRequestId)).willAnswer(call -> List.copyOf(inputs.values()));
        given(inputRepository.save(any())).willAnswer(call -> {
            BidFormInput input = call.getArgument(0);
            inputs.put(input.getFieldKey(), input);
            return input;
        });
        willAnswer(call -> inputs.remove(call.<BidFormInput>getArgument(0).getFieldKey())).given(inputRepository).delete(any());
        given(documentVersionService.findLatestVersion(f.document.getId()))
                .willAnswer(call -> versions.isEmpty() ? Optional.empty() : Optional.of(versions.get(versions.size() - 1)));
        given(documentVersionService.saveVersion(any(), anyMap(), any(), any())).willAnswer(call -> {
            versions.add(BidDocumentVersion.builder().document(f.document).versionNo(versions.size() + 1)
                    .contentJson(call.getArgument(1)).build());
            return versions.get(versions.size() - 1);
        });
        given(systemSettingService.findLong(SettingKey.FORM_INPUT_MAX_LENGTH)).willReturn(Optional.of(500L));
    }

    private void state(BidRequestState state) {
        ReflectionTestUtils.setField(f.bidRequest, "state", state);
    }

    private ProposalSection form(String text, SectionStatus status, String... anchors) {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("sourceFile", "RFP " + sections.size() + ".pdf");
        source.put("pageFrom", 3);
        source.put("pageTo", 3);
        source.put("text", text);
        ProposalSection section = TestHelper.withId(ProposalSection.builder().chapterId(f.chapter.getId())
                .title("FORM " + sections.size()).formSourceJson(source).status(status).build());
        fills(section, anchors);
        sections.add(section);
        given(sectionRepository.findById(section.getId())).willReturn(Optional.of(section));
        return section;
    }

    private static void fills(ProposalSection section, String... anchors) {
        List<Map<String, Object>> fills = new ArrayList<>();
        for (String anchor : anchors) {
            fills.add(new HashMap<>(Map.of("anchor", anchor, "kind", "TEXT", "value", "", "source", "CLIENT",
                    "reason", "The offeror decides this")));
        }
        ReflectionTestUtils.setField(section, "formFillsJson", fills);
    }

    private ProposalSection wholeForm() {
        return form(FORM, SectionStatus.DRAFTED, "Place of Performance:", "The offeror", "Unit Price", "Signature:");
    }

    private List<FieldView> fieldsOf(FormInputs view) {
        return view.forms().stream().flatMap(form -> form.fields().stream()).toList();
    }

    private String key(int index) {
        return fieldsOf(service.customerInputs(bidRequestId, f.member)).get(index).key();
    }

    private FormInputs save(Answer... answers) {
        return service.save(bidRequestId, f.member, "customer@example.com", List.of(answers));
    }

    private static Answer values(String key, String... values) {
        return new Answer(key, false, null, List.of(values));
    }

    private static Answer choice(String key, int index) {
        return new Answer(key, false, index, null);
    }

    private FormInputException rejected(Answer... answers) {
        return catchThrowableOfType(() -> save(answers), FormInputException.class);
    }

    @SuppressWarnings("unchecked")
    private String bodyOf(ProposalSection section) {
        StringBuilder out = new StringBuilder();
        for (ProposalBlock block : blocks.getOrDefault(section.getId(), List.of())) {
            ((List<Map<String, Object>>) block.getContentJson().get("content")).forEach(n -> out.append(n.get("text")));
        }
        return out.toString();
    }

    @Test
    @DisplayName("조회_양식마다칸과답한수_서명은세지않음")
    void 조회_양식마다칸과답한수() {
        wholeForm();

        FormInputs saved = save(choice(key(1), 1), values(key(0), "  Pyeongtaek,\n Korea "));

        assertThat(saved).extracting(FormInputs::status, FormInputs::editable, FormInputs::maxLength,
                FormInputs::answeredCount, FormInputs::totalCount).containsExactly("INCOMPLETE", true, 500, 2, 3);
        assertThat(fieldsOf(saved)).extracting(FieldView::type).containsExactly(
                FormInputType.BLANKS, FormInputType.CHOICE, FormInputType.BLANKS, FormInputType.SIGNATURE);
        assertThat(fieldsOf(saved).get(0).answer().values()).containsExactly("Pyeongtaek, Korea");
        assertThat(fieldsOf(saved).get(1).options()).containsExactly("intends", "does not intend to use other plants");
        assertThat(fieldsOf(saved).get(1).answer().choice()).isEqualTo(1);
        assertThat(inputs.values()).extracting(BidFormInput::getUpdatedAt)
                .containsOnly(LocalDateTime.of(2026, 12, 18, 9, 0));
    }

    @Test
    @DisplayName("조회_칸이없는건_문서가끝났으면해당없음_작성중이면준비전")
    void 조회_칸이없는건_상태() {
        assertThat(service.customerInputs(bidRequestId, f.member).status()).isEqualTo("NOT_APPLICABLE");

        state(BidRequestState.GENERATING);

        assertThat(service.customerInputs(bidRequestId, f.member).status()).isEqualTo("NOT_READY");
    }

    @Test
    @DisplayName("저장_모두답함_작성됨_지우면다시작성필요")
    void 저장_모두답함_지우면다시작성필요() {
        form("Place of Performance: ______", SectionStatus.DRAFTED, "Place of Performance:");
        String key = key(0);

        assertThat(save(values(key, "Pyeongtaek")).status()).isEqualTo("COMPLETE");
        assertThat(save(values(key, "")).status()).isEqualTo("INCOMPLETE");
        assertThat(inputs).isEmpty();
    }

    @Test
    @DisplayName("저장_읽기전에입찰건을잠금")
    void 저장_읽기전에입찰건을잠금() {
        wholeForm();

        save(values(key(0), "Pyeongtaek"));

        InOrder order = inOrder(bidRequestRepository, bidRequestService, inputRepository);
        order.verify(bidRequestRepository).findByIdForUpdate(bidRequestId);
        order.verify(bidRequestService).findAccessible(bidRequestId, f.member);
        order.verify(inputRepository).save(any());
    }

    @Test
    @DisplayName("저장_문서작성중인건_본문만바꾸고판을만들지않음")
    void 저장_문서작성중인건_본문만() {
        ProposalSection form = wholeForm();
        state(BidRequestState.GENERATING);

        save(values(key(0), "Pyeongtaek"));

        assertThat(bodyOf(form)).startsWith("Place of Performance: Pyeongtaek\n");
        assertThat(versions).isEmpty();
    }

    @Test
    @DisplayName("저장_다시쓰는중인양식의칸_거부")
    void 저장_다시쓰는중인양식의칸_거부() {
        form("Place of Performance: ______", SectionStatus.DRAFTING, "Place of Performance:");

        assertThat(rejected(values(key(0), "Pyeongtaek")).getError()).isEqualTo(FormInputError.FORM_INPUT_SECTION_BUSY);
    }

    @Test
    @DisplayName("TC-DOC-758 칸종류나밑줄수가달라짐_조회답없음_저장한줄은남음")
    void 칸종류나밑줄수가달라짐_조회답없음() {
        ProposalSection form = form("Unit Price $____ Tax $____ Total $____", SectionStatus.DRAFTED, "Unit Price");
        save(values(key(0), "1", "2", "3"));

        fills(form, "Unit Price", "Total $");

        FormInputs view = service.customerInputs(bidRequestId, f.member);
        assertThat(fieldsOf(view)).extracting(FieldView::answer).containsOnlyNulls();
        assertThat(view.answeredCount()).isZero();
        assertThat(inputs).hasSize(1);
    }

    @Test
    @DisplayName("TC-DOC-760 값검사_걸리면아무것도저장안함")
    void 값검사_걸리면아무것도저장안함() {
        wholeForm();
        String place = key(0);
        String plants = key(1);
        String signature = key(3);

        assertThat(rejected(values(place, "평택")).getError()).isEqualTo(FormInputError.FORM_INPUT_HANGUL);
        assertThat(rejected(values(place, "a".repeat(501))).getError()).isEqualTo(FormInputError.FORM_INPUT_TOO_LONG);
        assertThat(rejected(values("none", "a")).getError()).isEqualTo(FormInputError.FORM_INPUT_INVALID);
        assertThat(rejected(values(signature, "a")).getError()).isEqualTo(FormInputError.FORM_INPUT_INVALID);
        assertThat(rejected(choice(plants, 2)).getError()).isEqualTo(FormInputError.FORM_INPUT_INVALID);
        FormInputException mixed = rejected(choice(plants, 0), values(place, "평택"));
        assertThat(mixed.getKeys()).containsExactly(place);
        assertThat(inputs).isEmpty();
        assertThat(versions).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-761 같은값을두번저장_다음판없음")
    void 같은값을두번저장_다음판없음() {
        wholeForm();
        Answer answer = values(key(0), "Pyeongtaek");

        save(answer);
        save(answer);

        assertThat(versions).hasSize(1);
        assertThat(versions.get(0).getContentJson().toString()).contains("Pyeongtaek");
    }

    @Test
    @DisplayName("TC-DOC-762 확정된건_조회는되고저장은거부")
    void 확정된건_조회는되고저장은거부() {
        wholeForm();
        Answer answer = values(key(0), "Pyeongtaek");
        for (BidRequestState state : List.of(BidRequestState.CONFIRMED, BidRequestState.SUBMITTED, BidRequestState.CLOSED)) {
            state(state);

            assertThat(service.customerInputs(bidRequestId, f.member).editable()).isFalse();
            assertThat(rejected(answer).getError()).isEqualTo(FormInputError.FORM_INPUT_LOCKED);
        }
        assertThat(inputs).isEmpty();
    }

    @Test
    @DisplayName("TC-DOC-762 남의건_조회와저장모두없는건")
    void 남의건_조회와저장모두없는건() {
        Member other = TestHelper.withId(Member.builder().email("other@example.com").build());
        given(bidRequestService.findAccessible(bidRequestId, other)).willThrow(new BidRequestNotFoundException());

        assertThatThrownBy(() -> service.customerInputs(bidRequestId, other)).isInstanceOf(BidRequestNotFoundException.class);
        assertThatThrownBy(() -> service.save(bidRequestId, other, "other@example.com", List.of()))
                .isInstanceOf(BidRequestNotFoundException.class);
    }

    @Test
    @DisplayName("TC-DOC-763 관리자다시묶기_양식절본문을다시만든뒤묶음")
    void 관리자다시묶기_양식절본문을다시만든뒤묶음() {
        ProposalSection old = form("Signature: ______", SectionStatus.VERIFIED, "Signature:");
        ProposalSection locked = form("Signature: ______", SectionStatus.LOCKED, "Signature:");
        for (ProposalSection section : sections) {
            blocks.put(section.getId(), new ArrayList<>(List.of(ProposalBlock.builder().sectionId(section.getId()).contentJson(Map.of(
                    "type", "paragraph", "content", List.of(Map.of("type", "text", "text", "Signature: [Client data required: sign]"))))
                    .build())));
        }

        assembleService.reassemble(f.document.getId(), UUID.randomUUID());

        assertThat(versions).hasSize(1);
        assertThat(bodyOf(old)).isEqualTo("Signature: ______");
        assertThat(old.getStatus()).isEqualTo(SectionStatus.VERIFIED);
        assertThat(bodyOf(locked)).isEqualTo("Signature: [Client data required: sign]");
        verifyNoInteractions(verificationLogService, eventPublisher);
    }

    @Test
    @DisplayName("TC-DOC-764 다른칸을따로저장_둘다남음")
    void 다른칸을따로저장_둘다남음() {
        ProposalSection form = wholeForm();
        String place = key(0);
        String plants = key(1);

        save(values(place, "Pyeongtaek"));
        save(choice(plants, 0));
        save(values(place, "Osan"));

        assertThat(inputs.keySet()).containsExactly(place, plants);
        assertThat(bodyOf(form)).startsWith("Place of Performance: Osan\nThe offeror [X] intends, [ ] does not intend");
        assertThat(Collections.max(versions.stream().map(BidDocumentVersion::getVersionNo).toList())).isEqualTo(3);
    }
}
