package com.biddingagency.domain.strategy.dto;

import com.biddingagency.domain.analysis.dto.BidAnalysisDto.Person;
import com.biddingagency.domain.analysis.entity.BidDecision;
import com.biddingagency.domain.strategy.WinStrategyException.ApproveBlocker;
import com.biddingagency.domain.strategy.WinStrategyException.Reason;
import com.biddingagency.domain.strategy.entity.ConfirmationResult;
import com.biddingagency.domain.strategy.entity.EvaluationMethod;
import com.biddingagency.domain.strategy.entity.MethodChoice;
import com.biddingagency.domain.strategy.entity.WinStrategyStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 수주 전략 관리자 응답 (CR-171, T3-2) */
public final class WinStrategyDto {

    private WinStrategyDto() {
    }

    /** strategy 는 회차가 없으면 비어 있다 */
    public record Overview(Strategy strategy, boolean canStart, List<Reason> startBlockers,
                           boolean approvable, List<ApproveBlocker> approveBlockers) {
    }

    public record Strategy(
            UUID strategyId,
            WinStrategyStatus status,
            LocalDateTime startedAt,
            LocalDateTime finishedAt,
            String failureReason,
            boolean supplement,
            String instruction,
            BidDecision inputDecision,
            LocalDateTime inputDecidedAt,
            List<String> goConditions,
            Object evaluation,
            EvaluationMethod evaluationMethod,
            MethodChoice methodChoice,
            String methodChoiceReason,
            Person methodChosenBy,
            LocalDateTime methodChosenAt,
            EvaluationMethod effectiveMethod,
            Object strategy,
            List<Map<String, Object>> questions,
            Person approvedBy,
            LocalDateTime approvedAt,
            String approvalNote,
            Person startedBy,
            List<Confirmation> confirmations,
            int unappliedConfirmations
    ) {
    }

    /** 고객 확인 (CR-171 후속, BIZ-124). 회차의 입력 결정에 묶인 기록 */
    public record Confirmation(String condition, ConfirmationResult result, String note, Person confirmedBy,
                               LocalDateTime confirmedAt) {
    }
}
