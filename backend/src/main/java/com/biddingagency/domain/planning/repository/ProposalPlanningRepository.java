package com.biddingagency.domain.planning.repository;

import com.biddingagency.domain.planning.entity.PlanningStatus;
import com.biddingagency.domain.planning.entity.ProposalPlanning;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProposalPlanningRepository extends JpaRepository<ProposalPlanning, UUID> {

    /** 지금 회차: 가장 늦게 시작한 회차 */
    Optional<ProposalPlanning> findFirstByBidRequestIdOrderByStartedAtDesc(UUID bidRequestId);

    List<ProposalPlanning> findByStatus(PlanningStatus status);
}
