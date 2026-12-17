package com.biddingagency.integration.registration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * 같은 서버에서 도는 사업자등록증 읽기 서비스 (CR-228, registration-reader/).
 * 파일 이름에는 회사나 사람 이름이 들어 있을 수 있어 파일 내용과 형식만 보낸다. 실패는 예외로 낸다.
 */
@Component
public class RegistrationReaderClient {

    private final RestTemplate restTemplate;
    private final URI readUri;

    /** 보이지 않는 값은 빈 글자다. openedOn 은 yyyy-MM-dd */
    public record Registration(boolean certificate, String companyName, String businessNumber,
                               List<String> representativeNames, String openedOn, String address) {
    }

    @Autowired
    public RegistrationReaderClient(RestTemplateBuilder builder,
                                    @Value("${app.registration-reader.base-url}") String baseUrl,
                                    @Value("${app.registration-reader.connect-timeout-ms}") long connectTimeoutMs,
                                    @Value("${app.registration-reader.read-timeout-ms}") long readTimeoutMs) {
        this(builder.setConnectTimeout(Duration.ofMillis(connectTimeoutMs))
                .setReadTimeout(Duration.ofMillis(readTimeoutMs)).build(), baseUrl);
    }

    RegistrationReaderClient(RestTemplate restTemplate, String baseUrl) {
        this.restTemplate = restTemplate;
        this.readUri = URI.create(baseUrl + "/read");
    }

    public Registration read(byte[] content, String contentType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(contentType));
        Registration read = restTemplate
                .exchange(new RequestEntity<>(content, headers, HttpMethod.POST, readUri), Registration.class).getBody();
        if (read == null) {
            throw new RestClientException("사업자등록증 읽기 응답이 비어 있음");
        }
        return read;
    }
}
