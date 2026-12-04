package com.biddingagency.domain.document.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * 문서 판 하나의 관리자 검토용 한글 번역 (CR-215, BIZ-169). 판마다 한 줄이고 문서 PDF, Word 파일에 쓰지 않는다.
 * 번역 본문은 판 content_json 과 같은 짜임이며 번역 끝일 때만 있다.
 */
@Entity
@Table(name = "bid_document_translations",
        uniqueConstraints = @UniqueConstraint(name = "uk_bid_document_translations_doc_version",
                columnNames = {"document_id", "version_no"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BidDocumentTranslation extends BaseEntity {

    static final int REASON_MAX = 500;

    @Column(name = "document_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID documentId;

    @Column(name = "version_no", nullable = false)
    private int versionNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TranslationStatus status;

    @Column(name = "chunk_total", nullable = false)
    private int chunkTotal;

    @Column(name = "chunk_done", nullable = false)
    private int chunkDone;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "content_json", columnDefinition = "JSON")
    private Map<String, Object> contentJson;

    @Column(name = "failure_reason", length = REASON_MAX)
    private String failureReason;

    @Column(name = "requested_by", nullable = false, columnDefinition = "BINARY(16)")
    private UUID requestedBy;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    public static BidDocumentTranslation start(UUID documentId, int versionNo, int chunkTotal,
                                               UUID requestedBy, LocalDateTime now) {
        BidDocumentTranslation t = new BidDocumentTranslation();
        t.documentId = documentId;
        t.versionNo = versionNo;
        t.restart(chunkTotal, requestedBy, now);
        return t;
    }

    /** 다시 번역은 그 판을 처음부터 번역한다. 앞 시도의 진행 수와 사유는 남기지 않는다 */
    public void restart(int chunkTotal, UUID requestedBy, LocalDateTime now) {
        this.status = TranslationStatus.RUNNING;
        this.chunkTotal = chunkTotal;
        this.chunkDone = 0;
        this.contentJson = null;
        this.failureReason = null;
        this.requestedBy = requestedBy;
        this.startedAt = now;
        this.finishedAt = null;
    }

    public void recordChunkDone(int chunkDone) {
        if (isRunning()) {
            this.chunkDone = chunkDone;
        }
    }

    public void markDone(Map<String, Object> contentJson, LocalDateTime now) {
        if (!isRunning()) {
            return;
        }
        this.status = TranslationStatus.DONE;
        this.contentJson = contentJson;
        this.chunkDone = this.chunkTotal;
        this.finishedAt = now;
    }

    public void markFailed(String reason, LocalDateTime now) {
        this.status = TranslationStatus.FAILED;
        this.contentJson = null;
        this.failureReason = reason == null ? null
                : reason.length() > REASON_MAX ? reason.substring(0, REASON_MAX) : reason;
        this.finishedAt = now;
    }

    public boolean isRunning() {
        return status == TranslationStatus.RUNNING;
    }

    public boolean isDone() {
        return status == TranslationStatus.DONE;
    }
}
