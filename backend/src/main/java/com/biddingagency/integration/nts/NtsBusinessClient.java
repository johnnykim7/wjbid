package com.biddingagency.integration.nts;

import com.biddingagency.domain.member.entity.NtsResult;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 국세청 사업자등록정보 진위확인 (CR-228, 공공데이터포털 15081808).
 * 필수 세 값만 보낸다. 상호 같은 선택 값은 표기가 조금만 달라도 맞지 않음이 되기 때문이다.
 * 실패는 예외로 내지 않고 조회하지 못함으로 돌려준다. 서비스키와 대표자 성명은 기록에 남기지 않는다.
 */
@Slf4j
@Component
public class NtsBusinessClient {

    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final String VALID = "01";
    private static final String INVALID = "02";

    private final RestTemplate restTemplate;
    private final String baseUrl;
    private final String serviceKey;

    /** businessStatus 는 사업자 상태 코드(01 계속사업자, 02 휴업자, 03 폐업자). 맞음일 때만 있다 */
    public record NtsCheck(NtsResult result, String businessStatus) {
        public static final NtsCheck UNAVAILABLE = new NtsCheck(NtsResult.UNAVAILABLE, null);
    }

    @Autowired
    public NtsBusinessClient(RestTemplateBuilder builder,
                             @Value("${app.nts.base-url}") String baseUrl,
                             @Value("${app.nts.service-key:}") String serviceKey,
                             @Value("${app.nts.connect-timeout-ms}") long connectTimeoutMs,
                             @Value("${app.nts.read-timeout-ms}") long readTimeoutMs) {
        this(builder.setConnectTimeout(Duration.ofMillis(connectTimeoutMs))
                .setReadTimeout(Duration.ofMillis(readTimeoutMs)).build(), baseUrl, serviceKey);
    }

    NtsBusinessClient(RestTemplate restTemplate, String baseUrl, String serviceKey) {
        this.restTemplate = restTemplate;
        this.baseUrl = baseUrl;
        this.serviceKey = serviceKey == null ? "" : serviceKey.trim();
    }

    public NtsCheck validate(String businessNumber, String representativeName, LocalDate openedOn) {
        if (serviceKey.isEmpty()) {
            log.warn("[nts] 서비스키가 없어 조회하지 않음");
            return NtsCheck.UNAVAILABLE;
        }
        Map<String, Object> body = Map.of("businesses", List.of(Map.of(
                "b_no", businessNumber.replaceAll("\\D", ""),
                "start_dt", openedOn.format(BASIC_DATE),
                "p_nm", representativeName.trim())));
        try {
            return interpret(restTemplate.postForObject(validateUri(), body, JsonNode.class));
        } catch (RestClientResponseException e) {
            log.warn("[nts] 조회 실패: HTTP {}", e.getStatusCode().value());
            return NtsCheck.UNAVAILABLE;
        } catch (RestClientException e) {
            // 예외 글에는 부른 주소가 들어갈 수 있어 종류만 남긴다
            log.warn("[nts] 조회 실패: {}", e.getClass().getSimpleName());
            return NtsCheck.UNAVAILABLE;
        }
    }

    private static NtsCheck interpret(JsonNode response) {
        JsonNode line = response == null ? null : response.path("data").path(0);
        String valid = line == null ? "" : line.path("valid").asText("");
        if (INVALID.equals(valid)) {
            return new NtsCheck(NtsResult.MISMATCHED, null);
        }
        String status = line == null ? "" : line.path("status").path("b_stt_cd").asText("").trim();
        if (!VALID.equals(valid) || status.isEmpty()) {
            log.warn("[nts] 해석할 수 없는 응답: valid={}, 사업자 상태 {}", valid, status.isEmpty() ? "없음" : status);
            return NtsCheck.UNAVAILABLE;
        }
        return new NtsCheck(NtsResult.MATCHED, status);
    }

    /** 포털은 같은 키를 인코딩한 값과 하지 않은 값 두 가지로 준다. 어느 쪽을 넣어도 되게 한다 */
    private URI validateUri() {
        String key = serviceKey.contains("%") ? serviceKey : URLEncoder.encode(serviceKey, StandardCharsets.UTF_8);
        return URI.create(baseUrl + "/validate?returnType=JSON&serviceKey=" + key);
    }
}
