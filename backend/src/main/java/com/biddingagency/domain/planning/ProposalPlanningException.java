package com.biddingagency.domain.planning;

import com.biddingagency.domain.planning.dto.ProposalPlanningDto.ConfirmBlocker;
import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * 목차와 절 기획 요청을 받지 못할 때 (CR-172).
 * 화면은 code 로 갈라 안내하고, 다시 기획이 막히면 reason, 목차 확정이 막히면 confirmBlockers 가 그 사유다.
 */
@Getter
public class ProposalPlanningException extends RuntimeException {

    /** 다시 기획이 막힌 사유 (BIZ-130) */
    public enum Reason {
        NOT_GENERATING,
        RUNNING,
        CONFIRMED,
        /** BIZ-162: 입찰 건이 쓸 분석이 끝난 공고문이 없다 */
        NOTICE_NOT_READY
    }

    /** 목차 확정을 막는 사유 (BIZ-129) */
    public enum BlockerReason {
        NOT_GENERATING,
        NOT_WAITING,
        DOCUMENT_EMPTY,
        REQ_UNASSIGNED,
        HOT_BUTTON_UNASSIGNED,
        OUTLINE_MISSING,
        PLAN_MISSING,
        /** BIZ-162: 입찰 건이 쓸 분석이 끝난 공고문이 없다 */
        NOTICE_NOT_READY
    }

    private final HttpStatus status;
    private final String code;
    private final Reason reason;
    private final List<ConfirmBlocker> confirmBlockers;

    private ProposalPlanningException(HttpStatus status, String code, Reason reason, List<ConfirmBlocker> confirmBlockers,
                                      String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.reason = reason;
        this.confirmBlockers = confirmBlockers;
    }

    public static ProposalPlanningException notAllowed(Reason reason) {
        return new ProposalPlanningException(HttpStatus.CONFLICT, "PROPOSAL_PLANNING_NOT_ALLOWED", reason, null,
                "지금은 다시 기획할 수 없습니다");
    }

    public static ProposalPlanningException notConfirmable(List<ConfirmBlocker> blockers) {
        return new ProposalPlanningException(HttpStatus.CONFLICT, "PROPOSAL_PLANNING_NOT_CONFIRMABLE", null, blockers,
                "목차를 확정할 수 없습니다");
    }
}
