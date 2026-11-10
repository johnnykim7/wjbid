package com.biddingagency.domain.inquiry.service;

import com.biddingagency.common.UploadFileNames;
import com.biddingagency.domain.inquiry.entity.InquiryAttachment;
import com.biddingagency.domain.inquiry.exception.InquiryAttachmentError;
import com.biddingagency.domain.inquiry.exception.InquiryAttachmentException;
import com.biddingagency.domain.inquiry.repository.InquiryAttachmentRepository;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.dto.InquiryResponses;
import com.biddingagency.integration.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 1:1 문의 붙은 파일 (CR-202, BID-SUPPORT-006). 검사, 저장, 목록, 내려받기를 맡는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InquiryAttachmentService {

    private static final String STORAGE_PREFIX = "inquiry-attachments";
    // 고객이 정한 이름이 저장 경로에 들어가지 않게 고정 이름으로 저장한다
    private static final String STORED_NAME = "data.bin";
    private static final long BYTES_PER_MB = 1024L * 1024L;

    private final InquiryAttachmentRepository attachmentRepository;
    private final InquiryAttachmentPolicy policy;
    private final StorageService storageService;

    public record Accepted(MultipartFile file, String fileName) {
    }

    public record Download(String fileName, long sizeBytes, InputStream content) {
    }

    /**
     * 저장하기 전에 모든 파일을 본다(BIZ-122). 하나라도 어긋나면 아무것도 저장하지 않도록 여기서 멈춘다.
     */
    public List<Accepted> check(List<MultipartFile> files, Member member) {
        if (files == null || files.isEmpty()) {
            return List.of();
        }
        if (member == null) {
            throw new InquiryAttachmentException(InquiryAttachmentError.LOGIN_REQUIRED);
        }
        if (files.size() > policy.maxFiles()) {
            throw new InquiryAttachmentException(InquiryAttachmentError.TOO_MANY);
        }
        long maxBytes = policy.maxMb() * BYTES_PER_MB;
        List<String> blocked = policy.blockedExtensions();
        List<Accepted> accepted = new ArrayList<>();
        for (MultipartFile file : files) {
            String fileName = UploadFileNames.clean(file.getOriginalFilename())
                    .orElseThrow(() -> new InquiryAttachmentException(InquiryAttachmentError.NAME_INVALID));
            if (file.isEmpty()) {
                throw new InquiryAttachmentException(InquiryAttachmentError.EMPTY);
            }
            if (blocked.contains(UploadFileNames.extensionOf(fileName))) {
                throw new InquiryAttachmentException(InquiryAttachmentError.BLOCKED);
            }
            if (file.getSize() > maxBytes) {
                throw new InquiryAttachmentException(InquiryAttachmentError.TOO_LARGE);
            }
            accepted.add(new Accepted(file, fileName));
        }
        return accepted;
    }

    /**
     * 문의 거래 안에서 부른다. 저장 도중 실패하거나 거래가 커밋되지 않으면 이미 저장한 파일을 지운다.
     * 행 INSERT 는 커밋 때 나가므로 이 메서드가 끝난 뒤의 실패도 거래 끝에서 정리해야 한다.
     */
    public void save(UUID inquiryId, List<Accepted> accepted) {
        if (accepted.isEmpty()) {
            return;
        }
        List<String> stored = new ArrayList<>();
        deleteIfNotCommitted(stored);
        try {
            for (Accepted a : accepted) {
                String path = store(a.file());
                stored.add(path);
                attachmentRepository.save(InquiryAttachment.builder()
                        .inquiryId(inquiryId)
                        .fileName(a.fileName())
                        .sizeBytes(a.file().getSize())
                        .storagePath(path)
                        .build());
            }
        } catch (RuntimeException e) {
            deleteAll(stored);
            throw e;
        }
    }

    public List<InquiryResponses.Attachment> list(UUID inquiryId) {
        return attachmentRepository.findByInquiryIdOrderByCreatedAtAsc(inquiryId).stream()
                .map(a -> new InquiryResponses.Attachment(a.getId().toString(), a.getFileName(), a.getSizeBytes()))
                .toList();
    }

    /** 요청한 문의에 붙은 파일만 연다(BIZ-123). 저장 파일이 없어도 찾을 수 없음으로 답한다. */
    public Download open(UUID inquiryId, UUID attachmentId) {
        InquiryAttachment a = attachmentRepository.findByIdAndInquiryId(attachmentId, inquiryId)
                .orElseThrow(() -> new InquiryAttachmentException(InquiryAttachmentError.NOT_FOUND));
        try {
            return new Download(a.getFileName(), a.getSizeBytes(), storageService.open(a.getStoragePath()));
        } catch (UncheckedIOException e) {
            log.warn("1:1 문의 붙은 파일 저장본 없음: attachmentId={}", attachmentId);
            throw new InquiryAttachmentException(InquiryAttachmentError.NOT_FOUND);
        }
    }

    public InquiryResponses.AttachmentRules rules() {
        return new InquiryResponses.AttachmentRules(policy.maxFiles(), policy.maxMb(), policy.blockedExtensions());
    }

    private String store(MultipartFile file) {
        try (InputStream content = file.getInputStream()) {
            return storageService.store(STORAGE_PREFIX, STORED_NAME, content);
        } catch (IOException e) {
            throw new UncheckedIOException("1:1 문의 파일 저장 실패", e);
        }
    }

    private void deleteIfNotCommitted(List<String> stored) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    deleteAll(stored);
                }
            }
        });
    }

    private void deleteAll(List<String> stored) {
        stored.forEach(storageService::delete);
        stored.clear();
    }
}
