package com.biddingagency.domain.sharedfile.repository;

import com.biddingagency.domain.sharedfile.entity.SharedFileLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SharedFileLogRepository extends JpaRepository<SharedFileLog, Long> {

    Page<SharedFileLog> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);

    @Query(value = "select l from SharedFileLog l where lower(l.fileName) like :pattern escape '!'"
            + " or lower(l.memberEmail) like :pattern escape '!' order by l.createdAt desc, l.id desc",
            countQuery = "select count(l) from SharedFileLog l where lower(l.fileName) like :pattern escape '!'"
                    + " or lower(l.memberEmail) like :pattern escape '!'")
    Page<SharedFileLog> search(@Param("pattern") String pattern, Pageable pageable);
}
