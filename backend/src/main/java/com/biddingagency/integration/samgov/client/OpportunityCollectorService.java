package com.biddingagency.integration.samgov.client;

import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.service.IndustryClassifier;
import com.biddingagency.domain.opportunity.service.OpportunityService;
import com.biddingagency.domain.opportunity.service.OpportunityTranslationService;
import com.biddingagency.domain.opportunity.service.SamCollectionPolicy;
import com.biddingagency.domain.opportunity.service.SamDateTimePolicy;
import com.biddingagency.domain.rfp.entity.IndustryType;
import com.biddingagency.integration.samgov.dto.SAMOpportunityResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAccessor;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Opportunity Collector Service
 *
 * Collects opportunities from SAM.gov and stores them in database
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OpportunityCollectorService {

    private static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_ONLY_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATETIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SAMGovApiClient samGovApiClient;
    private final OpportunityService opportunityService;
    private final IndustryClassifier industryClassifier;
    private final OpportunityTranslationService translationService;
    private final com.biddingagency.domain.opportunity.service.OpportunitySelectionEnricher selectionEnricher;
    private final SamCollectionPolicy collectionPolicy;
    private final SamDateTimePolicy dateTimePolicy;

    /**
     * Determine start date for incremental sync:
     * - If DB has data: use latest posted_date - 1 day (1-day overlap for safety)
     * - If DB is empty: fall back to today - fallbackDaysBack (initial load)
     */
    private LocalDate determineStartDate(int fallbackDaysBack) {
        return opportunityService.findLatestPostedDate()
                .map(latestDate -> {
                    LocalDate startDate = latestDate.toLocalDate().minusDays(1);
                    log.info("Incremental sync: DB latest posted_date={}, using postedFrom={}",
                            latestDate.toLocalDate(), startDate);
                    return startDate;
                })
                .orElseGet(() -> {
                    LocalDate startDate = LocalDate.now().minusDays(fallbackDaysBack);
                    log.info("DB is empty, initial load: using postedFrom={} ({} days back)",
                            startDate, fallbackDaysBack);
                    return startDate;
                });
    }

    /**
     * Collect opportunities by keyword (incremental sync)
     *
     * @param keyword          SAM.gov keyword to search
     * @param fallbackDaysBack days to look back when DB is empty (initial load)
     */
    public CollectionResult collectByKeyword(String keyword, int fallbackDaysBack) {
        log.info("Starting collection for keyword: {}", keyword);

        LocalDate postedFrom = determineStartDate(fallbackDaysBack);
        LocalDate postedTo = LocalDate.now();

        Tally tally = new Tally();
        try {
            // CR-026: SAM 이 발주처 조건을 넘어 보낸 무관 공고는 발주처 낱말로 한 번 더 거른다
            SamPaging.forEachPage(samGovApiClient, keyword, postedFrom, postedTo, null,
                    page -> ingestAll(page, data -> organizationMatches(data, keyword), tally));
        } catch (Exception e) {
            log.error("Error during collection for keyword: {}", keyword, e);
            tally.errors++;
        }

        CollectionResult result = tally.result();
        log.info("Collection completed for keyword '{}': {}", keyword, result);
        return result;
    }

    /**
     * 한국 수행 찾기 (BIZ-150). SAM 검색은 나라로 거르지 못해 게시일 창의 공고 전부를 쪽마다 받고,
     * 수행 장소가 한국인 것만(BIZ-149) 411TH CSB 공고와 같은 경로로 넣는다.
     * 한 쪽이라도 받지 못하면 오류로 세고 멈춘다. 그 앞 쪽에서 거른 공고는 이미 넣은 뒤다.
     */
    public CollectionResult collectKoreaPerformed(LocalDate postedFrom, LocalDate postedTo) {
        log.info("Starting Korea place-of-performance scan: postedFrom={}, postedTo={}", postedFrom, postedTo);
        KoreaPlaceMatcher matcher = KoreaPlaceMatcher.of(collectionPolicy.koreaPlaceTerms());

        Tally tally = new Tally();
        try {
            int calls = SamPaging.forEachPage(samGovApiClient, null, postedFrom, postedTo, null,
                    page -> ingestAll(page, data -> matcher.matches(data.getPlaceOfPerformance()), tally));
            log.info("Korea scan SAM calls: {}", calls);
        } catch (Exception e) {
            log.error("Error during Korea place-of-performance scan {} ~ {}", postedFrom, postedTo, e);
            tally.errors++;
        }

        CollectionResult result = tally.result();
        log.info("Korea scan completed: {}", result);
        return result;
    }

    private void ingestAll(List<SAMOpportunityResponse.OpportunityData> page,
                           Predicate<SAMOpportunityResponse.OpportunityData> target, Tally tally) {
        for (SAMOpportunityResponse.OpportunityData data : page) {
            try {
                if (!target.test(data)) {
                    continue;
                }
                IngestOutcome result = ingest(data);
                switch (result.result()) {
                    case NEW -> {
                        tally.created++;
                        // CR-015: 메일의 신규 건수는 시설관리로 분류된 공고만 센다
                        if (result.industryType() != null) {
                            tally.targetCreated++;
                        }
                    }
                    case CHANGED -> tally.changed++;
                    case UNCHANGED -> tally.unchanged++;
                    case DUPLICATE -> tally.duplicate++; // CR-042: 동일 content_hash 재게시 차단
                }
            } catch (Exception e) {
                log.error("Error processing opportunity: {}", data.getNoticeId(), e);
                tally.errors++;
            }
        }
    }

    /**
     * 받은 공고 한 건을 넣거나 갱신한다. 새 공고면 선별 메타와 번역을 붙이고,
     * 낙찰 정보가 오면 이미 있던 공고라도 업체와 금액을 채운다(CR-136, BID-MKT-007).
     * 메타와 낙찰 정보 저장이 실패해도 수집은 이어 간다.
     */
    public IngestOutcome ingest(SAMOpportunityResponse.OpportunityData data) {
        ProcessResult result = processOpportunity(data);
        boolean awardChanged = false;
        if (result.opportunity() != null) {
            java.util.UUID oppId = result.opportunity().getId();
            if (result.result() == OpportunityService.UpsertResult.NEW) {
                // CR-022 2차: 코드 매핑·금액·장소 메타 즉시 반영(동기). 실패해도 수집 방해 안 함.
                try {
                    selectionEnricher.applyMeta(oppId, data);
                } catch (Exception ex) {
                    log.warn("[CR-022-2] 선별 메타 반영 실패 id={}: {}", oppId, ex.getMessage());
                }
                // CR-022 (재구현): 신규 공고 제목/본문 비동기 번역.
                // CR-164: 번역 대기 칸이 차도 아래 낙찰 정보 저장은 이어 간다(BIZ-070).
                try {
                    translationService.translateAsync(oppId);
                } catch (TaskRejectedException ex) {
                    log.warn("[CR-164] 번역 대기 칸이 차서 번역을 넣지 못함 id={}", oppId);
                }
            }
            if (data.getAward() != null) {
                try {
                    awardChanged = selectionEnricher.applyAward(oppId, data.getAward());
                } catch (Exception ex) {
                    log.warn("[CR-136] 낙찰 정보 저장 실패 id={}: {}", oppId, ex.getMessage());
                }
            }
        }
        return new IngestOutcome(result.result(), result.industryType(), awardChanged);
    }

    /**
     * CR-026: 키워드의 모든 토큰이 발주처(fullParentPathName)에 포함될 때만 통과.
     * SAM phrase 검색을 우회해 들어오는 무관 부서 공고(DLA, NAVSUP 등)를 차단.
     * 키워드가 비어있으면 통과.
     */
    boolean organizationMatches(SAMOpportunityResponse.OpportunityData data, String keyword) {
        if (keyword == null || keyword.isBlank()) return true;
        String org = data.getOrganizationName();
        if (org == null || org.isBlank()) return false;
        String orgUpper = org.toUpperCase();
        // 키워드를 따옴표/공백 기준으로 토큰화, 모두 포함해야 OK
        for (String token : keyword.replaceAll("\"", "").trim().split("\\s+")) {
            if (token.isEmpty()) continue;
            if (!orgUpper.contains(token.toUpperCase())) return false;
        }
        return true;
    }

    /**
     * Process single opportunity.
     * CR-009: upsert 결과(NEW/CHANGED/UNCHANGED)와 분류 결과를 반환한다.
     */
    private ProcessResult processOpportunity(SAMOpportunityResponse.OpportunityData data) {
        String noticeId = data.getNoticeId();

        ZoneId unzonedZone = dateTimePolicy.unzonedTimeZone();
        LocalDateTime postedDate = parseDate(data.getPostedDate(), unzonedZone);
        LocalDateTime responseDeadline = parseDate(data.getResponseDeadLine(), unzonedZone);

        // Create raw JSON — store all displayable fields for DTO mapping
        Map<String, Object> rawJson = new HashMap<>();
        rawJson.put("noticeId", data.getNoticeId());
        rawJson.put("title", data.getTitle());
        rawJson.put("type", data.getType());
        rawJson.put("organizationName", data.getOrganizationName());
        rawJson.put("naicsCode", data.getNaicsCode());
        rawJson.put("classificationCode", data.getClassificationCode());
        rawJson.put("setAside", data.getTypeOfSetAsideDescription());
        rawJson.put("description", extractDescription(data.getDescription()));
        // 수행 장소와 계약 사무소 주소는 받은 그대로 둔다(BIZ-004). 계약 사무소는 장소가 아니다(BIZ-103)
        rawJson.put("placeOfPerformance", data.getPlaceOfPerformance());
        rawJson.put("officeAddress", data.getOfficeAddress());
        rawJson.put("resourceLinks", data.getResourceLinks());
        rawJson.put("postedDate", data.getPostedDate());
        rawJson.put("responseDeadLine", data.getResponseDeadLine());
        if (data.getAward() != null) {
            rawJson.put("award", data.getAward()); // CR-136: 낙찰 정보도 원본에 남긴다(BIZ-004)
        }

        // Calculate content hash for change detection
        String contentHash = calculateHash(data);

        // CR-042: 중복 재게시 차단. noticeId 신규인데 동일 content_hash(제목·유형·게시일·마감일·기관 일치)가
        // 살아있는 공고에 이미 있으면 INSERT하지 않고 DUPLICATE로 집계.
        // (기존 noticeId 매칭 건은 amendment 갱신 경로라 여기서 막지 않는다 — createOrUpdate가 CHANGED/UNCHANGED 처리)
        if (!opportunityService.existsByNoticeId(noticeId)
                && opportunityService.existsLiveByContentHash(contentHash)) {
            log.info("[CR-042] 중복 재게시 skip: noticeId={}, contentHash={}", noticeId, contentHash);
            return new ProcessResult(OpportunityService.UpsertResult.DUPLICATE, null, null);
        }

        // CR-014: 사업유형 자동분류 (BIZ-018). naics/PSC/title 기반, 미매칭 시 null
        IndustryType industryType = industryClassifier.classify(
                data.getNaicsCode(), data.getClassificationCode(), data.getTitle());

        // Create or update
        OpportunityService.UpsertOutcome outcome = opportunityService.createOrUpdate(
                noticeId,
                data.getSolicitationNumber(),
                data.getTitle(),
                data.getType(),
                data.getOrganizationName(),
                postedDate,
                responseDeadline,
                data.getUiLink(),
                null, // description link
                rawJson,
                contentHash,
                industryType,
                data.getResourceLinks() // CR-019: SAM 첨부 적재
        );

        return new ProcessResult(outcome.result(), industryType, outcome.opportunity()); // CR-022: 비동기 번역 트리거용 엔티티
    }

    /**
     * SAM 날짜 문자열을 서울 시각으로 읽는다. 저장 칸은 서울 벽시계다.
     * 날짜만 온 값(게시일)은 달력 날짜라 그 날 자정으로 둔다. 시간대 표시가 붙은 날짜 시각은 서울 시각으로 옮긴다.
     * 시간대 표시가 없는 날짜 시각은 unzonedZone 의 시각으로 보고 서울 시각으로 옮긴다(POL-047).
     * SAM 문서는 마감의 시간대를 정하지 않고, 시간대 없이 오는 마감이 실제로 있다(CR-223).
     */
    static LocalDateTime parseDate(String dateStr, ZoneId unzonedZone) {
        if (dateStr == null || dateStr.isBlank()) {
            return null;
        }
        String value = dateStr.trim();
        try {
            return LocalDate.parse(value, DATE_ONLY_FORMATTER).atStartOfDay();
        } catch (DateTimeParseException ignored) {}
        try {
            TemporalAccessor parsed = DateTimeFormatter.ISO_DATE_TIME.parseBest(value, ZonedDateTime::from, LocalDateTime::from);
            if (parsed instanceof ZonedDateTime zoned) {
                return toServiceZone(zoned);
            }
            return toServiceZone(((LocalDateTime) parsed).atZone(unzonedZone));
        } catch (DateTimeParseException ignored) {}
        try {
            return toServiceZone(LocalDateTime.parse(value, DATETIME_FORMATTER).atZone(unzonedZone));
        } catch (DateTimeParseException ignored) {}

        log.warn("Failed to parse date: {}", dateStr);
        return null;
    }

    private static LocalDateTime toServiceZone(ZonedDateTime dateTime) {
        return dateTime.withZoneSameInstant(SERVICE_ZONE).toLocalDateTime();
    }

    /**
     * Extract plain text description from SAM.gov description field.
     * API returns either:
     * - List of maps: [{"body": "...", "label": "..."}]
     * - Plain String: "description text"
     */
    @SuppressWarnings("unchecked")
    private String extractDescription(Object description) {
        if (description == null) return null;
        if (description instanceof String s) {
            return s.isBlank() ? null : s;
        }
        if (description instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Object body = map.get("body");
                    if (body instanceof String s && !s.isBlank()) {
                        return s;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Calculate content hash for change detection
     */
    private String calculateHash(SAMOpportunityResponse.OpportunityData data) {
        String content = String.format("%s|%s|%s|%s|%s",
                data.getTitle(),
                data.getType(),
                data.getPostedDate(),
                data.getResponseDeadLine(),
                data.getOrganizationName());
        return DigestUtils.md5DigestAsHex(content.getBytes());
    }

    /**
     * Collection result.
     * collected = 전체 신규(NEW), targetNew = 그중 IndustryClassifier 매칭(시설관리 타깃) 신규 (CR-015),
     * changed = 기존이지만 contentHash 변경(CR-009 실제 갱신), unchanged = 변동 없음,
     * duplicate = 동일 content_hash 재게시 차단(CR-042).
     */
    public record CollectionResult(int collected, int targetNew, int changed, int unchanged, int duplicate, int errors) {
    }

    private static final class Tally {
        int created;
        int targetCreated;
        int changed;
        int unchanged;
        int duplicate;
        int errors;

        CollectionResult result() {
            return new CollectionResult(created, targetCreated, changed, unchanged, duplicate, errors);
        }
    }

    /** ingest 결과: upsert 결과, 분류된 사업유형(미분류 시 null), 낙찰 정보로 저장값이 바뀌었는지(CR-136). */
    public record IngestOutcome(OpportunityService.UpsertResult result, IndustryType industryType, boolean awardChanged) {
    }

    /** processOpportunity 결과: upsert 결과(NEW/CHANGED/UNCHANGED) + 분류된 사업유형(미분류 시 null). */
    private record ProcessResult(OpportunityService.UpsertResult result, IndustryType industryType, Opportunity opportunity) {
    }
}
