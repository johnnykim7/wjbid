package com.biddingagency.domain.review;

import com.biddingagency.domain.review.dto.ProposalReviewDto.Rejection;
import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * 전체 리뷰 요청을 받지 못할 때 (CR-174).
 * 화면은 code 로 갈라 안내하고, 시작이 막히면 reason, 반영이 막히면 rejected 가 그 사유다.
 */
@Getter
public class ProposalReviewException extends RuntimeException {

    /** 리뷰 회차 시작을 막는 사유 (BIZ-147) */
    public enum StartBlocker {
        REVIEW_NOT_IN_REVIEW,
        REVIEW_NO_SECTION,
        REVIEW_SECTION_DRAFTING,
        REVIEW_RUNNING,
        /** BIZ-162: 입찰 건이 쓸 분석이 끝난 공고문이 없다 */
        REVIEW_NOTICE_NOT_READY
    }

    /** 반영을 막는 사유 (BIZ-146) */
    public enum ApplyBlocker {
        STALE,
        NOT_OPEN,
        SECTION_LOCKED,
        SECTION_DRAFTING,
        REVIEW_RUNNING,
        NOT_IN_REVIEW,
        /** BIZ-162: 입찰 건이 쓸 분석이 끝난 공고문이 없다 */
        NOTICE_NOT_READY
    }

    private final HttpStatus status;
    private final String code;
    private final StartBlocker reason;
    /** CR-220: 이어 하기를 막는 사유. 시작 조건 사유이거나 RESUME_ 로 시작하는 이어 하기 사유다 */
    private final String resumeBlocker;
    private final List<Rejection> rejected;

    private ProposalReviewException(HttpStatus status, String code, StartBlocker reason, List<Rejection> rejected,
                                    String message) {
        this(status, code, reason, null, rejected, message);
    }

    private ProposalReviewException(HttpStatus status, String code, StartBlocker reason, String resumeBlocker,
                                    List<Rejection> rejected, String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.reason = reason;
        this.resumeBlocker = resumeBlocker;
        this.rejected = rejected;
    }

    public static ProposalReviewException notResumable(String blocker) {
        return new ProposalReviewException(HttpStatus.CONFLICT, "REVIEW_NOT_RESUMABLE", null, blocker, null,
                "지금은 전체 리뷰를 이어 할 수 없습니다");
    }

    public static ProposalReviewException notStartable(StartBlocker reason) {
        return new ProposalReviewException(HttpStatus.CONFLICT, "REVIEW_NOT_STARTABLE", reason, null,
                "지금은 전체 리뷰를 시작할 수 없습니다");
    }

    public static ProposalReviewException notApplicable(List<Rejection> rejected) {
        return new ProposalReviewException(HttpStatus.CONFLICT, "REVIEW_NOT_APPLICABLE", null, rejected,
                "선택한 지적을 반영할 수 없습니다");
    }

    public static ProposalReviewException notOpen() {
        return new ProposalReviewException(HttpStatus.CONFLICT, "REVIEW_FINDING_NOT_OPEN", null, null,
                "처리 전 지적이 아닙니다");
    }
}
