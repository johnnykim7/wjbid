package com.biddingagency.domain.review.repository;

import com.biddingagency.domain.review.entity.FinalFileCheck;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface FinalFileCheckRepository extends JpaRepository<FinalFileCheck, UUID> {

    Optional<FinalFileCheck> findFirstByBidRequestIdOrderByCheckedAtDesc(UUID bidRequestId);
}
