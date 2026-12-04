package com.biddingagency.domain.review.dto;

import com.biddingagency.domain.analysis.dto.BidAnalysisDto.Person;
import com.biddingagency.domain.review.entity.JudgeVerdict;
import com.biddingagency.domain.review.entity.ReviewFindingStatus;
import com.biddingagency.domain.review.entity.ReviewFindingType;
import com.biddingagency.domain.review.entity.ReviewIssueKind;
import com.biddingagency.domain.review.entity.ReviewJudge;
import com.biddingagency.domain.review.entity.ReviewPhase;
import com.biddingagency.domain.review.entity.ReviewRunFailure;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewRunStatus;
import com.biddingagency.domain.review.entity.ReviewStatus;
import com.biddingagency.domain.review.entity.ReviewVerdict;
import com.biddingagency.domain.review.entity.ReviewVerdictSource;
import com.biddingagency.domain.review.entity.ReviewerSide;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 전체 리뷰 응답 (CR-174, CR-212, BID-DOC-012) */
public final class ProposalReviewDto {

    private ProposalReviewDto() {
    }

    /** resumable 과 notResumableReason 은 실패한 단계부터 이어 하기(CR-220)다 */
    public record Overview(Review review, boolean startable, String notStartableReason, boolean resumable,
                           String notResumableReason, Summary summary, List<Issue> issues) {
    }

    /** legacy 는 CR-212 전 회차다. 그 회차는 단계와 실행 줄이 없다 */
    public record Review(UUID reviewId, ReviewStatus status, ReviewPhase phase, boolean legacy, String evaluationMethod,
                         Person startedBy, LocalDateTime startedAt, LocalDateTime finishedAt, String failureReason,
                         int findingCount, List<Run> runs, Person resumedBy, LocalDateTime resumedAt) {
    }

    public record Run(ReviewRunRole role, int roundNo, int seqNo, ReviewRunStatus status, LocalDateTime startedAt,
                      LocalDateTime finishedAt, ReviewRunFailure failureCode, String failureReason,
                      LocalDateTime resetsAt) {
    }

    /**
     * 판정할 지적 단위다. critical 은 판정이 문제 아님이 아닌 것 가운데 치명, open 은 처리 전 가운데 판정이 문제 아님이 아닌 것,
     * stale 은 open 가운데 지남이다
     */
    public record Summary(long valid, long critical, long needsDecision, long notValid, long open, long applied,
                          long declined, long stale) {

        public static final Summary EMPTY = new Summary(0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** foundBy 는 BOTH, CLAUDE, GPT. type 과 critical 은 판정한 값이고 판정 전이면 들어 있는 리뷰 지적에서 정한다 */
    public record Issue(UUID issueId, int rank, ReviewIssueKind kind, ReviewVerdict verdict,
                        ReviewVerdictSource verdictSource, String foundBy, ReviewFindingType type, boolean critical,
                        ReviewFindingStatus status, boolean stale, String declineReason, Person decidedBy,
                        LocalDateTime decidedAt, String arbiterReason, List<Criterion> criteria,
                        List<Finding> findings, List<Judgment> judgments) {
    }

    public record Finding(UUID findingId, ReviewerSide reviewer, ReviewFindingType type, boolean critical,
                          List<Location> locations, String problem, String fixDirection, String basis,
                          boolean selected) {
    }

    public record Judgment(ReviewJudge judge, int roundNo, JudgeVerdict verdict, String reason,
                           List<Map<String, Object>> quotes, Boolean willChange, Boolean changed) {
    }

    public record Criterion(int no, Boolean passed, String note) {
    }

    /** sectionOrder 는 그 건 문서 순서, 절 순서로 센 절의 차례다. 반영이 절을 다시 쓰는 차례와 같다(BIZ-146) */
    public record Location(String documentType, UUID documentId, UUID sectionId, String sectionLabel,
                           String sectionTitle, Integer sectionOrder, UUID blockId, String quote) {
    }

    public record Rejection(UUID issueId, String reason) {
    }

    public record RewriteSection(String documentType, UUID sectionId, String title) {
    }

    public record ApplyResult(List<RewriteSection> sections) {
    }

    public record DeclineRequest(String reason) {
    }

    public record ApplyRequest(List<UUID> issueIds) {
    }
}
