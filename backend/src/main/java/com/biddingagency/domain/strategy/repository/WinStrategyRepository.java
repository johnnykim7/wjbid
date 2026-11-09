package com.biddingagency.domain.strategy.repository;

import com.biddingagency.domain.strategy.entity.WinStrategy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WinStrategyRepository extends JpaRepository<WinStrategy, UUID> {

    /** 지금 전략: 가장 늦게 시작한 회차 */
    Optional<WinStrategy> findFirstByBidRequestIdOrderByStartedAtDesc(UUID bidRequestId);
}
