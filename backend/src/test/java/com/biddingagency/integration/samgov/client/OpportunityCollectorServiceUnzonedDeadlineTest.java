package com.biddingagency.integration.samgov.client;

import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.service.IndustryClassifier;
import com.biddingagency.domain.opportunity.service.OpportunitySelectionEnricher;
import com.biddingagency.domain.opportunity.service.OpportunityService;
import com.biddingagency.domain.opportunity.service.OpportunityService.UpsertOutcome;
import com.biddingagency.domain.opportunity.service.OpportunityService.UpsertResult;
import com.biddingagency.domain.opportunity.service.OpportunityTranslationService;
import com.biddingagency.domain.opportunity.service.SamDateTimePolicy;
import com.biddingagency.integration.samgov.dto.SAMOpportunityResponse.OpportunityData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

/**
 * TC-OPP-068 (CR-223): 시간대 없는 SAM 마감도 수집에서 마감으로 저장된다(POL-047, BID-OPP-001). SAM 은 Mock 이고 값은 상용 원본(W90VN827RA002) 그대로다.
 */
@ExtendWith(MockitoExtension.class)
class OpportunityCollectorServiceUnzonedDeadlineTest {

    @Mock private SAMGovApiClient samGovApiClient;
    @Mock private OpportunityService opportunityService;
    @Mock private IndustryClassifier industryClassifier;
    @Mock private OpportunityTranslationService translationService;
    @Mock private OpportunitySelectionEnricher selectionEnricher;
    @Mock private SamDateTimePolicy dateTimePolicy;

    @InjectMocks
    private OpportunityCollectorService service;

    @Test
    @DisplayName("IT-09-051 1 TC-OPP-068 시간대없는마감_수집_마감저장됨")
    void 시간대없는마감_수집_마감저장됨() {
        OpportunityData data = new OpportunityData();
        data.setNoticeId("40f8230ef2d24bb79426ba2561113fe0");
        data.setSolicitationNumber("W90VN827RA002");
        data.setTitle("Operation and Maintenance of Land-Farm Facility");
        data.setType("Combined Synopsis/Solicitation");
        data.setOrganizationName("DEPT OF DEFENSE.DEPT OF THE ARMY.AMC.ACC.ACC-OO.411TH CSB.0906 AQ CO     CONTRACTING BAT");
        data.setPostedDate("2026-12-03");
        data.setResponseDeadLine("2027-01-04T11:00:00");
        given(dateTimePolicy.unzonedTimeZone()).willReturn(ZoneId.of("Asia/Seoul"));
        Opportunity saved = Opportunity.builder().noticeId(data.getNoticeId()).title(data.getTitle()).active(true).build();
        ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
        given(opportunityService.createOrUpdate(anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .willReturn(new UpsertOutcome(saved, UpsertResult.NEW));

        service.ingest(data);

        ArgumentCaptor<LocalDateTime> deadline = ArgumentCaptor.forClass(LocalDateTime.class);
        then(opportunityService).should().createOrUpdate(anyString(), any(), any(), any(), any(), any(),
                deadline.capture(), any(), any(), any(), any(), any(), any());
        assertThat(deadline.getValue()).isEqualTo(LocalDateTime.of(2027, 1, 4, 11, 0));
    }
}
