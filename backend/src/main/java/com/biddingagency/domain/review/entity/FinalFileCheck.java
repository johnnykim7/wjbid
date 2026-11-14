package com.biddingagency.domain.review.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * 최종 파일 검사 기록 (CR-174, BIZ-148). 지금 결과는 checked_at 이 가장 늦은 줄이다.
 * input_hash 가 지금 입력 지문과 다르면 제출 검사가 FINAL_STALE 을 낸다.
 */
@Entity
@Table(name = "final_file_checks",
        indexes = @Index(name = "idx_final_file_checks_bid_request", columnList = "bid_request_id, checked_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class FinalFileCheck extends BaseEntity {

    @Column(name = "bid_request_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID bidRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FinalCheckStatus status;

    @Column(name = "checked_by", nullable = false, columnDefinition = "BINARY(16)")
    private UUID checkedBy;

    @Column(name = "checked_at", nullable = false)
    private LocalDateTime checkedAt;

    @Column(name = "input_hash", nullable = false, length = 64)
    private String inputHash;

    /** {files: [{fileKind, documentType, fileName, counts, hits}]} */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_json", columnDefinition = "JSON")
    private Map<String, Object> resultJson;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;
}
