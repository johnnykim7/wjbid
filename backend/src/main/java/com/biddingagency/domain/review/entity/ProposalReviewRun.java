package com.biddingagency.domain.review.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 리뷰 회차에서 부른 AI 실행 하나 (CR-212, BIZ-147). 부를 때 줄을 만들고 건너뛴 실행은 줄이 없다.
 * saved_at 은 그 실행이 저장 도구로 결과를 남긴 첫 시각이고, 워크플로우가 끝났는데 비어 있으면 실패다.
 */
@Entity
@Table(name = "proposal_review_runs",
        uniqueConstraints = @UniqueConstraint(name = "uk_proposal_review_runs", columnNames = {"review_id", "role", "round_no"}),
        indexes = @Index(name = "idx_proposal_review_runs_review", columnList = "review_id, seq_no"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class ProposalReviewRun extends BaseEntity {

    static final int REASON_MAX = 500;

    @Column(name = "review_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID reviewId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private ReviewRunRole role;

    @Column(name = "round_no", nullable = false)
    private int roundNo;

    @Column(name = "seq_no", nullable = false)
    private int seqNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReviewRunStatus status;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "saved_at")
    private LocalDateTime savedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_code", length = 30)
    private ReviewRunFailure failureCode;

    @Column(name = "failure_reason", length = REASON_MAX)
    private String failureReason;

    @Column(name = "workflow_run_id", length = 64)
    private String workflowRunId;

    /** CR-220: 구독 한도로 실패했을 때 한도가 풀리는 시각(서버 시간대) */
    @Column(name = "resets_at")
    private LocalDateTime resetsAt;

    public boolean isRunning() {
        return status == ReviewRunStatus.RUNNING;
    }

    public boolean isDone() {
        return status == ReviewRunStatus.DONE;
    }

    public boolean isFailed() {
        return status == ReviewRunStatus.FAILED;
    }

    public String label() {
        return role.label(roundNo);
    }

    public void recordSaved(LocalDateTime now) {
        if (this.savedAt == null) {
            this.savedAt = now;
        }
    }

    public void recordWorkflowRun(String workflowRunId) {
        this.workflowRunId = workflowRunId;
    }

    public void markDone(LocalDateTime now) {
        this.status = ReviewRunStatus.DONE;
        this.finishedAt = now;
    }

    public void markFailed(ReviewRunFailure code, String reason, LocalDateTime now) {
        markFailed(code, reason, null, now);
    }

    public void markFailed(ReviewRunFailure code, String reason, LocalDateTime resetsAt, LocalDateTime now) {
        this.status = ReviewRunStatus.FAILED;
        this.failureCode = code;
        this.failureReason = reason == null ? null : reason.length() > REASON_MAX ? reason.substring(0, REASON_MAX) : reason;
        this.resetsAt = resetsAt;
        this.finishedAt = now;
    }

    /** BIZ-147 CR-220: 실패한 실행을 같은 줄로 다시 부른다. 순서(seq_no)는 그대로다 */
    public void reopen(LocalDateTime now) {
        this.status = ReviewRunStatus.RUNNING;
        this.startedAt = now;
        this.finishedAt = null;
        this.savedAt = null;
        this.failureCode = null;
        this.failureReason = null;
        this.workflowRunId = null;
        this.resetsAt = null;
    }
}
