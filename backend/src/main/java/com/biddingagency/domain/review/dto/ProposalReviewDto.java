package com.biddingagency.domain.review.dto;

import com.biddingagency.domain.analysis.dto.BidAnalysisDto.Person;
import com.biddingagency.domain.review.entity.ReviewFindingStatus;
import com.biddingagency.domain.review.entity.ReviewFindingType;
import com.biddingagency.domain.review.entity.ReviewStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** 전체 리뷰 응답 (CR-174, BID-DOC-012) */
public final class ProposalReviewDto {

    private ProposalReviewDto() {
    }

    public record Overview(Review review, boolean startable, String notStartableReason, Summary summary,
                           List<Finding> findings) {
    }

    public record Review(UUID reviewId, ReviewStatus status, String evaluationMethod, Person startedBy,
                         LocalDateTime startedAt, LocalDateTime finishedAt, String failureReason, int findingCount) {
    }

    /** critical 은 상태와 상관없이 치명 지적 수, stale 은 처리 전 지적 가운데 지남 수 */
    public record Summary(long critical, long open, long applied, long declined, long stale) {
    }

    public record Finding(UUID findingId, int rank, ReviewFindingType type, boolean critical, List<Location> locations,
                          String problem, String fixDirection, String basis, ReviewFindingStatus status, boolean stale,
                          String declineReason, Person decidedBy, LocalDateTime decidedAt) {
    }

    /** sectionOrder 는 그 건 문서 순서, 절 순서로 센 절의 차례다. 반영이 절을 다시 쓰는 차례와 같다(BIZ-146) */
    public record Location(String documentType, UUID documentId, UUID sectionId, String sectionLabel,
                           String sectionTitle, Integer sectionOrder, UUID blockId, String quote) {
    }

    public record Rejection(UUID findingId, String reason) {
    }

    public record RewriteSection(String documentType, UUID sectionId, String title) {
    }

    public record ApplyResult(List<RewriteSection> sections) {
    }

    public record DeclineRequest(String reason) {
    }

    public record ApplyRequest(List<UUID> findingIds) {
    }
}
