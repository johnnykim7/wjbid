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
 * 리뷰 지적 (CR-174, BIZ-145). 자리는 절과 블록이고 자리마다 그 블록 글 그대로의 인용을 갖는다.
 */
@Entity
@Table(name = "proposal_review_findings",
        indexes = @Index(name = "idx_proposal_review_findings_review", columnList = "review_id, order_no"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class ProposalReviewFinding extends BaseEntity {

    @Column(name = "review_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID reviewId;

    @Column(name = "order_no", nullable = false)
    private int orderNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "finding_type", nullable = false, length = 20)
    private ReviewFindingType findingType;

    @Column(name = "critical", nullable = false)
    private boolean critical;

    /** [{sectionId, blockId, quote}] */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "locations_json", nullable = false, columnDefinition = "JSON")
    private List<Map<String, Object>> locationsJson;

    @Column(name = "problem", nullable = false, length = 2000)
    private String problem;

    @Column(name = "fix_direction", nullable = false, length = 2000)
    private String fixDirection;

    @Column(name = "basis", length = 1000)
    private String basis;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReviewFindingStatus status;

    @Column(name = "decline_reason", length = 1000)
    private String declineReason;

    @Column(name = "decided_by", columnDefinition = "BINARY(16)")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    public boolean isOpen() {
        return status == ReviewFindingStatus.OPEN;
    }

    public void apply(UUID adminId, LocalDateTime now) {
        this.status = ReviewFindingStatus.APPLIED;
        this.decidedBy = adminId;
        this.decidedAt = now;
    }

    public void decline(String reason, UUID adminId, LocalDateTime now) {
        this.status = ReviewFindingStatus.DECLINED;
        this.declineReason = reason;
        this.decidedBy = adminId;
        this.decidedAt = now;
    }

    public List<UUID> sectionIds() {
        return locationsJson.stream().map(l -> UUID.fromString(String.valueOf(l.get("sectionId")))).distinct().toList();
    }
}
