package com.biddingagency.domain.review.repository;

import com.biddingagency.domain.review.entity.ProposalReview;
import com.biddingagency.domain.review.entity.ReviewStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProposalReviewRepository extends JpaRepository<ProposalReview, UUID> {

    /** 지금 회차: 가장 늦게 시작한 회차 */
    Optional<ProposalReview> findFirstByBidRequestIdOrderByStartedAtDesc(UUID bidRequestId);

    List<ProposalReview> findByStatus(ReviewStatus status);
}
