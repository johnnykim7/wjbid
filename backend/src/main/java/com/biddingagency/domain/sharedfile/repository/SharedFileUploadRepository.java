package com.biddingagency.domain.sharedfile.repository;

import com.biddingagency.domain.sharedfile.entity.SharedFileUpload;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SharedFileUploadRepository extends JpaRepository<SharedFileUpload, UUID> {

    Optional<SharedFileUpload> findByIdAndUploadedById(UUID id, UUID uploadedById);

    List<SharedFileUpload> findAllByCreatedAtBefore(LocalDateTime cutoff);

    // 모으기와 그만두기가 겹쳐도 행을 지운 한 쪽만 이어 가도록 지운 행 수로 가린다 (BIZ-154)
    @Transactional
    @Modifying
    @Query("delete from SharedFileUpload u where u.id = :id and u.uploadedById = :uploaderId")
    int deleteOwned(@Param("id") UUID id, @Param("uploaderId") UUID uploaderId);
}
