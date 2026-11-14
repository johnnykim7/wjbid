package com.biddingagency.domain.samkey.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * SAM 키 등록 한 건 (BIZ-143). 고치거나 지우지 않고 쌓으므로 updated_at 이 없다.
 * 키 전체 값이 기록에 섞이지 않도록 toString 을 만들지 않는다 (BIZ-142).
 */
@Entity
@Table(name = "sam_api_keys")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SamApiKey {

    @Id
    @UuidGenerator
    @Column(name = "id", columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "api_key", nullable = false, length = 100)
    private String apiKey;

    /** Asia/Seoul. 만료 예정일 계산의 기준 */
    @Column(name = "registered_at", nullable = false)
    private LocalDateTime registeredAt;

    /** 서버 설정 파일에서 옮긴 첫 행은 비어 있다 */
    @Column(name = "registered_by_id", columnDefinition = "BINARY(16)")
    private UUID registeredById;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public static SamApiKey register(String apiKey, UUID registeredById, LocalDateTime registeredAt) {
        SamApiKey key = new SamApiKey();
        key.apiKey = apiKey;
        key.registeredById = registeredById;
        key.registeredAt = registeredAt;
        key.createdAt = registeredAt;
        return key;
    }
}
