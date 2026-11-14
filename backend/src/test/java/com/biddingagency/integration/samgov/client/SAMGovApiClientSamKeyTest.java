package com.biddingagency.integration.samgov.client;

import com.biddingagency.domain.samkey.service.SamKeyProvider;
import com.biddingagency.integration.samgov.quota.SamQuotaLogger;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.HttpClientResponseHandler;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

/**
 * TC-SAMKEY-002 ~ 005, 013 ~ 015 의 SAM.gov 호출 쪽 (CR-203, BID-OPP-012, BIZ-141 ~ 143)
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class SAMGovApiClientSamKeyTest {

    private static final String KEY_A = "SAM-aaaaaaaa-1111-2222-3333-444444444444";
    private static final String KEY_B = "SAM-bbbbbbbb-5555-6666-7777-888888888888";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-14T00:00:00Z"), ZoneId.of("Asia/Seoul"));

    @Mock
    private SamKeyProvider samKeyProvider;
    @Mock
    private SamQuotaLogger quotaLogger;
    @Mock
    private CloseableHttpClient httpClient;

    private SAMGovApiClient client;

    @BeforeEach
    void setUp() {
        client = new SAMGovApiClient("https://api.sam.gov/opportunities/v2/search", 30, samKeyProvider,
                new ObjectMapper(), quotaLogger, CLOCK);
        ReflectionTestUtils.setField(client, "httpClient", httpClient);
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<ClassicHttpRequest> answer(int status, String body) throws Exception {
        ArgumentCaptor<ClassicHttpRequest> requests = ArgumentCaptor.forClass(ClassicHttpRequest.class);
        given(httpClient.execute(requests.capture(), any(HttpClientResponseHandler.class))).willAnswer(inv -> {
            BasicClassicHttpResponse response = new BasicClassicHttpResponse(status);
            response.setEntity(new StringEntity(body, ContentType.APPLICATION_JSON));
            return ((HttpClientResponseHandler<Object>) inv.getArgument(1)).handleResponse(response);
        });
        return requests;
    }

    // TC-SAMKEY-013
    @Test
    @DisplayName("키교체뒤_다음수집이새키사용")
    void 키교체뒤_다음수집이새키사용() throws Exception {
        given(samKeyProvider.currentKey()).willReturn(Optional.of(KEY_A), Optional.of(KEY_B));
        ArgumentCaptor<ClassicHttpRequest> requests = answer(200, "{\"totalRecords\":0,\"opportunitiesData\":[]}");
        LocalDate day = LocalDate.of(2026, 11, 14);

        client.searchOpportunities("411TH CSB", day, day, 1000, 0);
        client.searchOpportunities("411TH CSB", day, day, 1000, 0);

        List<ClassicHttpRequest> sent = requests.getAllValues();
        assertThat(sent.get(1).getRequestUri()).contains("api_key=" + KEY_B).doesNotContain(KEY_A);
        assertThat(sent.get(1).getFirstHeader("X-Api-Key").getValue()).isEqualTo(KEY_B);
    }

    // TC-SAMKEY-014
    @Test
    @DisplayName("등록키없음_검색_SAM호출안함")
    void 등록키없음_검색_SAM호출안함() {
        given(samKeyProvider.currentKey()).willReturn(Optional.empty());
        LocalDate day = LocalDate.of(2026, 11, 14);

        assertThatThrownBy(() -> client.searchOpportunities("411TH CSB", day, day, 1000, 0))
                .isInstanceOf(SamKeyMissingException.class);
        then(httpClient).shouldHaveNoInteractions();
    }

    // TC-SAMKEY-015
    @Test
    @DisplayName("본문받기_지금키사용")
    void 본문받기_지금키사용() throws Exception {
        given(samKeyProvider.currentKey()).willReturn(Optional.of(KEY_B));
        ArgumentCaptor<ClassicHttpRequest> requests = answer(200, "{\"description\":\"body\"}");

        client.fetchNoticeDescription("https://api.sam.gov/prod/opportunities/v1/noticedesc?noticeid=x");

        assertThat(requests.getValue().getRequestUri()).contains("api_key=" + KEY_B);
    }

    // TC-SAMKEY-012 (검색 기록)
    @Test
    @DisplayName("검색기록_키실린주소없음")
    void 검색기록_키실린주소없음(CapturedOutput output) throws Exception {
        given(samKeyProvider.currentKey()).willReturn(Optional.of(KEY_A));
        answer(200, "{\"totalRecords\":0,\"opportunitiesData\":[]}");
        LocalDate day = LocalDate.of(2026, 11, 14);

        client.searchOpportunities("411TH CSB", day, day, 1000, 0);

        assertThat(output.getAll()).contains("Calling SAM.gov API").doesNotContain(KEY_A);
    }

    // TC-SAMKEY-001
    @Test
    @DisplayName("키확인_200_받아들임_넘긴키로부름")
    void 키확인_200_받아들임_넘긴키로부름() throws Exception {
        ArgumentCaptor<ClassicHttpRequest> requests = answer(200, "{\"totalRecords\":1,\"opportunitiesData\":[]}");

        assertThat(client.checkKey(KEY_B)).isEqualTo(SamKeyCheck.ACCEPTED);
        assertThat(requests.getValue().getRequestUri()).contains("api_key=" + KEY_B).contains("limit=1");
        then(samKeyProvider).shouldHaveNoInteractions();
    }

    // TC-SAMKEY-002, 003
    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    @DisplayName("키확인_401이나403_거부")
    void 키확인_401이나403_거부(int status) throws Exception {
        answer(status, "{\"error\":{\"code\":\"API_KEY_INVALID\"}}");

        assertThat(client.checkKey(KEY_B)).isEqualTo(SamKeyCheck.REJECTED);
    }

    // TC-SAMKEY-005
    @ParameterizedTest
    @ValueSource(ints = {429, 500, 503})
    @DisplayName("키확인_429나5xx_확인못함")
    void 키확인_429나5xx_확인못함(int status) throws Exception {
        answer(status, "{}");

        assertThat(client.checkKey(KEY_B)).isEqualTo(SamKeyCheck.UNVERIFIED);
    }

    // TC-SAMKEY-005
    @Test
    @DisplayName("키확인_200인데한도소진_확인못함")
    void 키확인_200인데한도소진_확인못함() throws Exception {
        answer(200, "{\"message\":\"API rate limit exceeded\",\"code\":\"throttled\"}");

        assertThat(client.checkKey(KEY_B)).isEqualTo(SamKeyCheck.UNVERIFIED);
    }

    // TC-SAMKEY-004
    @Test
    @DisplayName("키확인_연결실패나시간초과_확인못함")
    @SuppressWarnings("unchecked")
    void 키확인_연결실패나시간초과_확인못함(CapturedOutput output) throws Exception {
        given(httpClient.execute(any(ClassicHttpRequest.class), any(HttpClientResponseHandler.class)))
                .willThrow(new SocketTimeoutException("Read timed out"));

        assertThat(client.checkKey(KEY_B)).isEqualTo(SamKeyCheck.UNVERIFIED);
        assertThat(output.getAll()).doesNotContain(KEY_B);
    }
}
