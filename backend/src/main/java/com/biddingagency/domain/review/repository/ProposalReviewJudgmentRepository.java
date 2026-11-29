package com.biddingagency.domain.review.repository;

import com.biddingagency.domain.review.entity.ProposalReviewJudgment;
import com.biddingagency.domain.review.entity.ReviewJudge;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProposalReviewJudgmentRepository extends JpaRepository<ProposalReviewJudgment, UUID> {

    List<ProposalReviewJudgment> findByIssueIdIn(Collection<UUID> issueIds);

    Optional<ProposalReviewJudgment> findByIssueIdAndJudgeAndRoundNo(UUID issueId, ReviewJudge judge, int roundNo);
}
