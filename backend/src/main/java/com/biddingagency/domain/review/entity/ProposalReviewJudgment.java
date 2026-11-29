package com.biddingagency.domain.review.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 심사위원 판정 (CR-212, BIZ-165). 같은 심사위원, 차수, 지적은 한 줄이고 다시 저장하면 그 줄을 고친다.
 * 판정 없음은 줄이 없는 것이다.
 */
@Entity
@Table(name = "proposal_review_judgments",
        uniqueConstraints = @UniqueConstraint(name = "uk_proposal_review_judgments", columnNames = {"issue_id", "judge", "round_no"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class ProposalReviewJudgment extends BaseEntity {

    @Column(name = "issue_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID issueId;

    @Column(name = "run_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID runId;

    @Enumerated(EnumType.STRING)
    @Column(name = "judge", nullable = false, length = 5)
    private ReviewJudge judge;

    @Column(name = "round_no", nullable = false)
    private int roundNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "verdict", length = 20)
    private JudgeVerdict verdict;

    @Column(name = "reason", nullable = false, length = 4000)
    private String reason;

    /** 근거 인용 [{sectionId, blockId, quote}] */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "quotes_json", columnDefinition = "JSON")
    private List<Map<String, Object>> quotesJson;

    @Column(name = "will_change")
    private Boolean willChange;

    @Column(name = "changed")
    private Boolean changed;

    public void rewrite(UUID runId, JudgeVerdict verdict, String reason, List<Map<String, Object>> quotes,
                        Boolean willChange, Boolean changed) {
        this.runId = runId;
        this.verdict = verdict;
        this.reason = reason;
        this.quotesJson = quotes;
        this.willChange = willChange;
        this.changed = changed;
    }
}
