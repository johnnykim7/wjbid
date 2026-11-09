package com.biddingagency.dto;

import com.biddingagency.domain.sharedfile.entity.SharedFile;
import com.biddingagency.domain.sharedfile.entity.SharedFileLog;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class SharedFileResponses {

    private SharedFileResponses() {
    }

    public record Rules(long maxUploadMb, List<String> blockedExtensions) {
    }

    public record Item(UUID id, String fileName, boolean secret, long sizeBytes, String uploadedByEmail,
                       LocalDateTime createdAt, LocalDateTime lockedUntil, boolean mine) {

        public static Item of(SharedFile file, UUID viewerId, LocalDateTime now) {
            return new Item(file.getId(), file.getFileName(), file.isSecret(), file.getSizeBytes(), file.getUploadedByEmail(),
                    file.getCreatedAt(), file.isLocked(now) ? file.getLockedUntil() : null,
                    file.getUploadedById().equals(viewerId));
        }
    }

    public record ListView(Rules rules, List<Item> files, int page, int totalPages, long totalElements) {
    }

    // 서버는 비밀번호를 남기지 않으므로 올린 직후 이 응답에서 한 번만 돌려준다. 일반자료는 mailedTo, password 가 null 이다
    public record Uploaded(UUID id, String fileName, boolean secret, long sizeBytes, LocalDateTime createdAt,
                           String mailedTo, String password) {
    }

    public record LogItem(Long id, LocalDateTime createdAt, String memberEmail, String fileName, String action,
                          String clientIp) {

        public static LogItem of(SharedFileLog log) {
            return new LogItem(log.getId(), log.getCreatedAt(), log.getMemberEmail(), log.getFileName(),
                    log.getAction().name(), log.getClientIp());
        }
    }

    public record LogPage(List<LogItem> logs, int page, int totalPages, long totalElements) {
    }
}
