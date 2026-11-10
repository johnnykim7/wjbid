package com.biddingagency.domain.inquiry.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * 1:1 문의에 고객이 붙인 파일 (CR-202, BID-SUPPORT-006).
 * 문의를 받을 때 한 번 저장하고 고치지 않는다. 올린 회원은 문의의 member_id 로 안다.
 */
@Entity
@Table(name = "inquiry_attachments",
        indexes = @Index(name = "idx_inquiry_attachments_inquiry", columnList = "inquiry_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class InquiryAttachment extends BaseEntity {

    @Column(name = "inquiry_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID inquiryId;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    @Column(name = "storage_path", nullable = false, length = 500)
    private String storagePath;
}
