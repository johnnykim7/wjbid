package com.biddingagency.domain.review.repository;

import com.biddingagency.domain.review.entity.ProposalReviewFinding;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProposalReviewFindingRepository extends JpaRepository<ProposalReviewFinding, UUID> {

    List<ProposalReviewFinding> findByReviewIdOrderByOrderNoAsc(UUID reviewId);

    int countByReviewId(UUID reviewId);
}
