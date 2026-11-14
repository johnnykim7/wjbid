package com.biddingagency.integration.samgov.client;

import com.biddingagency.common.EvidenceLogger;
import com.biddingagency.domain.samkey.SamKeys;
import com.biddingagency.domain.samkey.service.SamKeyProvider;
import com.biddingagency.integration.samgov.dto.SAMOpportunityResponse;
import com.biddingagency.integration.samgov.quota.SamQuotaLogger;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;

/**
 * SAM.gov API Client
 *
 * Interacts with SAM.gov Opportunities API v2
 */
@Slf4j
@Component
public class SAMGovApiClient {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("MM/dd/yyyy");

    /** 키 확인 검색이 보는 공고 게시 기간(일). 한 건만 받으므로 길이는 결과에 상관없다 */
    private static final int KEY_CHECK_DAYS = 7;

    private final String apiUrl;
    private final SamKeyProvider samKeyProvider;
    private final ObjectMapper objectMapper;
    private final CloseableHttpClient httpClient;
    private final SamQuotaLogger quotaLogger;
    private final Clock clock;
    /** 관리자가 저장 단추를 누르고 기다리는 시간이라 수집보다 짧게 둔다 */
    private final RequestConfig keyCheckConfig;

    public SAMGovApiClient(
            @Value("${app.sam-gov.api-url}") String apiUrl,
            @Value("${app.sam-gov.key-check-timeout-seconds:30}") long keyCheckTimeoutSeconds,
            SamKeyProvider samKeyProvider,
            ObjectMapper objectMapper,
            SamQuotaLogger quotaLogger,
            Clock clock) {
        this.apiUrl = apiUrl;
        this.samKeyProvider = samKeyProvider;
        this.objectMapper = objectMapper;
        this.quotaLogger = quotaLogger;
        this.clock = clock;
        this.keyCheckConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.ofSeconds(keyCheckTimeoutSeconds))
                .setResponseTimeout(Timeout.ofSeconds(keyCheckTimeoutSeconds))
                .build();
        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.ofSeconds(30))
                .setResponseTimeout(Timeout.ofSeconds(120))
                .build();
        this.httpClient = HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .build();
    }

    /**
     * Search opportunities by keyword
     */
    public SAMOpportunityResponse searchOpportunities(String keyword, LocalDate postedFrom,
                                                      LocalDate postedTo, int limit, int offset) {
        return searchOpportunities(keyword, postedFrom, postedTo, limit, offset, null);
    }

    /**
     * CR-136: 공고 유형(SAM ptype, 예 낙찰 공지 a)으로 좁혀 검색한다. procurementType 이 null 이면 모든 유형.
     */
    public SAMOpportunityResponse searchOpportunities(String keyword, LocalDate postedFrom,
                                                      LocalDate postedTo, int limit, int offset,
                                                      String procurementType) {
        // 키가 없으면 부르지 않는다. 빈 키로 부르면 하루 호출 한도만 쓰고 401 이 온다 (BIZ-143)
        String apiKey = samKeyProvider.currentKey().orElseThrow(SamKeyMissingException::new);
        try {
            String query = buildSearchQuery(keyword, postedFrom, postedTo, limit, offset, procurementType);
            // 키가 실린 주소는 기록에 남기지 않는다 (BIZ-142)
            log.info("Calling SAM.gov API: {}?{}", apiUrl, query);

            HttpGet request = new HttpGet(apiUrl + "?api_key=" + encodeValue(apiKey) + "&" + query);
            request.addHeader("X-Api-Key", apiKey);
            request.addHeader("Accept", "application/json");

            String reqId = UUID.randomUUID().toString();
            Map<String, Object> reqSummary = Map.of("keyword", keyword != null ? keyword : "", "limit", limit);

            return httpClient.execute(request, response -> {
                int statusCode = response.getCode();
                org.apache.hc.core5.http.Header[] headers = response.getHeaders();
                String responseBody = EntityUtils.toString(response.getEntity());

                if (statusCode == 200) {
                    SAMOpportunityResponse result = objectMapper.readValue(responseBody, SAMOpportunityResponse.class);
                    // SAM.gov sometimes returns 200 with a quota-exceeded JSON body
                    if (result.getOpportunitiesData() == null && responseBody.contains("throttled")) {
                        log.warn("SAM.gov quota exceeded (200 throttled): {}", responseBody);
                        // CR-036: throttle은 200이어도 쿼터 소진 — 에러로 계측(응답 본문에 한도 단서)
                        quotaLogger.record(SamQuotaLogger.EP_SEARCH, 200, headers, false, responseBody);
                        EvidenceLogger.logFailure("sam-gov", "GET /opportunities/v2/search", reqId,
                                reqSummary, Map.of("statusCode", 200, "throttled", true), "THROTTLED");
                        throw new RuntimeException("SAM.gov API quota exceeded (throttled)");
                    }
                    int count = result.getOpportunitiesData() != null ? result.getOpportunitiesData().size() : 0;
                    quotaLogger.record(SamQuotaLogger.EP_SEARCH, 200, headers, true, null);
                    EvidenceLogger.logSuccess("sam-gov", "GET /opportunities/v2/search", reqId,
                            reqSummary, Map.of("statusCode", 200, "resultCount", count));
                    return result;
                } else if (statusCode == 429) {
                    log.warn("SAM.gov API rate limited (429). Body: {}", responseBody);
                    quotaLogger.record(SamQuotaLogger.EP_SEARCH, 429, headers, false, responseBody);
                    EvidenceLogger.logFailure("sam-gov", "GET /opportunities/v2/search", reqId,
                            reqSummary, Map.of("statusCode", 429), "RATE_LIMITED");
                    throw new RuntimeException("SAM.gov API quota exceeded (429)");
                } else {
                    log.error("SAM.gov API error. Status: {}, Body: {}", statusCode, responseBody);
                    quotaLogger.record(SamQuotaLogger.EP_SEARCH, statusCode, headers, false, responseBody);
                    EvidenceLogger.logFailure("sam-gov", "GET /opportunities/v2/search", reqId,
                            reqSummary, Map.of("statusCode", statusCode), String.valueOf(statusCode));
                    throw new RuntimeException("SAM.gov API returned status: " + statusCode);
                }
            });

        } catch (IOException e) {
            log.error("Error calling SAM.gov API", e);
            // CR-036: 응답을 못 받은 호출(timeout/IO 실패)도 쿼터를 소진했을 수 있다 — error로 계측
            quotaLogger.record(SamQuotaLogger.EP_SEARCH, null, null, false,
                    e.getClass().getSimpleName() + ": " + e.getMessage());
            EvidenceLogger.logTimeout("sam-gov", "GET /opportunities/v2/search",
                    UUID.randomUUID().toString(), Map.of("keyword", keyword != null ? keyword : ""));
            throw new RuntimeException("Failed to call SAM.gov API", e);
        }
    }

    /**
     * CR-022 2차: noticedesc URL을 호출해 본문(평문) 응답을 가져온다.
     * SAM 응답 형식: {"description": "<HTML or plain text>"} (빈 본문이면 " " 한 칸).
     * 호출 실패/빈 본문 시 null 반환. 예외 안 던짐(수집 흐름 방해 방지).
     */
    public String fetchNoticeDescription(String noticeDescUrl) {
        if (noticeDescUrl == null || noticeDescUrl.isBlank()) return null;
        String apiKey = samKeyProvider.currentKey().orElse(null);
        if (apiKey == null) {
            log.warn("[CR-203] SAM 키가 없어 noticedesc 를 받지 않습니다: {}", noticeDescUrl);
            return null;
        }
        try {
            String url = noticeDescUrl + (noticeDescUrl.contains("?") ? "&" : "?") + "api_key=" + encodeValue(apiKey);
            HttpGet request = new HttpGet(url);
            request.addHeader("Accept", "application/json");
            return httpClient.execute(request, response -> {
                int statusCode = response.getCode();
                org.apache.hc.core5.http.Header[] headers = response.getHeaders();
                String body = EntityUtils.toString(response.getEntity());
                if (statusCode != 200) {
                    log.warn("[CR-022-2] noticedesc {}: {}", statusCode, noticeDescUrl);
                    // CR-036: noticedesc도 SAM 쿼터를 쓴다 — non-200(throttle/429 포함) 계측
                    quotaLogger.record(SamQuotaLogger.EP_NOTICEDESC, statusCode, headers, false, body);
                    return null;
                }
                // CR-036: throttle은 200 + throttled 본문으로도 올 수 있음
                boolean throttled = body != null && body.contains("throttled");
                quotaLogger.record(SamQuotaLogger.EP_NOTICEDESC, 200, headers, !throttled, throttled ? body : null);
                @SuppressWarnings("unchecked")
                Map<String, Object> json = objectMapper.readValue(body, Map.class);
                Object desc = json.get("description");
                if (!(desc instanceof String s)) return null;
                String trimmed = s.trim();
                return trimmed.isEmpty() ? null : trimmed;
            });
        } catch (Exception e) {
            log.warn("[CR-022-2] noticedesc fetch 실패: {} ({})", noticeDescUrl, e.getMessage());
            // CR-036: 응답을 못 받은 호출(timeout/IO 실패)도 쿼터를 소진했을 수 있다 — error로 계측
            quotaLogger.record(SamQuotaLogger.EP_NOTICEDESC, null, null, false,
                    e.getClass().getSimpleName() + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * CR-203: 새 키로 SAM.gov 검색을 한 건만 해 본다 (BIZ-141). 지금 키와 상관없이 넘긴 키로 부른다.
     * 이 호출도 SAM.gov 하루 호출 한도를 한 번 쓰므로 계측하되, 수집 실패 판별(search 계측)과 섞이지 않게 따로 센다.
     */
    public SamKeyCheck checkKey(String candidateKey) {
        LocalDate today = LocalDate.now(clock);
        String query = buildSearchQuery(null, today.minusDays(KEY_CHECK_DAYS), today, 1, 0, null);
        HttpGet request = new HttpGet(apiUrl + "?api_key=" + encodeValue(candidateKey) + "&" + query);
        request.addHeader("X-Api-Key", candidateKey);
        request.addHeader("Accept", "application/json");
        request.setConfig(keyCheckConfig);
        try {
            return httpClient.execute(request, response -> {
                int status = response.getCode();
                String body = EntityUtils.toString(response.getEntity());
                SamKeyCheck result = classifyKeyCheck(status, body);
                quotaLogger.record(SamQuotaLogger.EP_KEY_CHECK, status, response.getHeaders(),
                        result == SamKeyCheck.ACCEPTED,
                        result == SamKeyCheck.ACCEPTED ? null : redact(body, candidateKey));
                log.info("[CR-203] SAM 키 확인: key={}, status={}, result={}", SamKeys.mask(candidateKey), status, result);
                return result;
            });
        } catch (IOException | RuntimeException e) {
            quotaLogger.record(SamQuotaLogger.EP_KEY_CHECK, null, null, false,
                    redact(e.getClass().getSimpleName() + ": " + e.getMessage(), candidateKey));
            log.warn("[CR-203] SAM 키 확인 중 SAM.gov 에 닿지 못했습니다: key={}, {}",
                    SamKeys.mask(candidateKey), e.getClass().getSimpleName());
            return SamKeyCheck.UNVERIFIED;
        }
    }

    static SamKeyCheck classifyKeyCheck(int status, String body) {
        if (status == 200) {
            // 하루 한도를 넘으면 200 에 throttled 본문이 온다. 키가 맞는지는 알 수 없다
            return body != null && body.contains("throttled") ? SamKeyCheck.UNVERIFIED : SamKeyCheck.ACCEPTED;
        }
        if (status == 401 || status == 403) {
            return SamKeyCheck.REJECTED;
        }
        return SamKeyCheck.UNVERIFIED;
    }

    private static String redact(String text, String key) {
        if (text == null || key == null || key.isEmpty()) return text;
        return text.replace(key, SamKeys.mask(key));
    }

    /**
     * 검색 조건(api_key 뺀 나머지). 키는 부르는 쪽이 붙이고, 기록에는 이것만 남긴다
     */
    private String buildSearchQuery(String keyword, LocalDate postedFrom, LocalDate postedTo,
                                    int limit, int offset, String procurementType) {
        StringBuilder url = new StringBuilder();

        if (keyword != null && !keyword.isEmpty()) {
            // CR-036: q는 SAM v2 미지원 파라미터 — 무시되어 날짜창 전체 공고가 반환됐다(4880건).
            // 우리가 원하는 건 발주처(organization)가 411TH CSB인 공고이므로 정식 파라미터
            // organizationName으로 서버측 필터한다. totalRecords가 실수치로 떨어져 1콜로 끝난다.
            // (client-side organizationMatches는 이중 안전망으로 유지)
            String orgName = keyword.replaceAll("\"", "").trim();
            url.append("&organizationName=").append(encodeValue(orgName));
        }

        if (postedFrom != null) {
            url.append("&postedFrom=").append(postedFrom.format(DATE_FORMATTER));
        }

        if (postedTo != null) {
            url.append("&postedTo=").append(postedTo.format(DATE_FORMATTER));
        }

        if (procurementType != null && !procurementType.isBlank()) {
            url.append("&ptype=").append(encodeValue(procurementType));
        }

        url.append("&limit=").append(Math.min(limit, 1000)); // Max 1000 per request
        url.append("&offset=").append(offset);

        return url.substring(1);
    }

    /**
     * URL encode value
     */
    private String encodeValue(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * Close HTTP client
     */
    public void close() {
        try {
            httpClient.close();
        } catch (IOException e) {
            log.error("Error closing HTTP client", e);
        }
    }
}
