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
 * 판정할 지적 (CR-212, BIZ-145, BIZ-146, BIZ-165). 서버 대조가 두 검토관의 리뷰 지적을 자리로 묶은 것이고
 * 관리자가 보는 지적이자 반영과 받지 않음의 단위다. 지남은 저장하지 않고 조회 때 들어 있는 리뷰 지적의 자리로 센다.
 */
@Entity
@Table(name = "proposal_review_issues",
        indexes = @Index(name = "idx_proposal_review_issues_review", columnList = "review_id, order_no"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class ProposalReviewIssue extends BaseEntity {

    @Column(name = "review_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID reviewId;

    @Column(name = "order_no", nullable = false)
    private int orderNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private ReviewIssueKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "verdict", length = 20)
    private ReviewVerdict verdict;

    @Enumerated(EnumType.STRING)
    @Column(name = "verdict_source", length = 20)
    private ReviewVerdictSource verdictSource;

    @Enumerated(EnumType.STRING)
    @Column(name = "finding_type", length = 20)
    private ReviewFindingType findingType;

    @Column(name = "critical")
    private Boolean critical;

    @Column(name = "arbiter_reason", length = 2000)
    private String arbiterReason;

    /** 여섯 기준 [{no, passed, note}] */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "criteria_json", columnDefinition = "JSON")
    private List<Map<String, Object>> criteriaJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private ReviewFindingStatus status = ReviewFindingStatus.OPEN;

    @Column(name = "decline_reason", length = 1000)
    private String declineReason;

    @Column(name = "decided_by", columnDefinition = "BINARY(16)")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    public boolean isOpen() {
        return status == ReviewFindingStatus.OPEN;
    }

    /** 두 검토관 일치, 치명 일치, 한쪽만, 판단이 다름은 심사한다 */
    public boolean isJudged() {
        return kind != ReviewIssueKind.AGREED && kind != ReviewIssueKind.LEGACY;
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

    /** 판정관 판정. 같은 지적을 다시 저장하면 마지막 판정이 남는다 */
    public void arbitrate(ReviewVerdict verdict, ReviewFindingType type, Boolean critical, String reason,
                          List<Map<String, Object>> criteria) {
        this.verdict = verdict;
        this.verdictSource = ReviewVerdictSource.ARBITER;
        this.findingType = type;
        this.critical = critical;
        this.arbiterReason = reason;
        this.criteriaJson = criteria;
    }

    /** CR-220: 다시 부를 판정관이 남긴 판정을 지운다 */
    public void clearArbitration() {
        this.verdict = null;
        this.verdictSource = null;
        this.findingType = null;
        this.critical = null;
        this.arbiterReason = null;
        this.criteriaJson = null;
    }

    /** 판정관을 거치지 않은 판단 필요. 유형과 치명은 들어 있는 지적에서 정한다(BIZ-165) */
    public void needsDecision(ReviewVerdictSource source, ReviewFindingType type, boolean critical) {
        this.verdict = ReviewVerdict.NEEDS_DECISION;
        this.verdictSource = source;
        this.findingType = type;
        this.critical = critical;
    }
}
