package com.biddingagency.domain.member.repository;

import com.biddingagency.domain.member.entity.BusinessReadStatus;
import com.biddingagency.domain.member.entity.BusinessRegistrationCheck;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 사업자등록증 확인 기록 저장소 (CR-228).
 * 가입, 읽기 마침, 관리자 처리가 같은 줄을 바꾸므로 바꾸는 쪽은 줄을 잡고 읽는다. 회원 줄도 잡을 때는 언제나 이 줄이 먼저다.
 */
public interface BusinessRegistrationCheckRepository extends JpaRepository<BusinessRegistrationCheck, UUID> {

    Optional<BusinessRegistrationCheck> findByTokenHash(String tokenHash);

    Optional<BusinessRegistrationCheck> findByMemberId(UUID memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from BusinessRegistrationCheck c where c.tokenHash = :tokenHash")
    Optional<BusinessRegistrationCheck> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from BusinessRegistrationCheck c where c.id = :id")
    Optional<BusinessRegistrationCheck> findByIdForUpdate(@Param("id") UUID id);

    long countByEmailAndCreatedAtGreaterThanEqual(String email, LocalDateTime since);

    @Query("select c.id from BusinessRegistrationCheck c where c.readStatus = :status and c.createdAt < :before")
    List<UUID> findIdsByReadStatusBefore(@Param("status") BusinessReadStatus status, @Param("before") LocalDateTime before);

    // 줄을 잡기 전에 번호만 본다. 줄을 먼저 읽어 두면 잡은 뒤에도 앞서 읽은 값이 남는다
    @Query("select c.id from BusinessRegistrationCheck c where c.memberId = :memberId")
    Optional<UUID> findIdByMemberId(@Param("memberId") UUID memberId);

    @Query("select c.id from BusinessRegistrationCheck c"
            + " where c.memberId is null and c.decision is null and c.createdAt < :before")
    List<UUID> findUnusedIdsBefore(@Param("before") LocalDateTime before);
}
