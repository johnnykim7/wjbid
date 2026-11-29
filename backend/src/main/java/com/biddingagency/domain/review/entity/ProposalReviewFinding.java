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
 * CR-212: 검토관 한쪽이 낸 지적이고, 처리 상태는 들어 있는 판정할 지적에 있다.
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
    @Column(name = "reviewer", nullable = false, length = 10)
    @Builder.Default
    private ReviewerSide reviewer = ReviewerSide.CLAUDE;

    /** 들어 있는 판정할 지적 (CR-212). 대조 전에는 NULL 이다 */
    @Column(name = "issue_id", columnDefinition = "BINARY(16)")
    private UUID issueId;

    /** 판정관이 고칠 것으로 선택함 (CR-212, BIZ-146) */
    @Column(name = "selected", nullable = false)
    @Builder.Default
    private boolean selected = false;

    public void assignTo(UUID issueId) {
        this.issueId = issueId;
    }

    public void select(boolean selected) {
        this.selected = selected;
    }

    public List<UUID> sectionIds() {
        return locationsJson.stream().map(l -> UUID.fromString(String.valueOf(l.get("sectionId")))).distinct().toList();
    }
}
