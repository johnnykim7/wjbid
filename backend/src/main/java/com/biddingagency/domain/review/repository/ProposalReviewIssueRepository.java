package com.biddingagency.domain.review.repository;

import com.biddingagency.domain.review.entity.ProposalReviewIssue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProposalReviewIssueRepository extends JpaRepository<ProposalReviewIssue, UUID> {

    List<ProposalReviewIssue> findByReviewIdOrderByOrderNoAsc(UUID reviewId);
}
