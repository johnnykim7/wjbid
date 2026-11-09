package com.biddingagency.domain.strategy.entity;

import com.biddingagency.common.BaseEntity;
import com.biddingagency.domain.analysis.entity.BidDecision;
import jakarta.persistence.*;
import lombok.*;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 입찰 건의 수주 전략 회차 (CR-171, BID-DOC-010).
 *
 * 입찰 건 하나에 회차 여러 줄이고 지금 전략은 started_at 이 가장 늦은 회차다.
 * 시작할 때의 관리자 결정과 결정 시각을 남겨, 결정을 다시 저장하면 앞 승인이 쓰이지 않게 한다(BIZ-119, BIZ-120).
 */
@Entity
@Table(name = "win_strategies",
        indexes = @Index(name = "idx_win_strategies_bid_request", columnList = "bid_request_id, started_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class WinStrategy extends BaseEntity {

    @Column(name = "bid_request_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID bidRequestId;

    @Column(name = "bid_analysis_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID bidAnalysisId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WinStrategyStatus status;

    @Column(name = "workflow_run_id", length = 100)
    private String workflowRunId;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "started_by", columnDefinition = "BINARY(16)")
    private UUID startedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "input_decision", nullable = false, length = 20)
    private BidDecision inputDecision;

    @Column(name = "input_decided_at", nullable = false)
    private LocalDateTime inputDecidedAt;

    @Column(name = "input_conditions_json", columnDefinition = "TEXT")
    private String inputConditionsJson;

    @Column(name = "supplement", nullable = false)
    private boolean supplement;

    @Column(name = "instruction", length = 2000)
    private String instruction;

    @Column(name = "evaluation_json", columnDefinition = "LONGTEXT")
    private String evaluationJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "evaluation_method", length = 20)
    private EvaluationMethod evaluationMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "method_choice", length = 20)
    private MethodChoice methodChoice;

    @Column(name = "method_choice_reason", length = 1000)
    private String methodChoiceReason;

    @Column(name = "method_chosen_by", columnDefinition = "BINARY(16)")
    private UUID methodChosenBy;

    @Column(name = "method_chosen_at")
    private LocalDateTime methodChosenAt;

    @Column(name = "strategy_json", columnDefinition = "LONGTEXT")
    private String strategyJson;

    @Column(name = "questions_json", columnDefinition = "LONGTEXT")
    private String questionsJson;

    @Column(name = "approved_by", columnDefinition = "BINARY(16)")
    private UUID approvedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "approval_note", length = 2000)
    private String approvalNote;

    public boolean isRunning() {
        return status == WinStrategyStatus.RUNNING;
    }

    public boolean isDone() {
        return status == WinStrategyStatus.DONE;
    }

    public boolean isApproved() {
        return approvedAt != null;
    }

    /** 작성 중이 워크플로우 대기 한도를 넘었는지. 서버가 재기동해 결과를 받지 못한 회차를 가린다 */
    public boolean isStale(LocalDateTime now, Duration limit) {
        return isRunning() && startedAt.plus(limit).isBefore(now);
    }

    /** 전략서가 따르는 평가 방식. 관리자 선택이 있으면 그것, 없으면 서버 계산값이다. 판정 전이면 null */
    public EvaluationMethod effectiveMethod() {
        return methodChoice != null ? methodChoice.method() : evaluationMethod;
    }

    public void recordRun(String workflowRunId) {
        this.workflowRunId = workflowRunId;
    }

    public void saveEvaluation(String json, EvaluationMethod method) {
        this.evaluationJson = json;
        this.evaluationMethod = method;
    }

    public void saveQuestions(String json) {
        this.questionsJson = json;
    }

    public void markDone(String strategyJson, LocalDateTime now) {
        this.strategyJson = strategyJson;
        this.status = WinStrategyStatus.DONE;
        this.finishedAt = now;
        this.failureReason = null;
    }

    public void markFailed(String reason, LocalDateTime now) {
        this.status = WinStrategyStatus.FAILED;
        this.failureReason = reason;
        this.finishedAt = now;
    }

    public void chooseMethod(MethodChoice choice, String reason, UUID chosenBy, LocalDateTime now) {
        this.methodChoice = choice;
        this.methodChoiceReason = reason;
        this.methodChosenBy = chosenBy;
        this.methodChosenAt = now;
    }

    public void approve(UUID approvedBy, String note, LocalDateTime now) {
        this.approvedBy = approvedBy;
        this.approvalNote = note;
        this.approvedAt = now;
    }
}
