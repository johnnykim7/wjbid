package com.biddingagency.domain.strategy.service;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.analysis.entity.BidDecision;
import com.biddingagency.domain.analysis.service.BidAnalysisInputService;
import com.biddingagency.domain.analysis.service.BidAnalysisService;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.compliance.service.ComplianceService;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.notice.entity.Notice;
import com.biddingagency.domain.notice.entity.NoticeGenerationStatus;
import com.biddingagency.domain.notice.repository.NoticeRepository;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.entity.OpportunityVisibility;
import com.biddingagency.domain.reading.service.DocumentReadingService;
import com.biddingagency.domain.strategy.entity.WinStrategy;
import com.biddingagency.domain.strategy.entity.WinStrategyStatus;
import com.biddingagency.domain.strategy.service.WinStrategyBodyValidator.Part;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;

/** TC-DOC-353, 354: 평가 방식 판정 입력 (CR-171, BIZ-118) */
@ExtendWith(MockitoExtension.class)
class WinStrategyInputServiceTest {

    private static final String FACTS = "[{\"key\":\"평가방식\",\"value\":\"LPTA\",\"page\":3},"
            + "{\"key\":\"납품장소\",\"value\":\"Camp Humphreys\",\"page\":4}]";
    private static final String FACTOR_TREE = "{\"method\":\"LPTA\",\"factors\":[{\"factorId\":\"F1\",\"title\":\"Technical\"}]}";

    @Mock private WinStrategyService strategyService;
    @Mock private BidAnalysisService analysisService;
    @Mock private BidAnalysisInputService analysisInputService;
    @Mock private BidRequestRepository bidRequestRepository;
    @Mock private NoticeRepository noticeRepository;
    @Mock private ComplianceService complianceService;
    @Mock private DocumentReadingService documentReadingService;

    private WinStrategyInputService service;
    private BidRequest bid;

    @BeforeEach
    void setUp() {
        service = new WinStrategyInputService(strategyService, analysisService, analysisInputService, bidRequestRepository,
                noticeRepository, complianceService, documentReadingService, new ObjectMapper());
        Opportunity opp = TestHelper.withId(Opportunity.builder().noticeId("N-1").title("견본 공고")
                .descriptionBody("Award will be made on LPTA basis.").build());
        bid = TestHelper.withId(BidRequest.builder().state(BidRequestState.ANALYZING).opportunity(opp)
                .member(TestHelper.withId(Member.builder().email("qa@example.com").build()))
                .stateHistory(new ArrayList<>()).build());
        Notice notice = Notice.builder().opportunity(opp).generationStatus(NoticeGenerationStatus.COMPLETED)
                .visibility(com.biddingagency.domain.opportunity.entity.OpportunityVisibility.HIDDEN)
                .factorTreeJsonRaw(FACTOR_TREE).extractedFactsJsonRaw(FACTS).build();
        given(bidRequestRepository.findByIdWithDetails(bid.getId())).willReturn(Optional.of(bid));
        given(noticeRepository.findBidNotice(opp.getId())).willReturn(Optional.of(notice));
        lenient().when(complianceService.designInputLines(opp.getId())).thenReturn(List.of());
    }

    private Map<String, Object> evaluationInput(boolean supplement) {
        WinStrategy s = TestHelper.withId(WinStrategy.builder().bidRequestId(bid.getId()).bidAnalysisId(UUID.randomUUID())
                .status(WinStrategyStatus.RUNNING).startedAt(LocalDateTime.now()).inputDecision(BidDecision.GO)
                .inputDecidedAt(LocalDateTime.now()).supplement(supplement).build());
        given(strategyService.strategyOf(bid.getId(), s.getId())).willReturn(s);
        return service.input(bid.getId(), s.getId(), Part.EVALUATION);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> factKeys(Map<String, Object> input) {
        return ((List<Map<String, Object>>) input.get("noticeFacts")).stream().map(f -> f.get("key")).toList();
    }

    @Test
    @DisplayName("TC-DOC-353 판정입력_평가사실만")
    void 판정입력_평가사실만() {
        Map<String, Object> input = evaluationInput(false);

        assertThat(List.<Object>of(factKeys(input), input.containsKey("opportunityText")))
                .containsExactly(List.of("평가방식"), false);
    }

    @Test
    @DisplayName("IT-10-152 2 TC-DOC-601 판정입력_숨긴공고문_평가항목구조와공고사실실림")
    @SuppressWarnings("unchecked")
    void 판정입력_숨긴공고문_평가항목구조와공고사실() {
        Map<String, Object> input = evaluationInput(false);

        assertThat((Map<String, Object>) input.get("factorTree")).containsEntry("method", "LPTA").containsKey("factors");
        assertThat(factKeys(input)).isNotEmpty();
    }

    @Test
    @DisplayName("TC-DOC-354 보완판정입력_사실전부와원문")
    void 보완판정입력_사실전부와원문() {
        Map<String, Object> input = evaluationInput(true);

        assertThat(List.<Object>of(factKeys(input).size(),
                String.valueOf(input.get("opportunityText")).contains("LPTA basis")))
                .containsExactly(2, true);
    }
}
