package com.biddingagency.domain.bid.repository;

import com.biddingagency.domain.bid.entity.BidFormInput;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BidFormInputRepository extends JpaRepository<BidFormInput, UUID> {

    List<BidFormInput> findByBidRequestId(UUID bidRequestId);
}
