package com.biddingagency.integration.registration;

import com.biddingagency.integration.registration.RegistrationReaderClient.Registration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** TC-AUTH-069, TC-AUTH-070: 등록증 읽기 서비스 요청과 응답 해석 (CR-228, BID-AUTH-011) */
class RegistrationReaderClientTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G'};
    private static final String ANSWER = """
            {"certificate": true, "companyName": "한빛환경", "businessNumber": "123-45-67890",
             "representativeNames": ["김민수", "이영희"], "openedOn": "", "address": "경기도 가상시 시험로 1"}""";

    private MockRestServiceServer server;
    private RegistrationReaderClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new RegistrationReaderClient(restTemplate, "http://reader.test");
    }

    @Test
    @DisplayName("TC-AUTH-069 요청_파일본문과형식")
    void 요청_파일본문과형식() {
        server.expect(requestTo("http://reader.test/read")).andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.IMAGE_PNG)).andExpect(content().bytes(PNG))
                .andExpect(headerDoesNotExist(HttpHeaders.CONTENT_DISPOSITION))
                .andRespond(withSuccess(ANSWER, MediaType.APPLICATION_JSON));

        client.read(PNG, "image/png");

        server.verify();
    }

    @Test
    @DisplayName("TC-AUTH-070 응답_해석")
    void 응답_해석() {
        server.expect(requestTo("http://reader.test/read")).andRespond(withSuccess(ANSWER, MediaType.APPLICATION_JSON));

        assertThat(client.read(PNG, "image/png"))
                .isEqualTo(new Registration(true, "한빛환경", "123-45-67890", List.of("김민수", "이영희"), "", "경기도 가상시 시험로 1"));
    }

    static Stream<ResponseCreator> failures() {
        return Stream.of(withStatus(HttpStatus.UNPROCESSABLE_ENTITY), withServerError(),
                withException(new SocketTimeoutException()), withSuccess());
    }

    @ParameterizedTest(name = "TC-AUTH-070 응답_오류_예외 {index}")
    @MethodSource("failures")
    void 응답_오류_예외(ResponseCreator failure) {
        server.expect(requestTo("http://reader.test/read")).andRespond(failure);

        assertThatThrownBy(() -> client.read(PNG, "image/png")).isInstanceOf(RestClientException.class);
    }
}
