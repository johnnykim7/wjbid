package com.biddingagency.domain.strategy.repository;

import com.biddingagency.domain.strategy.entity.WinStrategyConfirmation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WinStrategyConfirmationRepository extends JpaRepository<WinStrategyConfirmation, UUID> {

    /** 한 결정에 묶인 고객 확인, 기록한 차례대로 */
    List<WinStrategyConfirmation> findByBidAnalysisIdAndInputDecidedAtOrderByConfirmedAtAsc(UUID bidAnalysisId,
                                                                                         LocalDateTime inputDecidedAt);

    Optional<WinStrategyConfirmation> findByBidAnalysisIdAndInputDecidedAtAndConditionHash(UUID bidAnalysisId,
                                                                                         LocalDateTime inputDecidedAt,
                                                                                         String conditionHash);
}
