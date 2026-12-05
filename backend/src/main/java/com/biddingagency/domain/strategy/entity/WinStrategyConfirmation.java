package com.biddingagency.domain.strategy.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 관리자가 결정 조건마다 고객에게 확인한 내용 (CR-171 후속, BIZ-124).
 *
 * 회차가 아니라 회차의 입력 결정(입찰 분석 회차와 결정 시각)에 묶어, 같은 결정으로 도는 다음 회차가 받게 한다.
 * 결정을 다시 저장하거나 다시 분석하면 묶음이 달라져 앞 기록은 쓰이지 않는다.
 */
@Entity
@Table(name = "win_strategy_confirmations",
        uniqueConstraints = @UniqueConstraint(name = "uk_win_strategy_confirmations",
                columnNames = {"bid_analysis_id", "input_decided_at", "condition_hash"}),
        indexes = @Index(name = "idx_win_strategy_confirmations_bid_request", columnList = "bid_request_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class WinStrategyConfirmation extends BaseEntity {

    @Column(name = "bid_request_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID bidRequestId;

    @Column(name = "bid_analysis_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID bidAnalysisId;

    @Column(name = "input_decided_at", nullable = false)
    private LocalDateTime inputDecidedAt;

    @Column(name = "condition_text", nullable = false, columnDefinition = "TEXT")
    private String conditionText;

    @Column(name = "condition_hash", nullable = false, length = 64, columnDefinition = "CHAR(64)")
    private String conditionHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false, length = 10)
    private ConfirmationResult result;

    @Column(name = "note", nullable = false, length = 1000)
    private String note;

    @Column(name = "confirmed_by", nullable = false, columnDefinition = "BINARY(16)")
    private UUID confirmedBy;

    @Column(name = "confirmed_at", nullable = false)
    private LocalDateTime confirmedAt;

    /** 같은 조건을 다시 기록하면 결과, 내용, 기록한 관리자, 시각을 바꾼다 */
    public void rewrite(ConfirmationResult result, String note, UUID confirmedBy, LocalDateTime confirmedAt) {
        this.result = result;
        this.note = note;
        this.confirmedBy = confirmedBy;
        this.confirmedAt = confirmedAt;
    }
}
