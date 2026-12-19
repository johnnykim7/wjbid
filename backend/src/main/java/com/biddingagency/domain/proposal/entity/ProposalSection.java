package com.biddingagency.domain.proposal.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Proposal Section — Subfactor 단위 (CR-027). CR-028 write-section 과 1:1.
 *
 * Subfactor 강제 안 한 공고는 section 1개로 통합 (subfactorLabel NULL).
 * status FSM 은 CR-030 부분 재생성·LOCKED 안전장치의 기준 (BIZ HUMAN_EDITED 보호).
 */
@Entity
@Table(name = "proposal_section",
        indexes = {
                @Index(name = "idx_proposal_section_chapter", columnList = "chapter_id"),
                @Index(name = "idx_proposal_section_status", columnList = "status"),
                @Index(name = "idx_proposal_section_order", columnList = "chapter_id, order_no")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class ProposalSection extends BaseEntity {

    @Column(name = "chapter_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID chapterId;

    /** 공고 그대로, NULL 가능 (통합 section) */
    @Column(name = "subfactor_label", length = 50)
    private String subfactorLabel;

    @Column(name = "title", length = 500)
    private String title;

    /** 작성 지침 */
    @Column(name = "scope", columnDefinition = "TEXT")
    private String scope;

    /** Section L/M 발췌 ID 배열 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "requirement_refs", columnDefinition = "JSON")
    private List<String> requirementRefs;

    /** 이 절을 쓸 때 보는 고객 서류 읽기 readingId 배열 (CR-169, BIZ-088) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "source_reading_ids", columnDefinition = "JSON")
    private List<String> sourceReadingIds;

    @Column(name = "min_words")
    private Integer minWords;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private SectionStatus status = SectionStatus.PENDING;

    @Column(name = "order_no", nullable = false)
    @Builder.Default
    private Integer orderNo = 0;

    /** 목차 전략표 줄 (CR-172, BIZ-126). 평가받지 않는 문서의 절은 비어 있다 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "outline_json", columnDefinition = "JSON")
    private Map<String, Object> outlineJson;

    /** 섹션 기획서 (CR-172, BIZ-128). 저장 검사를 거친 꼴만 들어온다 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "plan_json", columnDefinition = "JSON")
    private Map<String, Object> planJson;

    @Column(name = "planned_at")
    private LocalDateTime plannedAt;

    /** 양식 원문 {sourceFile, pageFrom, pageTo, text}. 쪽 사이는 쪽 나눔 문자다 (CR-173, BIZ-133) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "form_source_json", columnDefinition = "JSON")
    private Map<String, Object> formSourceJson;

    /** 채움 검사를 통과한 양식 채움 목록 (CR-173, BIZ-134) */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "form_fills_json", columnDefinition = "JSON")
    private List<Map<String, Object>> formFillsJson;

    /** 고칠 것 (CR-174, BIZ-146). 서버가 절 작성을 부르기 직전마다 정하고 get_section_context 가 fixNotes 로 싣는다 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fix_notes_json", columnDefinition = "JSON")
    private Map<String, Object> fixNotesJson;

    // Business methods — status FSM (화이트리스트는 Service에서 검증; 여기선 단순 전이)

    public void markDrafting() {
        guardNotLocked();
        this.status = SectionStatus.DRAFTING;
    }

    public void markDrafted() {
        guardNotLocked();
        this.status = SectionStatus.DRAFTED;
    }

    public void markVerified() {
        guardNotLocked();
        this.status = SectionStatus.VERIFIED;
    }

    public void markNeedsRegen() {
        guardNotLocked();
        this.status = SectionStatus.NEEDS_REGEN;
    }

    /** 사람이 다듬은 후 잠금 — 이후 어떤 자동 트리거도 차단 (CR-030). */
    public void lock() {
        this.status = SectionStatus.LOCKED;
    }

    /** 잠금 해제는 명시 액션만. 재작업 가능하도록 DRAFTED 로 복귀. */
    public void unlock() {
        if (this.status != SectionStatus.LOCKED) {
            throw new IllegalStateException("Section is not locked");
        }
        this.status = SectionStatus.DRAFTED;
    }

    public boolean isLocked() {
        return this.status.isLocked();
    }

    public void updateOrder(int orderNo) {
        this.orderNo = orderNo;
    }

    public void updateMeta(String subfactorLabel, String title, String scope,
                           List<String> requirementRefs, Integer minWords) {
        if (subfactorLabel != null) this.subfactorLabel = subfactorLabel;
        if (title != null) this.title = title;
        if (scope != null) this.scope = scope;
        if (requirementRefs != null) this.requirementRefs = requirementRefs;
        if (minWords != null) this.minWords = minWords;
    }

    public void savePlan(Map<String, Object> plan, LocalDateTime now) {
        guardNotLocked();
        this.planJson = plan;
        this.plannedAt = now;
    }

    /** BIZ-160: 섹션 기획서가 재료의 근거로 건 읽은 고객 서류를 절 작성과 절 검증이 받도록 근거 서류 뒤에 더한다 */
    public void addSourceReadings(Collection<String> readingIds) {
        guardNotLocked();
        Set<String> merged = new LinkedHashSet<>(sourceReadingIds == null ? List.of() : sourceReadingIds);
        if (merged.addAll(readingIds)) {
            this.sourceReadingIds = new ArrayList<>(merged);
        }
    }

    /** BIZ-178: 고객이 서류를 바꾸거나 지웠거나 만료되어 이 건의 읽음 서류에 없는 근거 서류를 뺀다 */
    public void removeSourceReadings(Collection<String> readingIds) {
        guardNotLocked();
        if (sourceReadingIds == null || readingIds.isEmpty()) {
            return;
        }
        List<String> kept = new ArrayList<>(sourceReadingIds);
        if (kept.removeAll(readingIds)) {
            this.sourceReadingIds = kept;
        }
    }

    public boolean hasPlan() {
        return planJson != null && !planJson.isEmpty();
    }

    public boolean hasOutline() {
        return outlineJson != null && !outlineJson.isEmpty();
    }

    public boolean hasFormSource() {
        return formSourceJson != null && formSourceJson.get("text") instanceof String text && !text.isBlank();
    }

    /** 양식 원문의 글. 양식 원문이 없으면 null */
    public String formSourceText() {
        return hasFormSource() ? (String) formSourceJson.get("text") : null;
    }

    public void setFixNotes(Map<String, Object> fixNotes) {
        this.fixNotesJson = fixNotes;
    }

    public void saveFormFills(List<Map<String, Object>> fills) {
        guardNotLocked();
        this.formFillsJson = fills;
    }

    /** 섹션 기획서 충실도 체크리스트의 REQ ID 별 답의 형태 값. 기획서가 없으면 비어 있다 */
    public Map<String, String> plannedAnswerForms() {
        Map<String, String> forms = new LinkedHashMap<>();
        if (planJson != null && planJson.get("checklist") instanceof List<?> rows) {
            for (Object row : rows) {
                if (row instanceof Map<?, ?> line && line.get("reqId") != null && line.get("answerForm") != null) {
                    forms.put(line.get("reqId").toString(), line.get("answerForm").toString());
                }
            }
        }
        return forms;
    }

    private void guardNotLocked() {
        if (this.status.isLocked()) {
            throw new IllegalStateException("Cannot transition LOCKED section — unlock first");
        }
    }
}
