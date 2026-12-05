package com.biddingagency.domain.strategy;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * 수주 전략 요청을 받지 못할 때 (CR-171).
 * 화면은 code 로 갈라 안내하고, 시작이 막히면 reason, 승인이 막히면 approveBlockers 가 그 사유다.
 */
@Getter
public class WinStrategyException extends RuntimeException {

    /** 시작, 다시 쓰기, 보완, 평가 방식 선택, 고객 확인 기록이 막힌 사유 */
    public enum Reason {
        NOT_ANALYZING,
        NOT_GO,
        RUNNING,
        NOT_DONE,
        NOT_UNKNOWN,
        DECISION_CHANGED,
        ALREADY_APPROVED,
        /** BIZ-162: 입찰 건이 쓸 분석이 끝난 공고문이 없다 */
        NOTICE_NOT_READY
    }

    /** 승인을 막는 사유 (BIZ-119) */
    public enum ApproveBlocker {
        NOT_DONE,
        DECISION_CHANGED,
        METHOD_UNKNOWN,
        CONDITION_OPEN,
        ALREADY_APPROVED
    }

    private final HttpStatus status;
    private final String code;
    private final Reason reason;
    private final List<ApproveBlocker> approveBlockers;

    private WinStrategyException(HttpStatus status, String code, Reason reason, List<ApproveBlocker> approveBlockers,
                                 String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.reason = reason;
        this.approveBlockers = approveBlockers;
    }

    public static WinStrategyException notAllowed(Reason reason) {
        return new WinStrategyException(HttpStatus.CONFLICT, "WIN_STRATEGY_NOT_ALLOWED", reason, null,
                "지금은 할 수 없습니다");
    }

    public static WinStrategyException notApprovable(List<ApproveBlocker> blockers) {
        return new WinStrategyException(HttpStatus.CONFLICT, "WIN_STRATEGY_NOT_APPROVABLE", null, blockers,
                "지금은 승인할 수 없습니다");
    }

    public static WinStrategyException reasonRequired() {
        return new WinStrategyException(HttpStatus.BAD_REQUEST, "METHOD_REASON_REQUIRED", null, null,
                "사유를 기재하세요");
    }

    /** BIZ-124: 지금 회차의 결정 조건 목록에 글자 그대로 있는 조건만 고객 확인을 기록한다 */
    public static WinStrategyException conditionUnknown() {
        return new WinStrategyException(HttpStatus.BAD_REQUEST, "CONDITION_UNKNOWN", null, null,
                "이 회차의 결정 조건이 아닙니다");
    }

    public static WinStrategyException confirmationNoteRequired() {
        return new WinStrategyException(HttpStatus.BAD_REQUEST, "CONFIRMATION_NOTE_REQUIRED", null, null,
                "고객에게 확인한 내용을 적으세요");
    }

    /** CR-221: 고객 확인은 충족, 미충족 가운데 하나를 받아야 기록한다 */
    public static WinStrategyException confirmationResultRequired() {
        return new WinStrategyException(HttpStatus.BAD_REQUEST, "CONFIRMATION_RESULT_REQUIRED", null, null,
                "확인 결과를 선택하세요");
    }

    /** BIZ-120: 지금 결정에 연결된 승인 전략이 있어야 문서 작성 중으로 전환한다 */
    public static WinStrategyException required() {
        return new WinStrategyException(HttpStatus.CONFLICT, "WIN_STRATEGY_REQUIRED", null, null,
                "수주 전략을 승인해야 문서 작성으로 넘어갑니다");
    }
}
