package com.biddingagency.domain.admin.repository;

import com.biddingagency.domain.admin.entity.AdminGrade;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface AdminGradeRepository extends JpaRepository<AdminGrade, UUID> {

    Optional<AdminGrade> findByName(String name);

    // 지우기 전에 잡아, 그 사이에 이 등급을 붙인 관리자를 세는 데서 놓치지 않는다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from AdminGrade g where g.id = :id")
    Optional<AdminGrade> findByIdForUpdate(@Param("id") UUID id);

    /** 수퍼관리자 수를 세기 전에 이 행을 잡아, 동시에 서로를 내리는 두 요청이 한 줄로 서게 한다 (BIZ-156) */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from AdminGrade g where g.superAdmin = true")
    Optional<AdminGrade> findSuperGradeForUpdate();
}
