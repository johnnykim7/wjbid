package com.biddingagency.domain.samkey.service;

import com.biddingagency.domain.event.SamKeyExpiringEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;

/**
 * TC-SAMKEY-016 ~ 020 (CR-203, POL-044)
 */
@ExtendWith(MockitoExtension.class)
class SamKeyExpiryServiceTest {

    private static final UUID KEY_ID = UUID.fromString("00000000-0000-0000-0000-000000000203");
    private static final List<Integer> ALERT_DAYS = List.of(14, 7, 3, 1);

    @Mock
    private SamApiKeyService samApiKeyService;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @InjectMocks
    private SamKeyExpiryService service;

    private void givenDaysRemaining(long days, List<Integer> alertDays) {
        given(samApiKeyService.currentTerm()).willReturn(Optional.of(
                new SamKeyTerm(KEY_ID, "SAM-0a1b2c3d…", LocalDate.of(2027, 2, 12), days)));
        lenient().when(samApiKeyService.alertDays()).thenReturn(alertDays);
    }

    // TC-SAMKEY-016
    @Test
    @DisplayName("만료14일전_교체임박알림발행")
    void 만료14일전_교체임박알림발행() {
        givenDaysRemaining(14, ALERT_DAYS);

        service.publishDueAlert();

        ArgumentCaptor<SamKeyExpiringEvent> event = ArgumentCaptor.forClass(SamKeyExpiringEvent.class);
        then(eventPublisher).should().publishEvent(event.capture());
        assertThat(event.getValue().getDaysRemaining()).isEqualTo(14);
        assertThat(event.getValue().getEntityId()).isEqualTo(KEY_ID);
        assertThat(event.getValue().getExpiresOn()).isEqualTo(LocalDate.of(2027, 2, 12));
    }

    // TC-SAMKEY-017
    @Test
    @DisplayName("알림날아님_발행안됨")
    void 알림날아님_발행안됨() {
        givenDaysRemaining(10, ALERT_DAYS);

        service.publishDueAlert();

        then(eventPublisher).should(never()).publishEvent(any());
    }

    // TC-SAMKEY-018
    @Test
    @DisplayName("알림날설정비었음_발행안됨")
    void 알림날설정비었음_발행안됨() {
        givenDaysRemaining(14, List.of());

        service.publishDueAlert();

        then(eventPublisher).should(never()).publishEvent(any());
    }

    // TC-SAMKEY-019
    @Test
    @DisplayName("만료지남_교체임박알림발행안됨")
    void 만료지남_교체임박알림발행안됨() {
        givenDaysRemaining(-1, ALERT_DAYS);

        service.publishDueAlert();

        then(eventPublisher).should(never()).publishEvent(any());
    }

    // TC-SAMKEY-020
    @Test
    @DisplayName("등록키없음_발행안됨")
    void 등록키없음_발행안됨() {
        given(samApiKeyService.currentTerm()).willReturn(Optional.empty());

        boolean published = service.publishDueAlert();

        assertThat(published).isFalse();
        then(eventPublisher).should(never()).publishEvent(any());
    }
}
