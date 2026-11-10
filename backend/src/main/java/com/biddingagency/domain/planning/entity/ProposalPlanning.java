package com.biddingagency.domain.planning.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 입찰 건의 목차와 절 기획 회차 (CR-172, BID-DOC-011, BIZ-125).
 *
 * 입찰 건 하나에 회차 여러 줄이고 지금 회차는 started_at 이 가장 늦은 회차다.
 * 목차 전략표와 섹션 기획서는 절에 저장된다. 회차는 기획의 진행과 목차 확정만 남긴다.
 */
@Entity
@Table(name = "proposal_plannings",
        indexes = @Index(name = "idx_proposal_plannings_bid_request", columnList = "bid_request_id, started_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class ProposalPlanning extends BaseEntity {

    @Column(name = "bid_request_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID bidRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PlanningStatus status;

    @Column(name = "instruction", length = 2000)
    private String instruction;

    @Column(name = "started_by", columnDefinition = "BINARY(16)")
    private UUID startedBy;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "confirmed_by", columnDefinition = "BINARY(16)")
    private UUID confirmedBy;

    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    @Column(name = "confirm_note", length = 1000)
    private String confirmNote;

    public boolean isRunning() {
        return status == PlanningStatus.RUNNING;
    }

    public boolean isWaiting() {
        return status == PlanningStatus.WAITING;
    }

    public boolean isConfirmed() {
        return status == PlanningStatus.CONFIRMED;
    }

    public void markWaiting(LocalDateTime now) {
        this.status = PlanningStatus.WAITING;
        this.finishedAt = now;
        this.failureReason = null;
    }

    public void markFailed(String reason, LocalDateTime now) {
        this.status = PlanningStatus.FAILED;
        this.failureReason = reason == null ? null : reason.length() > 500 ? reason.substring(0, 500) : reason;
        this.finishedAt = now;
    }

    public void confirm(UUID confirmedBy, String note, LocalDateTime now) {
        this.status = PlanningStatus.CONFIRMED;
        this.confirmedBy = confirmedBy;
        this.confirmNote = note;
        this.confirmedAt = now;
    }
}
