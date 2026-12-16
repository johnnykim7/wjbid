package com.biddingagency.integration.nts;

import com.biddingagency.domain.member.entity.NtsResult;
import com.biddingagency.integration.nts.NtsBusinessClient.NtsCheck;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** TC-AUTH-051, TC-AUTH-052: 국세청 진위확인 요청과 응답 해석 (CR-228, BIZ-174) */
class NtsBusinessClientTest {

    private static final String BASE = "https://nts.test/v1";
    private static final LocalDate OPENED = LocalDate.of(2020, 3, 1);

    private RestTemplate restTemplate;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
    }

    private NtsBusinessClient client(String serviceKey) {
        return new NtsBusinessClient(restTemplate, BASE, serviceKey);
    }

    private NtsCheck ask() {
        return client("key").validate("1234567890", "김민수", OPENED);
    }

    @Test
    @DisplayName("TC-AUTH-051 요청_세값만_형식정리")
    void 요청_세값만_형식정리() throws IOException {
        JsonNode[] sent = new JsonNode[1];
        server.expect(requestTo(startsWith(BASE + "/validate"))).andExpect(method(HttpMethod.POST))
                .andExpect(r -> sent[0] = new ObjectMapper().readTree(((MockClientHttpRequest) r).getBodyAsString()))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        client("key").validate("123-45-67890", "  김민수 ", OPENED);

        assertThat(sent[0]).isEqualTo(new ObjectMapper().readTree(
                "{\"businesses\":[{\"b_no\":\"1234567890\",\"start_dt\":\"20200301\",\"p_nm\":\"김민수\"}]}"));
    }

    @ParameterizedTest(name = "서비스키 {0} 은 {1} 로 보낸다")
    @CsvSource({"a+b/c==,a%2Bb%2Fc%3D%3D", "a%2Bb%2Fc%3D%3D,a%2Bb%2Fc%3D%3D"})
    void 서비스키_포털이준두가지모양_같은값으로보냄(String key, String sent) {
        server.expect(requestTo(BASE + "/validate?returnType=JSON&serviceKey=" + sent))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        client(key).validate("1234567890", "김민수", OPENED);

        server.verify();
    }

    @ParameterizedTest(name = "TC-AUTH-052 valid {0}, 상태 {1} 은 {2}")
    @CsvSource({"01,01,MATCHED,01", "01,02,MATCHED,02", "01,03,MATCHED,03", "01,'',UNAVAILABLE,", "02,'',MISMATCHED,"})
    void 응답_해석(String valid, String status, NtsResult result, String businessStatus) {
        server.expect(anything()).andRespond(withSuccess("{\"status_code\":\"OK\",\"data\":[{\"valid\":\"" + valid
                + "\",\"status\":{\"b_stt_cd\":\"" + status + "\"}}]}", MediaType.APPLICATION_JSON));

        assertThat(ask()).isEqualTo(new NtsCheck(result, businessStatus));
    }

    @Test
    @DisplayName("TC-AUTH-052 오류응답_조회하지못함")
    void 오류응답_조회하지못함() {
        server.expect(anything()).andRespond(withServerError());

        assertThat(ask()).isEqualTo(NtsCheck.UNAVAILABLE);
    }

    @Test
    @DisplayName("TC-AUTH-052 제한시간초과_조회하지못함")
    void 제한시간초과_조회하지못함() {
        server.expect(anything()).andRespond(withException(new SocketTimeoutException("timeout")));

        assertThat(ask()).isEqualTo(NtsCheck.UNAVAILABLE);
    }

    @Test
    @DisplayName("TC-AUTH-052 서비스키없음_부르지않고조회하지못함")
    void 서비스키없음_부르지않음() {
        assertThat(client(" ").validate("1234567890", "김민수", OPENED)).isEqualTo(NtsCheck.UNAVAILABLE);
    }
}
