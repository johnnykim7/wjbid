package com.biddingagency.integration.samgov.client;

import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.service.IndustryClassifier;
import com.biddingagency.domain.opportunity.service.OpportunitySelectionEnricher;
import com.biddingagency.domain.opportunity.service.OpportunityService;
import com.biddingagency.domain.opportunity.service.OpportunityService.UpsertOutcome;
import com.biddingagency.domain.opportunity.service.OpportunityService.UpsertResult;
import com.biddingagency.domain.opportunity.service.OpportunityTranslationService;
import com.biddingagency.domain.opportunity.service.SamCollectionPolicy;
import com.biddingagency.domain.opportunity.service.SamDateTimePolicy;
import com.biddingagency.integration.samgov.client.OpportunityCollectorService.CollectionResult;
import com.biddingagency.integration.samgov.dto.SAMOpportunityResponse;
import com.biddingagency.integration.samgov.dto.SAMOpportunityResponse.OpportunityData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;

/**
 * TC-OPP-041, 045, 046, 048 (CR-205): 한국 수행 찾기와 다음 쪽 부르기(BIZ-150, BID-OPP-001). SAM 은 Mock 이다.
 */
@ExtendWith(MockitoExtension.class)
class OpportunityCollectorServiceKoreaTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 12);
    private static final LocalDate TO = LocalDate.of(2026, 11, 12);
    private static final Map<String, Object> KOREA = Map.of("country", Map.of("code", "KOR"));
    private static final Map<String, Object> TEXAS = Map.of("state", Map.of("code", "TX"), "country", Map.of("code", "USA"));

    @Mock private SAMGovApiClient samGovApiClient;
    @Mock private OpportunityService opportunityService;
    @Mock private IndustryClassifier industryClassifier;
    @Mock private OpportunityTranslationService translationService;
    @Mock private OpportunitySelectionEnricher selectionEnricher;
    @Mock private SamCollectionPolicy collectionPolicy;
    @Mock private SamDateTimePolicy dateTimePolicy;

    @InjectMocks
    private OpportunityCollectorService service;

    @BeforeEach
    void setUp() {
        lenient().when(collectionPolicy.koreaPlaceTerms()).thenReturn(List.of("Korea"));
    }

    private static OpportunityData notice(String noticeId, String org, Map<String, Object> place) {
        OpportunityData d = new OpportunityData();
        d.setNoticeId(noticeId);
        d.setTitle("title " + noticeId);
        d.setType("Solicitation");
        d.setOrganizationName(org);
        d.setPlaceOfPerformance(place);
        d.setPostedDate("2026-11-12");
        return d;
    }

    private static List<OpportunityData> notices(int count, String prefix, String org, Map<String, Object> place) {
        return new ArrayList<>(IntStream.range(0, count).mapToObj(i -> notice(prefix + i, org, place)).toList());
    }

    private static SAMOpportunityResponse page(int total, List<OpportunityData> rows) {
        SAMOpportunityResponse r = new SAMOpportunityResponse();
        r.setTotalRecords(total);
        r.setOpportunitiesData(rows);
        return r;
    }

    private void upsertReturns(UpsertResult first, UpsertResult... rest) {
        Opportunity saved = Opportunity.builder().noticeId("N").title("t").active(true).build();
        ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
        UpsertOutcome[] more = java.util.Arrays.stream(rest).map(r -> new UpsertOutcome(saved, r)).toArray(UpsertOutcome[]::new);
        given(opportunityService.createOrUpdate(anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .willReturn(new UpsertOutcome(saved, first), more);
    }

    @Test
    @DisplayName("TC-OPP-041 한국수행찾기_전체1618건_쪽0과쪽1두번부름")
    void 한국수행찾기_전체1618건_쪽0과쪽1두번부름() {
        given(samGovApiClient.searchOpportunities(isNull(), eq(FROM), eq(TO), eq(1000), eq(0), isNull()))
                .willReturn(page(1618, notices(1000, "A", "DLA", TEXAS)));
        given(samGovApiClient.searchOpportunities(isNull(), eq(FROM), eq(TO), eq(1000), eq(1), isNull()))
                .willReturn(page(1618, notices(618, "B", "DLA", TEXAS)));

        service.collectKoreaPerformed(FROM, TO);

        then(samGovApiClient).should(times(2))
                .searchOpportunities(isNull(), eq(FROM), eq(TO), eq(1000), anyInt(), isNull());
    }

    @Test
    @DisplayName("TC-OPP-045 한국수행찾기_둘째쪽실패_오류세고첫쪽거른공고는저장")
    void 한국수행찾기_둘째쪽실패_오류세고첫쪽거른공고는저장() {
        List<OpportunityData> first = notices(999, "A", "DLA", TEXAS);
        first.add(notice("KOR-1", "DLA DCSO-P NEW CUMBERLAND", KOREA));
        given(samGovApiClient.searchOpportunities(isNull(), eq(FROM), eq(TO), eq(1000), eq(0), isNull()))
                .willReturn(page(1618, first));
        given(samGovApiClient.searchOpportunities(isNull(), eq(FROM), eq(TO), eq(1000), eq(1), isNull()))
                .willThrow(new RuntimeException("SAM.gov API quota exceeded (429)"));
        upsertReturns(UpsertResult.NEW);

        CollectionResult result = service.collectKoreaPerformed(FROM, TO);

        assertThat(result).extracting(CollectionResult::collected, CollectionResult::errors).containsExactly(1, 1);
    }

    @Test
    @DisplayName("TC-OPP-046 수집_411TH와한국수행에다걸림_둘째는무변경")
    void 수집_411TH와한국수행에다걸림_둘째는무변경() {
        OpportunityData both = notice("SAME-1", "DEPT OF THE ARMY.411TH CSB", KOREA);
        given(samGovApiClient.searchOpportunities(eq("411TH CSB"), any(), any(), eq(1000), eq(0), isNull()))
                .willReturn(page(1, List.of(both)));
        given(samGovApiClient.searchOpportunities(isNull(), eq(FROM), eq(TO), eq(1000), eq(0), isNull()))
                .willReturn(page(1, List.of(both)));
        upsertReturns(UpsertResult.NEW, UpsertResult.UNCHANGED);

        CollectionResult csb = service.collectByKeyword("411TH CSB", 30);
        CollectionResult korea = service.collectKoreaPerformed(FROM, TO);

        assertThat(List.of(csb.collected(), korea.collected(), korea.unchanged())).containsExactly(1, 0, 1);
    }

    @Test
    @DisplayName("TC-OPP-048 다음쪽부르기_411TH검색1000건넘음_offset1로부름")
    void 다음쪽부르기_411TH검색1000건넘음_offset1로부름() {
        given(samGovApiClient.searchOpportunities(eq("411TH CSB"), any(), any(), eq(1000), eq(0), isNull()))
                .willReturn(page(1200, notices(1000, "A", "DEPT OF THE ARMY.411TH CSB", null)));
        given(samGovApiClient.searchOpportunities(eq("411TH CSB"), any(), any(), eq(1000), eq(1), isNull()))
                .willReturn(page(1200, notices(200, "B", "DEPT OF THE ARMY.411TH CSB", null)));
        upsertReturns(UpsertResult.NEW);

        CollectionResult result = service.collectByKeyword("411TH CSB", 30);

        assertThat(result.collected()).isEqualTo(1200);
    }
}
