package com.biddingagency.domain.review.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 입찰 건의 전체 리뷰 회차 (CR-174, BID-DOC-012, BIZ-147).
 *
 * 입찰 건 하나에 회차 여러 줄이고 지금 회차는 started_at 이 가장 늦은 회차다.
 * sections_json 은 시작 때 절마다 본문 지문이고 리뷰 지적의 지남을 가르는 데 쓴다(BIZ-145).
 */
@Entity
@Table(name = "proposal_reviews",
        indexes = @Index(name = "idx_proposal_reviews_bid_request", columnList = "bid_request_id, started_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class ProposalReview extends BaseEntity {

    @Column(name = "bid_request_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID bidRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReviewStatus status;

    @Column(name = "evaluation_method", length = 20)
    private String evaluationMethod;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sections_json", nullable = false, columnDefinition = "JSON")
    private List<Map<String, Object>> sectionsJson;

    @Column(name = "started_by", nullable = false, columnDefinition = "BINARY(16)")
    private UUID startedBy;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "findings_saved_at")
    private LocalDateTime findingsSavedAt;

    @Column(name = "finding_count", nullable = false)
    @Builder.Default
    private int findingCount = 0;

    /** CR-212 전 회차는 NULL 이다 */
    @Enumerated(EnumType.STRING)
    @Column(name = "phase", length = 20)
    private ReviewPhase phase;

    public boolean isRunning() {
        return status == ReviewStatus.RUNNING;
    }

    public boolean isDone() {
        return status == ReviewStatus.DONE;
    }

    /** CR-212 전 회차. 판정, 찾은 쪽, 진행 단계가 없다 */
    public boolean isLegacy() {
        return phase == null;
    }

    public void enter(ReviewPhase phase) {
        this.phase = phase;
    }

    public void recordFindings(int saved, LocalDateTime now) {
        if (this.findingsSavedAt == null) {
            this.findingsSavedAt = now;
        }
        this.findingCount += saved;
    }

    public void markDone(LocalDateTime now) {
        this.status = ReviewStatus.DONE;
        this.finishedAt = now;
        this.failureReason = null;
    }

    public void markFailed(String reason, LocalDateTime now) {
        this.status = ReviewStatus.FAILED;
        this.failureReason = reason == null ? null : reason.length() > 500 ? reason.substring(0, 500) : reason;
        this.finishedAt = now;
    }

    /** 시작 때 남긴 그 절의 본문 지문. 그때 없던 절이면 null */
    public String sectionHash(UUID sectionId) {
        if (sectionsJson == null) return null;
        String id = sectionId.toString();
        for (Map<String, Object> row : sectionsJson) {
            if (id.equals(String.valueOf(row.get("sectionId")))) {
                Object hash = row.get("hash");
                return hash == null ? null : hash.toString();
            }
        }
        return null;
    }
}
