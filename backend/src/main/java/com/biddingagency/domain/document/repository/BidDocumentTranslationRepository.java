package com.biddingagency.domain.document.repository;

import com.biddingagency.domain.document.entity.BidDocumentTranslation;
import com.biddingagency.domain.document.entity.TranslationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BidDocumentTranslationRepository extends JpaRepository<BidDocumentTranslation, UUID> {

    Optional<BidDocumentTranslation> findByDocumentIdAndVersionNo(UUID documentId, int versionNo);

    /** 번역 실패인 판을 두 관리자가 동시에 다시 번역해도 실행은 한 번만 넣는다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM BidDocumentTranslation t WHERE t.documentId = :documentId AND t.versionNo = :versionNo")
    Optional<BidDocumentTranslation> findForUpdate(@Param("documentId") UUID documentId,
                                                   @Param("versionNo") int versionNo);

    Optional<BidDocumentTranslation> findFirstByDocumentIdAndVersionNoLessThanAndStatusOrderByVersionNoDesc(
            UUID documentId, int versionNo, TranslationStatus status);

    List<BidDocumentTranslation> findByStatus(TranslationStatus status);
}
