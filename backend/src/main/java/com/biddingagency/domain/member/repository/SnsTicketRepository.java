package com.biddingagency.domain.member.repository;

import com.biddingagency.domain.member.entity.SnsTicket;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * SNS 표 저장소 (CR-146)
 */
public interface SnsTicketRepository extends JpaRepository<SnsTicket, UUID> {

    Optional<SnsTicket> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from SnsTicket t where t.tokenHash = :tokenHash")
    Optional<SnsTicket> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);
}
