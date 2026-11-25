package com.biddingagency.domain.bid.service;

import com.biddingagency.domain.analysis.BidAnalysisException;
import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.BidRequestNotFoundException;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.compliance.RequirementSlotsNotFulfilledException;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.event.BidRequestStateChangedEvent;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.notice.NoticeNotReadyException;
import com.biddingagency.domain.notice.NoticeNotReadyExceptionHandler;
import com.biddingagency.domain.opportunity.entity.OpportunityRequirementItem;
import com.biddingagency.domain.reading.DocumentReadingException;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.*;

/**
 * TC-FSM-001 ~ TC-FSM-014: BidFSMService 테스트 (화이트리스트 FSM)
 */
@ExtendWith(MockitoExtension.class)
class BidFSMServiceTest {

    @Mock
    private BidRequestRepository bidRequestRepository;

    @Mock
    private AIWorkflowService aiWorkflowService;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private ComplianceService complianceService;
    @Mock
    private com.biddingagency.domain.document.service.BidDocumentService bidDocumentService;
    @Mock
    private DocumentReadingService documentReadingService;
    @Mock
    private BidAnalysisService bidAnalysisService;
    @Mock
    private com.biddingagency.domain.strategy.service.WinStrategyService winStrategyService;
    @Mock
    private com.biddingagency.domain.planning.service.ProposalPlanningService planningService;
    @Mock
    private com.biddingagency.domain.proposal.service.DocumentCompositionService documentCompositionService;

    @InjectMocks
    private BidFSMService fsmService;

    // TC-FSM-001 ~ TC-FSM-010: 허용 전이 (화이트리스트)
    @ParameterizedTest(name = "허용전이: {0} → {1}")
    @CsvSource({
            "CREATED, DOCS_PENDING",
            "DOCS_PENDING, DOCS_RECEIVED",
            "DOCS_RECEIVED, ANALYZING",
            "ANALYZING, GENERATING",
            "GENERATING, REVIEW",
            "REVIEW, CONFIRMED",
            "CONFIRMED, SUBMITTED",
            "REVIEW, GENERATING",
            "CONFIRMED, REVIEW",
            "CREATED, CLOSED",
            "DOCS_PENDING, CLOSED",
            "DOCS_RECEIVED, CLOSED",
            "ANALYZING, CLOSED",
            "SUBMITTED, AWARDED",
            "SUBMITTED, NOT_AWARDED"
    })
    @DisplayName("허용전이_canTransition_true_BIZ001")
    void 허용전이_canTransition_true(BidRequestState from, BidRequestState to) {
        assertThat(fsmService.canTransition(from, to)).isTrue();
    }

    // TC-FSM-011 ~ TC-FSM-013: 금지 전이
    @ParameterizedTest(name = "금지전이: {0} → {1}")
    @CsvSource({
            "SUBMITTED, REVIEW",
            "CLOSED, CREATED",
            "GENERATING, CLOSED",
            "SUBMITTED, CLOSED",
            "CLOSED, DOCS_PENDING",
            "DOCS_PENDING, ANALYZING",
            "CREATED, REVIEW",
            "CREATED, SUBMITTED",
            "AWARDED, SUBMITTED",
            "AWARDED, CLOSED",
            "NOT_AWARDED, AWARDED",
            "NOT_AWARDED, CLOSED"
    })
    @DisplayName("금지전이_canTransition_false_BIZ001")
    void 금지전이_canTransition_false(BidRequestState from, BidRequestState to) {
        assertThat(fsmService.canTransition(from, to)).isFalse();
    }

    // TC-FSM-001: 전이 실행 → 상태 변경
    @Test
    @DisplayName("CREATED에서DOCS_PENDING_전이실행_상태변경_stateHistory추가")
    void CREATED_DOCS_PENDING_전이_상태변경() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.CREATED)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        // when
        BidRequest result = fsmService.transition(bidRequestId, BidRequestState.DOCS_PENDING, userId, "admin", "문서 요청");

        // then
        assertThat(result.getState()).isEqualTo(BidRequestState.DOCS_PENDING);
        assertThat(result.getStateHistory()).isNotEmpty();
        then(eventPublisher).should().publishEvent(any(BidRequestStateChangedEvent.class));
    }

    // TC-FSM-007: CONFIRMED → SUBMITTED 전이 → submittedAt 기록
    @Test
    @DisplayName("CONFIRMED에서SUBMITTED_전이_submittedAt기록")
    void CONFIRMED_SUBMITTED_전이_submittedAt기록() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.CONFIRMED)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        // when
        BidRequest result = fsmService.transition(bidRequestId, BidRequestState.SUBMITTED, userId, "admin", "제출");

        // then
        assertThat(result.getState()).isEqualTo(BidRequestState.SUBMITTED);
        assertThat(result.getSubmittedAt()).isNotNull();
    }

    // TC-FSM-011: 금지 전이 실행 시 예외
    @Test
    @DisplayName("SUBMITTED에서REVIEW_전이시도_IllegalStateException_BIZ001")
    void SUBMITTED_REVIEW_전이_예외() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.SUBMITTED)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));

        // when & then
        assertThatThrownBy(() -> fsmService.transition(bidRequestId, BidRequestState.REVIEW, UUID.randomUUID(), "admin", ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Invalid state transition");
    }

    // TC-FSM-012: CLOSED → CREATED 금지
    @Test
    @DisplayName("CLOSED에서CREATED_전이시도_IllegalStateException")
    void CLOSED_CREATED_전이_예외() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.CLOSED)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));

        // when & then
        assertThatThrownBy(() -> fsmService.transition(bidRequestId, BidRequestState.CREATED, UUID.randomUUID(), "admin", ""))
                .isInstanceOf(IllegalStateException.class);
    }

    // CR-010 BIZ-015: DOCS_PENDING → DOCS_RECEIVED 슬롯 게이트
    @Test
    @DisplayName("DOCS_PENDING에서DOCS_RECEIVED_BLOCKER슬롯미충족_전이차단_CR010")
    void DOCS_PENDING_DOCS_RECEIVED_슬롯미충족_차단() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.DOCS_PENDING)
                .stateHistory(new ArrayList<>())
                .build();
        OpportunityRequirementItem unfulfilledReq = OpportunityRequirementItem.builder()
                .title("Business License").build();
        ReflectionTestUtils.setField(unfulfilledReq, "id", UUID.randomUUID());
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(complianceService.getUnfulfilledBlockerSlots(bidRequestId))
                .willReturn(List.of(unfulfilledReq));

        // when & then
        assertThatThrownBy(() -> fsmService.transition(
                bidRequestId, BidRequestState.DOCS_RECEIVED, UUID.randomUUID(), "user", ""))
                .isInstanceOf(RequirementSlotsNotFulfilledException.class);
        then(bidRequestRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("TC-PRE-026 필수빠짐_서류접수전이_차단_빠진항목이름")
    void 필수빠짐_서류접수전이_차단() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.DOCS_PENDING)
                .stateHistory(new ArrayList<>())
                .build();
        OpportunityRequirementItem missing = OpportunityRequirementItem.builder()
                .title("Corporate Registration Certificate").isBlocker(true).build();
        ReflectionTestUtils.setField(missing, "id", UUID.randomUUID());
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(complianceService.getUnfulfilledBlockerSlots(bidRequestId)).willReturn(List.of(missing));

        assertThatThrownBy(() -> fsmService.transition(
                bidRequestId, BidRequestState.DOCS_RECEIVED, UUID.randomUUID(), "customer", ""))
                .isInstanceOf(RequirementSlotsNotFulfilledException.class)
                .extracting("unfulfilledSlots")
                .asList()
                .extracting("title")
                .containsExactly("Corporate Registration Certificate");
    }

    @Test
    @DisplayName("DOCS_PENDING에서DOCS_RECEIVED_BLOCKER슬롯전부충족_전이성공_CR010")
    void DOCS_PENDING_DOCS_RECEIVED_슬롯충족_성공() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.DOCS_PENDING)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));
        given(complianceService.getUnfulfilledBlockerSlots(bidRequestId)).willReturn(List.of());

        // when
        BidRequest result = fsmService.transition(
                bidRequestId, BidRequestState.DOCS_RECEIVED, UUID.randomUUID(), "user", "제출 완료");

        // then
        assertThat(result.getState()).isEqualTo(BidRequestState.DOCS_RECEIVED);
        then(eventPublisher).should().publishEvent(any(BidRequestStateChangedEvent.class));
    }

    // 터미널 상태 검증
    @Test
    @DisplayName("SUBMITTED_결과전이가능_AWARDED와NOT_AWARDED_CR018")
    void SUBMITTED_getValidNextStates_결과전이() {
        assertThat(fsmService.getValidNextStates(BidRequestState.SUBMITTED))
                .containsExactlyInAnyOrder(BidRequestState.AWARDED, BidRequestState.NOT_AWARDED);
    }

    @Test
    @DisplayName("AWARDED_터미널상태_다음전이없음_CR018")
    void AWARDED_getValidNextStates_빈목록() {
        assertThat(fsmService.getValidNextStates(BidRequestState.AWARDED)).isEmpty();
    }

    @Test
    @DisplayName("NOT_AWARDED_터미널상태_다음전이없음_CR018")
    void NOT_AWARDED_getValidNextStates_빈목록() {
        assertThat(fsmService.getValidNextStates(BidRequestState.NOT_AWARDED)).isEmpty();
    }

    @Test
    @DisplayName("CLOSED_터미널상태_다음전이없음")
    void CLOSED_getValidNextStates_빈목록() {
        assertThat(fsmService.getValidNextStates(BidRequestState.CLOSED)).isEmpty();
    }

    // CR-018: SUBMITTED → AWARDED 전이 → outcomeDecidedAt 기록 + 이벤트 발행
    @Test
    @DisplayName("SUBMITTED에서AWARDED_전이_outcomeDecidedAt기록_이벤트발행_CR018")
    void SUBMITTED_AWARDED_전이_결과시각기록() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.SUBMITTED)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        // when
        BidRequest result = fsmService.transition(
                bidRequestId, BidRequestState.AWARDED, UUID.randomUUID(), "admin", "낙찰");

        // then
        assertThat(result.getState()).isEqualTo(BidRequestState.AWARDED);
        assertThat(result.getOutcomeDecidedAt()).isNotNull();
        then(eventPublisher).should().publishEvent(any(BidRequestStateChangedEvent.class));
    }

    @Test
    @DisplayName("SUBMITTED에서NOT_AWARDED_전이_outcomeDecidedAt기록_CR018")
    void SUBMITTED_NOT_AWARDED_전이_결과시각기록() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.SUBMITTED)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        // when
        BidRequest result = fsmService.transition(
                bidRequestId, BidRequestState.NOT_AWARDED, UUID.randomUUID(), "admin", "탈락");

        // then
        assertThat(result.getState()).isEqualTo(BidRequestState.NOT_AWARDED);
        assertThat(result.getOutcomeDecidedAt()).isNotNull();
    }

    // CR-018: 고객은 결과 전이 불가 (관리자 전용)
    @Test
    @DisplayName("고객_AWARDED_customerTransition_거부_CR018")
    void 고객_AWARDED_customerTransition_거부() {
        // given — AWARDED는 고객 화이트리스트에 없어 상태 조회 전 거부
        UUID bidRequestId = UUID.randomUUID();

        // when & then
        assertThatThrownBy(() -> fsmService.customerTransition(
                bidRequestId, BidRequestState.AWARDED, customer(), "customer", ""))
                .isInstanceOf(com.biddingagency.domain.bid.CustomerTransitionNotAllowedException.class)
                .hasMessageContaining("AWARDED");
        then(bidRequestRepository).should(never()).save(any());
    }

    // CR-017 ②: 개별 문서 재생성
    @Test
    @DisplayName("REVIEW상태_미LOCKED_regenerateDocument_재생성트리거_상태유지")
    void REVIEW_미LOCKED_regenerateDocument_트리거() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .opportunity(opportunity())
                .state(BidRequestState.REVIEW)
                .stateHistory(new ArrayList<>())
                .build();
        com.biddingagency.domain.document.entity.BidDocument doc =
                com.biddingagency.domain.document.entity.BidDocument.builder()
                        .documentType(com.biddingagency.domain.document.entity.DocumentType.TECHNICAL_PROPOSAL)
                        .status(com.biddingagency.domain.document.entity.DocumentStatus.DRAFT)
                        .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(bidDocumentService.findByBidRequestAndType(
                bidRequestId, com.biddingagency.domain.document.entity.DocumentType.TECHNICAL_PROPOSAL))
                .willReturn(doc);

        // when
        fsmService.regenerateDocument(
                bidRequestId, com.biddingagency.domain.document.entity.DocumentType.TECHNICAL_PROPOSAL);

        // then
        then(aiWorkflowService).should().regenerateSingleDocumentAsync(
                bidRequest, com.biddingagency.domain.document.entity.DocumentType.TECHNICAL_PROPOSAL);
        assertThat(bidRequest.getState()).isEqualTo(BidRequestState.REVIEW);
    }

    @Test
    @DisplayName("REVIEW아님_regenerateDocument_IllegalStateException")
    void REVIEW아님_regenerateDocument_예외() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.GENERATING)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));

        // when & then
        assertThatThrownBy(() -> fsmService.regenerateDocument(
                bidRequestId, com.biddingagency.domain.document.entity.DocumentType.COVER_LETTER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("REVIEW");
        then(aiWorkflowService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("REVIEW상태_LOCKED문서_regenerateDocument_IllegalStateException")
    void REVIEW_LOCKED_regenerateDocument_예외() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.REVIEW)
                .stateHistory(new ArrayList<>())
                .build();
        com.biddingagency.domain.document.entity.BidDocument lockedDoc =
                com.biddingagency.domain.document.entity.BidDocument.builder()
                        .documentType(com.biddingagency.domain.document.entity.DocumentType.COVER_LETTER)
                        .status(com.biddingagency.domain.document.entity.DocumentStatus.LOCKED)
                        .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(bidDocumentService.findByBidRequestAndType(
                bidRequestId, com.biddingagency.domain.document.entity.DocumentType.COVER_LETTER))
                .willReturn(lockedDoc);

        // when & then
        assertThatThrownBy(() -> fsmService.regenerateDocument(
                bidRequestId, com.biddingagency.domain.document.entity.DocumentType.COVER_LETTER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LOCKED");
        then(aiWorkflowService).shouldHaveNoInteractions();
    }

    // CR-017 ③: 고객 전이 화이트리스트
    @Test
    @DisplayName("TC-OWN-006 고객_DOCS_RECEIVED_customerTransition_허용_transition위임")
    void 고객_DOCS_RECEIVED_customerTransition_허용() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        Member owner = customer();
        BidRequest bidRequest = BidRequest.builder()
                .member(owner)
                .state(BidRequestState.DOCS_PENDING)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));
        given(complianceService.getUnfulfilledBlockerSlots(bidRequestId)).willReturn(List.of());

        // when
        BidRequest result = fsmService.customerTransition(
                bidRequestId, BidRequestState.DOCS_RECEIVED, owner, "customer", "서류 제출");

        // then
        assertThat(result.getState()).isEqualTo(BidRequestState.DOCS_RECEIVED);
    }

    @Test
    @DisplayName("고객_GENERATING_customerTransition_거부_CustomerTransitionNotAllowed")
    void 고객_GENERATING_customerTransition_거부() {
        // given — 관리자 전용 전이는 화이트리스트에 없어 상태 조회 전에 거부
        UUID bidRequestId = UUID.randomUUID();

        // when & then
        assertThatThrownBy(() -> fsmService.customerTransition(
                bidRequestId, BidRequestState.GENERATING, customer(), "customer", ""))
                .isInstanceOf(com.biddingagency.domain.bid.CustomerTransitionNotAllowedException.class)
                .hasMessageContaining("GENERATING");
        then(bidRequestRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("TC-OWN-005 남의건_고객전이_404_저장없음")
    void 남의건_customerTransition_막힘() {
        // given
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .member(customer())
                .state(BidRequestState.DOCS_PENDING)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));

        // when & then
        assertThatThrownBy(() -> fsmService.customerTransition(
                bidRequestId, BidRequestState.DOCS_RECEIVED, customer(), "other", ""))
                .isInstanceOf(BidRequestNotFoundException.class);
        then(bidRequestRepository).should(never()).save(any());
    }

    private static Member customer() {
        Member member = Member.builder().build();
        ReflectionTestUtils.setField(member, "id", UUID.randomUUID());
        return member;
    }

    // TC-DOC-226: 분석 단계 진입 때 고객 서류 읽기를 건다 (CR-169)
    @Test
    @DisplayName("TC-DOC-226 분석전환_읽기시작")
    void 분석전환_읽기시작() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.DOCS_RECEIVED)
                .stateHistory(new ArrayList<>())
                .build();
        ReflectionTestUtils.setField(bidRequest, "id", bidRequestId);
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        fsmService.transition(bidRequestId, BidRequestState.ANALYZING, UUID.randomUUID(), "admin", "");

        then(documentReadingService).should(times(1)).queueForAnalysis(bidRequestId);
    }

    // TC-DOC-227: 읽는 중인 고객 서류가 있으면 문서 작성 중으로 넘어가지 않는다 (CR-169, BIZ-087)
    @Test
    @DisplayName("TC-DOC-227 읽는중_생성전환_거부")
    void 읽는중_생성전환_거부() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = BidRequest.builder()
                .state(BidRequestState.ANALYZING)
                .stateHistory(new ArrayList<>())
                .build();
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        willThrow(DocumentReadingException.inProgress()).given(documentReadingService).requireNoReadingInProgress(bidRequestId);

        assertThatThrownBy(() -> fsmService.transition(bidRequestId, BidRequestState.GENERATING, UUID.randomUUID(), "admin", ""))
                .isInstanceOf(DocumentReadingException.class);
        assertThat(bidRequest.getState()).isEqualTo(BidRequestState.ANALYZING);
    }

    private BidRequest bidIn(UUID bidRequestId, BidRequestState state) {
        BidRequest bidRequest = BidRequest.builder()
                .opportunity(opportunity())
                .state(state)
                .stateHistory(new ArrayList<>())
                .build();
        ReflectionTestUtils.setField(bidRequest, "id", bidRequestId);
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(bidRequest));
        return bidRequest;
    }

    // TC-DOC-245: 분석 단계 진입 때 읽기를 줄 세운 뒤 입찰 분석 시작을 본다 (CR-170, BIZ-090)
    @Test
    @DisplayName("TC-DOC-245 분석진입_읽기줄세운뒤_입찰분석시작확인")
    void 분석진입_입찰분석시작확인() {
        UUID bidRequestId = UUID.randomUUID();
        bidIn(bidRequestId, BidRequestState.DOCS_RECEIVED);
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        fsmService.transition(bidRequestId, BidRequestState.ANALYZING, UUID.randomUUID(), "admin", "");

        InOrder order = inOrder(documentReadingService, bidAnalysisService);
        order.verify(documentReadingService).queueForAnalysis(bidRequestId);
        order.verify(bidAnalysisService).startIfReady(bidRequestId);
    }

    // TC-DOC-278: 지금 분석에 결정이 없으면 문서 작성 중으로 넘어가지 않는다 (CR-170, BIZ-092)
    @Test
    @DisplayName("TC-DOC-278 생성전환_결정없음_거부_상태그대로")
    void 생성전환_결정없음_거부() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = bidIn(bidRequestId, BidRequestState.ANALYZING);
        willThrow(BidAnalysisException.decisionRequired()).given(bidAnalysisService).requireGoDecision(bidRequestId);

        assertThatThrownBy(() -> fsmService.transition(bidRequestId, BidRequestState.GENERATING, UUID.randomUUID(), "admin", ""))
                .isInstanceOf(BidAnalysisException.class);
        assertThat(bidRequest.getState()).isEqualTo(BidRequestState.ANALYZING);
        then(planningService).should(never()).startForGenerating(any(), any());
    }

    // TC-DOC-372: 문서 작성 중으로 들어가면 절 작성이 아니라 기획 회차를 시작한다 (CR-172, BIZ-125)
    @Test
    @DisplayName("TC-DOC-372 문서작성중진입_기획회차시작_전환한관리자")
    void 문서작성중진입_기획회차시작() {
        UUID bidRequestId = UUID.randomUUID();
        UUID admin = UUID.randomUUID();
        bidIn(bidRequestId, BidRequestState.ANALYZING);
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        fsmService.transition(bidRequestId, BidRequestState.GENERATING, admin, "admin", "");

        then(planningService).should().startForGenerating(bidRequestId, admin);
    }

    // TC-DOC-280: 조건부 Go 면 문서 작성 중으로 넘어간다 (CR-170, BIZ-092)
    @Test
    @DisplayName("TC-DOC-280 생성전환_조건부Go_GENERATING")
    void 생성전환_조건부Go() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = bidIn(bidRequestId, BidRequestState.ANALYZING);
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        fsmService.transition(bidRequestId, BidRequestState.GENERATING, UUID.randomUUID(), "admin", "");

        assertThat(bidRequest.getState()).isEqualTo(BidRequestState.GENERATING);
    }

    // TC-DOC-282: 관리자가 분석 단계에서 종료한다 (CR-170, BID-DOC-007). 고객 알림이 없는 것은 NotificationEventListenerTest
    @Test
    @DisplayName("TC-DOC-282 분석에서종료_허용")
    void 분석에서종료_허용() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = bidIn(bidRequestId, BidRequestState.ANALYZING);
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        fsmService.transition(bidRequestId, BidRequestState.CLOSED, UUID.randomUUID(), "admin", "No-Go");

        assertThat(bidRequest.getState()).isEqualTo(BidRequestState.CLOSED);
        then(bidAnalysisService).should(never()).requireGoDecision(any());
    }

    // TC-DOC-283: 고객은 분석 단계 건을 종료하지 못한다 (BIZ-001)
    @Test
    @DisplayName("TC-DOC-283 고객_분석에서종료_거부")
    void 고객_분석에서종료_거부() {
        UUID bidRequestId = UUID.randomUUID();

        assertThatThrownBy(() -> fsmService.customerTransition(
                bidRequestId, BidRequestState.CLOSED, customer(), "customer", ""))
                .isInstanceOf(com.biddingagency.domain.bid.CustomerTransitionNotAllowedException.class);
        then(bidRequestRepository).should(never()).save(any());
    }

    // TC-DOC-286: 읽는 중이고 결정도 없으면 읽는 중 거부가 먼저다 (CR-170, BIZ-087, BIZ-092)
    @Test
    @DisplayName("TC-DOC-286 생성전환_읽는중이고결정없음_읽는중먼저")
    void 읽는중이고결정없음_읽는중먼저() {
        UUID bidRequestId = UUID.randomUUID();
        bidIn(bidRequestId, BidRequestState.ANALYZING);
        willThrow(DocumentReadingException.inProgress()).given(documentReadingService).requireNoReadingInProgress(bidRequestId);

        assertThatThrownBy(() -> fsmService.transition(bidRequestId, BidRequestState.GENERATING, UUID.randomUUID(), "admin", ""))
                .isInstanceOf(DocumentReadingException.class);
        then(bidAnalysisService).should(never()).requireGoDecision(any());
    }

    // TC-DOC-355: 결정이 Go 여도 승인된 수주 전략이 없으면 문서 작성 중으로 넘어가지 않는다 (CR-171, BIZ-120)
    @Test
    @DisplayName("TC-DOC-355 전이가드_승인없음_409")
    void 전이가드_승인없음_409() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = bidIn(bidRequestId, BidRequestState.ANALYZING);
        willThrow(com.biddingagency.domain.strategy.WinStrategyException.required())
                .given(winStrategyService).requireApproved(bidRequestId);

        assertThatThrownBy(() -> fsmService.transition(bidRequestId, BidRequestState.GENERATING, UUID.randomUUID(), "admin", ""))
                .isInstanceOfSatisfying(com.biddingagency.domain.strategy.WinStrategyException.class,
                        e -> assertThat(e.getCode()).isEqualTo("WIN_STRATEGY_REQUIRED"));
        assertThat(bidRequest.getState()).isEqualTo(BidRequestState.ANALYZING);
    }

    // TC-DOC-356: 지금 결정에 연결된 승인 전략이 있으면 결정 가드 다음에 전략 가드를 보고 넘어간다 (CR-171, BIZ-120)
    @Test
    @DisplayName("TC-DOC-356 전이가드_승인전략_GENERATING")
    void 전이가드_승인전략_GENERATING() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = bidIn(bidRequestId, BidRequestState.ANALYZING);
        given(bidRequestRepository.save(any(BidRequest.class))).willAnswer(inv -> inv.getArgument(0));

        fsmService.transition(bidRequestId, BidRequestState.GENERATING, UUID.randomUUID(), "admin", "");

        InOrder order = inOrder(bidAnalysisService, winStrategyService);
        order.verify(bidAnalysisService).requireGoDecision(bidRequestId);
        order.verify(winStrategyService).requireApproved(bidRequestId);
        assertThat(bidRequest.getState()).isEqualTo(BidRequestState.GENERATING);
    }

    private static com.biddingagency.domain.opportunity.entity.Opportunity opportunity() {
        com.biddingagency.domain.opportunity.entity.Opportunity opp =
                com.biddingagency.domain.opportunity.entity.Opportunity.builder().noticeId("N-1").title("견본 공고").build();
        ReflectionTestUtils.setField(opp, "id", UUID.randomUUID());
        return opp;
    }

    private void noticeNotReady(BidRequest bidRequest) {
        willThrow(new NoticeNotReadyException())
                .given(documentCompositionService).requireNotice(bidRequest.getOpportunity().getId());
    }

    // TC-DOC-604: 분석 단계 가드를 모두 통과해도 분석이 끝난 공고문이 없으면 문서 작성 중으로 넘어가지 않는다 (CR-210, BIZ-162)
    @Test
    @DisplayName("IT-10-155 1 TC-DOC-604 분석에서작성중전환_분석끝난공고문없음_409_상태그대로")
    void 분석에서작성중전환_분석끝난공고문없음_409() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = bidIn(bidRequestId, BidRequestState.ANALYZING);
        noticeNotReady(bidRequest);

        assertThatThrownBy(() -> fsmService.transition(bidRequestId, BidRequestState.GENERATING, UUID.randomUUID(), "admin", ""))
                .isInstanceOf(NoticeNotReadyException.class);

        InOrder order = inOrder(bidAnalysisService, winStrategyService, documentCompositionService);
        order.verify(bidAnalysisService).requireGoDecision(bidRequestId);
        order.verify(winStrategyService).requireApproved(bidRequestId);
        order.verify(documentCompositionService).requireNotice(bidRequest.getOpportunity().getId());
        assertThat(bidRequest.getState()).isEqualTo(BidRequestState.ANALYZING);
        then(bidRequestRepository).should(never()).save(any());
        then(planningService).should(never()).startForGenerating(any(), any());
        assertThat(new NoticeNotReadyExceptionHandler().handle(new NoticeNotReadyException()))
                .satisfies(r -> {
                    assertThat(r.getStatusCode().value()).isEqualTo(409);
                    assertThat(r.getBody()).containsEntry("error", "NOTICE_NOT_READY");
                });
    }

    @Test
    @DisplayName("IT-10-155 2 TC-DOC-604 관리자검토에서작성중전환_분석끝난공고문없음_409_상태그대로")
    void 관리자검토에서작성중전환_분석끝난공고문없음_409() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = bidIn(bidRequestId, BidRequestState.REVIEW);
        noticeNotReady(bidRequest);

        assertThatThrownBy(() -> fsmService.transition(bidRequestId, BidRequestState.GENERATING, UUID.randomUUID(), "admin", ""))
                .isInstanceOf(NoticeNotReadyException.class);

        assertThat(bidRequest.getState()).isEqualTo(BidRequestState.REVIEW);
        then(bidRequestRepository).should(never()).save(any());
        then(planningService).should(never()).startForGenerating(any(), any());
    }

    // TC-DOC-606: 문서 하나 다시 만들기도 분석이 끝난 공고문이 있어야 한다 (CR-210, BIZ-162)
    @Test
    @DisplayName("IT-10-156 3 TC-DOC-606 문서하나다시만들기_분석끝난공고문없음_409_생성안부름")
    void 문서하나다시만들기_분석끝난공고문없음_409() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest bidRequest = bidIn(bidRequestId, BidRequestState.REVIEW);
        noticeNotReady(bidRequest);
        lenient().when(bidDocumentService.findByBidRequestAndType(any(), any()))
                .thenThrow(new IllegalArgumentException("없음"));

        assertThatThrownBy(() -> fsmService.regenerateDocument(
                bidRequestId, com.biddingagency.domain.document.entity.DocumentType.TECHNICAL_PROPOSAL))
                .isInstanceOf(NoticeNotReadyException.class);

        then(aiWorkflowService).should(never()).regenerateSingleDocumentAsync(any(), any());
    }
}
