package com.biddingagency.domain.document.dto;

import com.biddingagency.domain.document.entity.BidDocumentTranslation;
import com.biddingagency.domain.document.entity.TranslationStatus;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;

/**
 * 한글 번역 한 줄 (CR-215). 번역 본문은 번역 끝일 때만 준다.
 */
public record DocumentTranslationDto(
        int versionNo,
        TranslationStatus status,
        int chunkDone,
        int chunkTotal,
        String failureReason,
        Map<String, Object> contentJson,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt
) {

    /** 시각은 서울 벽시계로 저장한다(DB 접속 serverTimezone=Asia/Seoul) */
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    public static DocumentTranslationDto from(BidDocumentTranslation t) {
        if (t == null) {
            return null;
        }
        return new DocumentTranslationDto(
                t.getVersionNo(),
                t.getStatus(),
                t.getChunkDone(),
                t.getChunkTotal(),
                t.getFailureReason(),
                t.isDone() ? t.getContentJson() : null,
                offset(t.getStartedAt()),
                offset(t.getFinishedAt()));
    }

    private static OffsetDateTime offset(LocalDateTime at) {
        return at == null ? null : at.atZone(KST).toOffsetDateTime();
    }
}
