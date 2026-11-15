package com.biddingagency.domain.collection.repository;

import com.biddingagency.domain.collection.entity.CollectorRun;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CollectorRunRepository extends JpaRepository<CollectorRun, UUID> {

    Page<CollectorRun> findAllByOrderByStartedAtDesc(Pageable pageable);

    /** 검색어에 수집 이름이 든 회차 중 끝까지 성공한 마지막 회차 (BIZ-150 한국 수행 찾기 창) */
    Optional<CollectorRun> findFirstByKeywordContainingAndSuccessTrueOrderByStartedAtDesc(String keyword);
}
