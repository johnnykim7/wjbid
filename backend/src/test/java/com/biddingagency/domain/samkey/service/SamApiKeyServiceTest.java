package com.biddingagency.domain.samkey.service;

import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.samkey.SamKeyError;
import com.biddingagency.domain.samkey.SamKeyException;
import com.biddingagency.domain.samkey.dto.SamKeyStatus;
import com.biddingagency.domain.samkey.entity.SamApiKey;
import com.biddingagency.domain.samkey.repository.SamApiKeyRepository;
import com.biddingagency.domain.setting.entity.SettingKey;
import com.biddingagency.domain.setting.service.SystemSettingService;
import com.biddingagency.integration.samgov.client.SAMGovApiClient;
import com.biddingagency.integration.samgov.client.SamKeyCheck;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;

/**
 * TC-SAMKEY-001 ~ 012 (CR-203, BID-OPP-012, BIZ-141 ~ 143, POL-044)
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class SamApiKeyServiceTest {

    private static final String KEY = "SAM-0a1b2c3d-4e5f-6a7b-8c9d-0e1f2a3b4c5d";
    private static final String ISSUE_URL = "https://sam.gov/profile/details";
    /** 2026-11-14 08:35 Asia/Seoul */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-13T23:35:00Z"), ZoneId.of("UTC"));

    @Mock
    private SamApiKeyRepository repository;
    @Mock
    private MemberRepository memberRepository;
    @Mock
    private SystemSettingService settings;
    @Mock
    private SAMGovApiClient samGovApiClient;

    private final List<SamApiKey> rows = new ArrayList<>();
    private SamApiKeyService service;

    @BeforeEach
    void setUp() {
        service = new SamApiKeyService(repository, memberRepository, settings, samGovApiClient, CLOCK);
        lenient().when(repository.save(any(SamApiKey.class))).thenAnswer(inv -> {
            rows.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        lenient().when(repository.findFirstByOrderByRegisteredAtDesc()).thenAnswer(inv ->
                rows.stream().max(Comparator.comparing(SamApiKey::getRegisteredAt)));
        lenient().when(settings.findLong(SettingKey.SAM_KEY_VALID_DAYS)).thenReturn(Optional.of(90L));
        lenient().when(settings.findValue(SettingKey.SAM_KEY_ALERT_DAYS)).thenReturn(Optional.of("14,7,3,1"));
        lenient().when(settings.findValue(SettingKey.SAM_KEY_ISSUE_URL)).thenReturn(Optional.of(ISSUE_URL));
    }

    // TC-SAMKEY-001
    @Test
    @DisplayName("키저장_SAM이200_저장되고만료예정일계산됨")
    void 키저장_SAM이200_저장되고만료예정일계산됨() {
        given(samGovApiClient.checkKey(KEY)).willReturn(SamKeyCheck.ACCEPTED);

        SamKeyStatus status = service.replace(KEY, UUID.randomUUID());

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getRegisteredAt()).isEqualTo(LocalDateTime.of(2026, 11, 14, 8, 35));
        assertThat(status.expiresOn()).isEqualTo(LocalDate.of(2027, 2, 12));
        assertThat(status.daysRemaining()).isEqualTo(90L);
    }

    // TC-SAMKEY-002, 003
    @Test
    @DisplayName("키저장_SAM이401이나403_거부되고저장안됨")
    void 키저장_SAM이401이나403_거부되고저장안됨() {
        rows.add(SamApiKey.register("SAM-0ld00000-1111-2222-3333-444444444444", null, LocalDateTime.of(2026, 11, 1, 9, 0)));
        given(samGovApiClient.checkKey(KEY)).willReturn(SamKeyCheck.REJECTED);

        assertThatThrownBy(() -> service.replace(KEY, UUID.randomUUID()))
                .isInstanceOf(SamKeyException.class)
                .extracting(e -> ((SamKeyException) e).getError()).isEqualTo(SamKeyError.SAM_KEY_REJECTED);
        assertThat(rows).hasSize(1);
        assertThat(service.status().maskedKey()).isEqualTo("SAM-0ld00000\u2026");
    }

    // TC-SAMKEY-004, 005
    @Test
    @DisplayName("키저장_SAM에닿지못함_확인못함으로거부")
    void 키저장_SAM에닿지못함_확인못함으로거부() {
        given(samGovApiClient.checkKey(KEY)).willReturn(SamKeyCheck.UNVERIFIED);

        assertThatThrownBy(() -> service.replace(KEY, UUID.randomUUID()))
                .extracting(e -> ((SamKeyException) e).getError()).isEqualTo(SamKeyError.SAM_KEY_UNVERIFIED);
        assertThat(rows).isEmpty();
        assertThat(SamKeyError.SAM_KEY_UNVERIFIED.status().value()).isEqualTo(502);
    }

    // TC-SAMKEY-006
    @Test
    @DisplayName("키저장_앞뒤공백_잘라서확인하고저장")
    void 키저장_앞뒤공백_잘라서확인하고저장() {
        given(samGovApiClient.checkKey(KEY)).willReturn(SamKeyCheck.ACCEPTED);

        service.replace("  \n" + KEY + " \t\n", UUID.randomUUID());

        then(samGovApiClient).should().checkKey(KEY);
        assertThat(rows.get(0).getApiKey()).isEqualTo(KEY);
    }

    // TC-SAMKEY-007
    @ParameterizedTest
    @ValueSource(strings = {"", "   ", " \n\t "})
    @DisplayName("키저장_빈값_거부")
    void 키저장_빈값_거부(String blank) {
        assertThatThrownBy(() -> service.replace(blank, UUID.randomUUID()))
                .extracting(e -> ((SamKeyException) e).getError()).isEqualTo(SamKeyError.SAM_KEY_EMPTY);
        then(samGovApiClient).should(never()).checkKey(anyString());
    }

    // TC-SAMKEY-008
    @Test
    @DisplayName("지금키_두번등록_늦은등록이지금키")
    void 지금키_두번등록_늦은등록이지금키() {
        rows.add(SamApiKey.register("SAM-aaaaaaaa-1111-2222-3333-444444444444", null, LocalDateTime.of(2026, 11, 14, 8, 0)));
        rows.add(SamApiKey.register("SAM-bbbbbbbb-1111-2222-3333-444444444444", null, LocalDateTime.of(2026, 11, 10, 8, 0)));

        SamKeyStatus status = service.status();

        assertThat(status.maskedKey()).isEqualTo("SAM-aaaaaaaa…");
        assertThat(status.expiresOn()).isEqualTo(LocalDate.of(2027, 2, 12));
    }

    // TC-SAMKEY-009
    @Test
    @DisplayName("지금키_등록없음_registered거짓")
    void 지금키_등록없음_registered거짓() {
        SamKeyStatus status = service.status();

        assertThat(status.registered()).isFalse();
        assertThat(status.maskedKey()).isNull();
        assertThat(status.registeredAt()).isNull();
        assertThat(status.expiresOn()).isNull();
        assertThat(status.daysRemaining()).isNull();
        assertThat(status.issueUrl()).isEqualTo(ISSUE_URL);
    }

    // TC-SAMKEY-010
    @Test
    @DisplayName("조회응답_키전체값없음")
    void 조회응답_키전체값없음() throws Exception {
        rows.add(SamApiKey.register(KEY, null, LocalDateTime.of(2026, 11, 14, 8, 35)));

        SamKeyStatus status = service.status();
        String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(status);

        assertThat(status.maskedKey()).isEqualTo("SAM-0a1b2c3d…");
        assertThat(json).doesNotContain(KEY.substring(12));
    }

    // TC-SAMKEY-011
    @ParameterizedTest
    @ValueSource(longs = {0, -5})
    @DisplayName("유효일수설정_1보다작음_90으로계산")
    void 유효일수설정_1보다작음_90으로계산(long days) {
        given(settings.findLong(SettingKey.SAM_KEY_VALID_DAYS)).willReturn(Optional.of(days));
        rows.add(SamApiKey.register(KEY, null, LocalDateTime.of(2026, 11, 14, 8, 35)));

        assertThat(service.status().expiresOn()).isEqualTo(LocalDate.of(2027, 2, 12));
    }

    // TC-SAMKEY-011
    @Test
    @DisplayName("유효일수설정_비었음_90으로계산")
    void 유효일수설정_비었음_90으로계산() {
        given(settings.findLong(SettingKey.SAM_KEY_VALID_DAYS)).willReturn(Optional.empty());
        rows.add(SamApiKey.register(KEY, null, LocalDateTime.of(2026, 11, 14, 8, 35)));

        assertThat(service.status().expiresOn()).isEqualTo(LocalDate.of(2027, 2, 12));
    }

    // TC-SAMKEY-012
    @ParameterizedTest
    @EnumSource(value = SamKeyCheck.class)
    @DisplayName("키저장요청_서버기록에키전체값없음")
    void 키저장요청_서버기록에키전체값없음(SamKeyCheck result, CapturedOutput output) {
        given(samGovApiClient.checkKey(KEY)).willReturn(result);

        try {
            service.replace(KEY, UUID.randomUUID());
        } catch (SamKeyException ignored) {
            // 거부도 기록을 남기므로 함께 본다
        }

        assertThat(output.getAll()).contains("SAM-0a1b2c3d").doesNotContain(KEY.substring(12));
    }
}
