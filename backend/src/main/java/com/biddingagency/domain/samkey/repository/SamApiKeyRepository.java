package com.biddingagency.domain.samkey.repository;

import com.biddingagency.domain.samkey.entity.SamApiKey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SamApiKeyRepository extends JpaRepository<SamApiKey, UUID> {

    Optional<SamApiKey> findFirstByOrderByRegisteredAtDesc();
}
