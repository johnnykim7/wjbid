package com.biddingagency.domain.sharedfile.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** 모으기를 끝내지 못한 나눠 올리기. 조각 파일은 SharedFilePartStore 가 이 id 의 폴더에 둔다 (CR-206, BIZ-154) */
@Entity
@Table(name = "shared_file_uploads")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class SharedFileUpload extends BaseEntity {

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "secret", nullable = false)
    private boolean secret;

    @Column(name = "part_bytes", nullable = false)
    private int partBytes;

    @Column(name = "part_count", nullable = false)
    private int partCount;

    @Column(name = "uploaded_by_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID uploadedById;

    @Column(name = "uploaded_by_email", nullable = false)
    private String uploadedByEmail;

    /** 마지막 조각만 나머지 크기다. */
    public long expectedPartBytes(int index) {
        if (index < partCount - 1) {
            return partBytes;
        }
        return sizeBytes - (long) partBytes * (partCount - 1);
    }
}
