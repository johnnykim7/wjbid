package com.biddingagency.domain.notice.entity;

import com.biddingagency.common.BaseEntity;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.entity.OpportunityVisibility;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Notice (공고문) — CR-016.
 *
 * 원본(Opportunity, SAM 수집물)에서 관리자가 선별해 한글화+요약한 산출물.
 * 원본 1:N 공고문. 원본은 손대지 않고 보존, 공고문은 별개 엔티티로 노출/비노출 관리.
 * 구 OpportunityAnalysis(한글화+요약 결과)를 흡수.
 *
 * - generationStatus: 한글화 생성 진행 상태 (PENDING→ANALYZING→COMPLETED/FAILED)
 * - visibility: 고객 노출 상태 (HIDDEN/VISIBLE) — 생성 상태와 별개 축
 */
@Entity
@Table(name = "notices",
        indexes = {
                @Index(name = "idx_notices_opportunity", columnList = "opportunity_id"),
                @Index(name = "idx_notices_generation_status", columnList = "generation_status"),
                @Index(name = "idx_notices_visibility", columnList = "visibility")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class Notice extends BaseEntity {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    /** CR-222: price_items_json 안의 공고 가격 표 원문 줄 칸 */
    public static final String PRICE_SOURCES_KEY = "sources";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "opportunity_id", nullable = false, columnDefinition = "BINARY(16)")
    private Opportunity opportunity;

    @Enumerated(EnumType.STRING)
    @Column(name = "generation_status", nullable = false, length = 20)
    @Builder.Default
    private NoticeGenerationStatus generationStatus = NoticeGenerationStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 20)
    @Builder.Default
    private OpportunityVisibility visibility = OpportunityVisibility.HIDDEN;

    @Column(name = "korean_title", length = 500)
    private String koreanTitle;

    @Column(name = "summary_json", columnDefinition = "longtext")
    private String summaryJsonRaw;

    @Column(name = "document_formats_json", columnDefinition = "longtext")
    private String documentFormatsJsonRaw;

    @Column(name = "required_documents_json", columnDefinition = "longtext")
    private String requiredDocumentsJsonRaw;

    @Column(name = "llm_prompt_preset_json", columnDefinition = "longtext")
    private String llmPromptPresetJsonRaw;

    /** CR-021: TipTap JSON 본문 — PDF 양식 풍부도 재현용 (사람이 읽는 본문) */
    @Column(name = "content_json", columnDefinition = "longtext")
    private String contentJsonRaw;

    /** CR-028: Section L/M 에서 도출한 FACTOR/Subfactor 트리 (proposal-design 입력). NULL 가능 */
    @Column(name = "factor_tree_json", columnDefinition = "longtext")
    private String factorTreeJsonRaw;

    /** CR-028: Price 항목·수량·단위 추천 (단가 제외). NULL 가능 */
    @Column(name = "price_items_json", columnDefinition = "longtext")
    private String priceItemsJsonRaw;

    /** CR-159: 공고 분석이 낸 컴플라이언스 매트릭스 그대로. 요구 항목의 매트릭스 줄을 맞추는 원천(BIZ-045). NULL 가능 */
    @Column(name = "compliance_matrix_json", columnDefinition = "longtext")
    private String complianceMatrixJsonRaw;

    /**
     * CR-038: 공고문 분석 추출 사실의 근거(JSON 배열). 각 원소 = {key,value,sourceFile,sourceQuote,page,confidence}.
     * markCompleted 에 포함시켜 전체치환 — 교정 채팅(CR-033)이 Notice 통째 덮어쓸 때 facts 도 함께 보존되도록.
     */
    @Column(name = "extracted_facts_json", columnDefinition = "longtext")
    private String extractedFactsJsonRaw;

    @Column(name = "analyzed_at")
    private LocalDateTime analyzedAt;

    /** CR-039: 한글화/분석 시작(markAnalyzing) 시각 — stuck 자동 정리 임계 판정 기준. updatedAt 대신 전용 필드. */
    @Column(name = "analysis_started_at")
    private LocalDateTime analysisStartedAt;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "workflow_run_id")
    private String workflowRunId;

    /** 공고문을 만든 관리자 */
    @Column(name = "created_by", columnDefinition = "BINARY(16)")
    private UUID createdBy;

    // JSON accessor methods

    public Map<String, Object> getSummaryJson() {
        return parseJson(summaryJsonRaw);
    }

    public Map<String, Object> getDocumentFormatsJson() {
        return parseJson(documentFormatsJsonRaw);
    }

    public Map<String, Object> getRequiredDocumentsJson() {
        return parseJson(requiredDocumentsJsonRaw);
    }

    public Map<String, Object> getLlmPromptPresetJson() {
        return parseJson(llmPromptPresetJsonRaw);
    }

    /** CR-021: TipTap JSON 본문 (PDF 양식 풍부도) */
    public Map<String, Object> getContentJson() {
        return parseJson(contentJsonRaw);
    }

    /** CR-028: FACTOR/Subfactor 트리 (proposal-design 입력) */
    public Map<String, Object> getFactorTreeJson() {
        return parseJson(factorTreeJsonRaw);
    }

    /**
     * CR-028: Price 항목·수량·단위 추천 (단가 제외).
     * CR-222: 공고 가격 표 원문 줄(sources)은 제출 검사 대조만 읽으므로 절 작성, 가격 표, 입찰 분석이 받는 이 값에서는 제외한다.
     */
    public Map<String, Object> getPriceItemsJson() {
        Map<String, Object> all = parseJson(priceItemsJsonRaw);
        if (all == null || !all.containsKey(PRICE_SOURCES_KEY)) return all;
        Map<String, Object> items = new java.util.LinkedHashMap<>(all);
        items.remove(PRICE_SOURCES_KEY);
        return items;
    }

    /** CR-222: 공고 가격 표 원문 줄 {lines, changes}. 이 CR 전에 분석한 공고는 null */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getPriceSourcesJson() {
        Map<String, Object> all = parseJson(priceItemsJsonRaw);
        return all != null && all.get(PRICE_SOURCES_KEY) instanceof Map<?, ?> sources ? (Map<String, Object>) sources : null;
    }

    /** CR-159: 컴플라이언스 매트릭스. NULL 이면 매트릭스를 내지 않은 분석 */
    public Map<String, Object> getComplianceMatrixJson() {
        return parseJson(complianceMatrixJsonRaw);
    }

    /** CR-038: 추출 사실 목록(JSON 배열). 근거 추적·교정 채팅용. NULL 가능 */
    public java.util.List<Map<String, Object>> getExtractedFactsJson() {
        return parseJsonList(extractedFactsJsonRaw);
    }

    private Map<String, Object> parseJson(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return OBJECT_MAPPER.readValue(raw, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to parse JSON", e);
        }
    }

    private java.util.List<Map<String, Object>> parseJsonList(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return OBJECT_MAPPER.readValue(raw, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to parse JSON list", e);
        }
    }

    private String toJsonString(Map<String, Object> map) {
        if (map == null) return null;
        try {
            return OBJECT_MAPPER.writeValueAsString(map);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize JSON", e);
        }
    }

    private String toJsonString(java.util.List<Map<String, Object>> list) {
        if (list == null) return null;
        try {
            return OBJECT_MAPPER.writeValueAsString(list);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("Failed to serialize JSON list", e);
        }
    }

    // Business methods — 생성(한글화) 축

    public void markAnalyzing(String workflowRunId) {
        this.generationStatus = NoticeGenerationStatus.ANALYZING;
        this.workflowRunId = workflowRunId;
        this.analysisStartedAt = LocalDateTime.now();  // CR-039: stuck 판정 기준 시각
        this.errorMessage = null;
    }

    /**
     * CR-115: run 시작 직후 runId 만 채운다(상태·시작시각 불변).
     * markAnalyzing(null) 로 이미 ANALYZING 진입한 뒤, Aimbase run POST 성공 시점에 호출.
     */
    public void attachWorkflowRunId(String workflowRunId) {
        this.workflowRunId = workflowRunId;
    }

    /** CR-039: ANALYZING 상태에서만 강제 중단 가능 여부. */
    public boolean isAnalyzing() {
        return this.generationStatus == NoticeGenerationStatus.ANALYZING;
    }

    public void markCompleted(String koreanTitle,
                              Map<String, Object> summaryJson,
                              Map<String, Object> documentFormatsJson,
                              Map<String, Object> requiredDocumentsJson,
                              Map<String, Object> llmPromptPresetJson,
                              Map<String, Object> contentJson,
                              java.util.List<Map<String, Object>> extractedFactsJson) {
        this.generationStatus = NoticeGenerationStatus.COMPLETED;
        this.koreanTitle = koreanTitle;
        this.summaryJsonRaw = toJsonString(summaryJson);
        this.documentFormatsJsonRaw = toJsonString(documentFormatsJson);
        this.requiredDocumentsJsonRaw = toJsonString(requiredDocumentsJson);
        this.llmPromptPresetJsonRaw = toJsonString(llmPromptPresetJson);
        this.contentJsonRaw = toJsonString(contentJson);
        // CR-038: facts 전체치환. null 이면 기존값 유지(교정 채팅이 facts 안 보낸 경우 보존 — get 이 반환하므로 보통은 옴).
        if (extractedFactsJson != null) {
            this.extractedFactsJsonRaw = toJsonString(extractedFactsJson);
        }
        this.analyzedAt = LocalDateTime.now();
        this.errorMessage = null;
    }

    public void markFailed(String errorMessage) {
        this.generationStatus = NoticeGenerationStatus.FAILED;
        this.errorMessage = errorMessage;
    }

    public void resetForRegeneration() {
        this.generationStatus = NoticeGenerationStatus.PENDING;
        this.errorMessage = null;
        this.workflowRunId = null;
    }

    public void updateResult(String koreanTitle,
                             Map<String, Object> summaryJson,
                             Map<String, Object> documentFormatsJson,
                             Map<String, Object> requiredDocumentsJson,
                             Map<String, Object> llmPromptPresetJson,
                             Map<String, Object> contentJson) {
        if (koreanTitle != null) this.koreanTitle = koreanTitle;
        this.summaryJsonRaw = toJsonString(summaryJson);
        this.documentFormatsJsonRaw = toJsonString(documentFormatsJson);
        this.requiredDocumentsJsonRaw = toJsonString(requiredDocumentsJson);
        this.llmPromptPresetJsonRaw = toJsonString(llmPromptPresetJson);
        if (contentJson != null) this.contentJsonRaw = toJsonString(contentJson);
    }

    /**
     * CR-028: 정제 시 도출한 FACTOR 트리 / Price 항목을 저장.
     * 정제(NoticeService) 가 Section L/M 에서 도출하지 못하면 호출하지 않음 → NULL 유지,
     * 그 경우 proposal-design WF 가 공고 본문에서 직접 발췌한다.
     */
    public void updateFactorTree(Map<String, Object> factorTreeJson, Map<String, Object> priceItemsJson) {
        if (factorTreeJson != null) this.factorTreeJsonRaw = toJsonString(factorTreeJson);
        if (priceItemsJson != null) this.priceItemsJsonRaw = toJsonString(priceItemsJson);
    }

    /**
     * CR-159: 매트릭스를 담는다. 교정 채팅처럼 매트릭스를 보내지 않는 저장이 앞 분석의 매트릭스를 지우지 않게 null 이면 그대로 둔다.
     */
    public void updateComplianceMatrix(Map<String, Object> complianceMatrixJson) {
        if (complianceMatrixJson != null) this.complianceMatrixJsonRaw = toJsonString(complianceMatrixJson);
    }

    // Business methods — 노출 축 (게이트②)

    /** 검수 완료 → 고객 노출. 한글화가 완료된 공고문만 노출 가능 (BIZ). */
    public void publish() {
        this.visibility = OpportunityVisibility.VISIBLE;
    }

    public void hide() {
        this.visibility = OpportunityVisibility.HIDDEN;
    }

    public boolean isVisible() {
        return this.visibility == OpportunityVisibility.VISIBLE;
    }

    public boolean isGenerationCompleted() {
        return this.generationStatus == NoticeGenerationStatus.COMPLETED;
    }
}
