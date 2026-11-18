package com.biddingagency.domain.sharedfile.service;

import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.sharedfile.SharedFileError;
import com.biddingagency.domain.sharedfile.SharedFileException;
import com.biddingagency.domain.sharedfile.entity.SharedFileUpload;
import com.biddingagency.domain.sharedfile.repository.SharedFileUploadRepository;
import com.biddingagency.dto.SharedFileResponses;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 큰 파일을 조각으로 받아 모두 모였을 때 한 파일로 저장한다 (CR-206, BIZ-154).
 * 조각 하나는 앱과 nginx 의 한 요청 상한보다 작아 파일 상한을 그 설정과 따로 정할 수 있다.
 */
@Slf4j
@Service
public class SharedFileUploadService {

    private static final long BYTES_PER_MB = 1024L * 1024L;

    private final SharedFileUploadRepository uploadRepository;
    private final SharedFilePartStore partStore;
    private final SharedFileService fileService;
    private final SharedFilePolicy policy;
    private final Clock clock;
    private final int partBytes;

    public SharedFileUploadService(SharedFileUploadRepository uploadRepository, SharedFilePartStore partStore,
                                   SharedFileService fileService, SharedFilePolicy policy, Clock clock,
                                   @Value("${app.shared-file.part-mb:10}") int partMb) {
        if (partMb < 1) {
            throw new IllegalStateException("app.shared-file.part-mb 는 1 이상이어야 합니다");
        }
        this.uploadRepository = uploadRepository;
        this.partStore = partStore;
        this.fileService = fileService;
        this.policy = policy;
        this.clock = clock;
        this.partBytes = Math.toIntExact(partMb * BYTES_PER_MB);
    }

    public SharedFileResponses.UploadStarted start(String originalName, long sizeBytes, boolean secret, Member uploader) {
        String fileName = fileService.checkNew(originalName, sizeBytes);
        int partCount = Math.toIntExact((sizeBytes + partBytes - 1) / partBytes);
        SharedFileUpload saved = uploadRepository.save(SharedFileUpload.builder()
                .fileName(fileName)
                .sizeBytes(sizeBytes)
                .secret(secret)
                .partBytes(partBytes)
                .partCount(partCount)
                .uploadedById(uploader.getId())
                .uploadedByEmail(uploader.getEmail())
                .build());
        return new SharedFileResponses.UploadStarted(saved.getId(), partBytes, partCount);
    }

    /** contentLength 가 알려져 있고 다르면 본문을 읽기 전에 거절한다. */
    public void putPart(UUID uploadId, int index, long contentLength, InputStream body, Member uploader) {
        SharedFileUpload upload = owned(uploadId, uploader);
        if (index < 0 || index >= upload.getPartCount()) {
            throw new SharedFileException(SharedFileError.PART_INVALID);
        }
        long expected = upload.expectedPartBytes(index);
        if (contentLength >= 0 && contentLength != expected) {
            throw new SharedFileException(SharedFileError.PART_INVALID);
        }
        partStore.write(uploadId, index, body, expected);
    }

    /** 행을 먼저 지워 같은 올리기를 두 번 모으지 못하게 하고, 성공이든 실패든 조각은 지운다. */
    public SharedFileResponses.Uploaded complete(UUID uploadId, Member uploader, String clientIp) {
        SharedFileUpload upload = owned(uploadId, uploader);
        if (uploadRepository.deleteOwned(uploadId, uploader.getId()) == 0) {
            throw new SharedFileException(SharedFileError.UPLOAD_NOT_FOUND);
        }
        try {
            if (!partStore.hasAll(upload)) {
                throw new SharedFileException(SharedFileError.PARTS_MISSING);
            }
            try (InputStream joined = partStore.openJoined(uploadId, upload.getPartCount())) {
                return fileService.upload(upload.getFileName(), upload.getSizeBytes(), upload.isSecret(), uploader,
                        clientIp, joined);
            } catch (IOException e) {
                throw new UncheckedIOException("자료실 조각 닫기 실패", e);
            }
        } finally {
            partStore.delete(uploadId);
        }
    }

    public void cancel(UUID uploadId, Member uploader) {
        if (uploadRepository.deleteOwned(uploadId, uploader.getId()) == 0) {
            throw new SharedFileException(SharedFileError.UPLOAD_NOT_FOUND);
        }
        partStore.delete(uploadId);
    }

    /**
     * 정해진 시간 안에 모으지 못한 올리기와, 모으기 도중 서버가 멈춰 행 없이 남은 조각 폴더를 지운다.
     * 폴더는 마지막으로 조각이 바뀐 때로 본다.
     */
    @Scheduled(cron = "${app.shared-file.sweep-cron:0 15 * * * *}")
    public void sweep() {
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(policy.uploadExpiry());
        List<SharedFileUpload> expired = uploadRepository.findAllByCreatedAtBefore(cutoff);
        for (SharedFileUpload upload : expired) {
            if (uploadRepository.deleteOwned(upload.getId(), upload.getUploadedById()) > 0) {
                partStore.delete(upload.getId());
            }
        }
        int orphans = 0;
        for (UUID id : partStore.foldersOlderThan(clock.instant().minus(policy.uploadExpiry()))) {
            if (!uploadRepository.existsById(id)) {
                partStore.delete(id);
                orphans++;
            }
        }
        if (!expired.isEmpty() || orphans > 0) {
            log.info("자료실 끝내지 못한 올리기 정리: 올리기 {}건, 행 없는 조각 폴더 {}개", expired.size(), orphans);
        }
    }

    // 남이 시작한 올리기는 있는지도 알리지 않는다
    private SharedFileUpload owned(UUID uploadId, Member uploader) {
        return uploadRepository.findByIdAndUploadedById(uploadId, uploader.getId())
                .orElseThrow(() -> new SharedFileException(SharedFileError.UPLOAD_NOT_FOUND));
    }
}
