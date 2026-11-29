package com.biddingagency.domain.review.repository;

import com.biddingagency.domain.review.entity.ProposalReviewRun;
import com.biddingagency.domain.review.entity.ReviewRunRole;
import com.biddingagency.domain.review.entity.ReviewRunStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProposalReviewRunRepository extends JpaRepository<ProposalReviewRun, UUID> {

    List<ProposalReviewRun> findByReviewIdOrderBySeqNoAsc(UUID reviewId);

    Optional<ProposalReviewRun> findByReviewIdAndRoleAndRoundNo(UUID reviewId, ReviewRunRole role, int roundNo);

    List<ProposalReviewRun> findByStatus(ReviewRunStatus status);

    int countByReviewId(UUID reviewId);
}
