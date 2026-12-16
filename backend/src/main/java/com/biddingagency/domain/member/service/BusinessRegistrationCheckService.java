package com.biddingagency.domain.member.service;

import com.biddingagency.common.UploadFileNames;
import com.biddingagency.domain.event.BusinessCheckUploadedEvent;
import com.biddingagency.domain.member.AuthError;
import com.biddingagency.domain.member.AuthFlowException;
import com.biddingagency.domain.member.entity.BusinessRegistrationCheck;
import com.biddingagency.domain.member.entity.EmailCodePurpose;
import com.biddingagency.domain.member.repository.BusinessRegistrationCheckRepository;
import com.biddingagency.integration.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

/**
 * 가입할 때 올리는 사업자등록증 받기, 읽은 값 보여 주기, 쓰이지 않은 확인 지우기 (CR-228, BID-AUTH-011, BIZ-176).
 * 로그인 전에 파일을 받으므로 이메일 확인을 마친 사람만, 하루 정해진 횟수까지 받는다(POL-049).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BusinessRegistrationCheckService {

    private static final int TOKEN_BYTES = 32;
    private static final String STORAGE_PREFIX = "signup-checks/";
    private static final byte[] PDF = {'%', 'P', 'D', 'F'};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    /** 확장자마다 PDF 여야 하는지. JPG 와 PNG 는 이름과 내용이 엇갈려도 그림으로 열리므로 받는다 */
    private static final Map<String, Boolean> PDF_BY_EXTENSION =
            Map.of("pdf", true, "jpg", false, "jpeg", false, "png", false);

    private final BusinessRegistrationCheckRepository checkRepository;
    private final EmailCodeService emailCodeService;
    private final SnsAuthService snsAuthService;
    private final StorageService storageService;
    private final AuthPolicy policy;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    /** checkToken 은 여기서만 원문으로 나간다 */
    public record Uploaded(String checkToken, BusinessRegistrationCheck check, Duration readWait,
                           LocalDateTime expiresAt) {
    }

    /** ticket 은 SNS 가입일 때만 있다 */
    @Transactional
    public Uploaded upload(String rawEmail, String ticket, MultipartFile file) {
        String email = EmailCodeService.normalize(rawEmail);
        // 줄을 먼저 잡아야 동시에 올린 다른 요청이 남긴 줄까지 세어진다
        if (ticket == null || ticket.isBlank()) {
            emailCodeService.lockVerified(email, EmailCodePurpose.SIGNUP);
        } else {
            snsAuthService.lockVerified(ticket, email);
        }
        byte[] content = contentOf(file);
        String fileName = UploadFileNames.clean(file.getOriginalFilename())
                .orElseThrow(() -> new AuthFlowException(AuthError.BUSINESS_FILE_INVALID));
        String contentType = contentTypeOf(fileName, content);
        if (checkRepository.countByEmailAndCreatedAtGreaterThanEqual(email, emailCodeService.startOfToday())
                >= policy.businessCheckDailyLimit()) {
            throw new AuthFlowException(AuthError.BUSINESS_CHECK_DAILY_LIMIT);
        }

        String token = newToken();
        BusinessRegistrationCheck check = checkRepository.save(BusinessRegistrationCheck.builder()
                .tokenHash(SnsAuthService.hash(token))
                .email(email)
                .fileName(fileName)
                .contentType(contentType)
                .fileSize((long) content.length)
                .build());
        check.attachFile(storageService.store(STORAGE_PREFIX + check.getId(), fileName, content));
        eventPublisher.publishEvent(new BusinessCheckUploadedEvent(check.getId()));
        log.info("[signup-check] uploaded {} ({}, {} bytes)", check.getId(), contentType, content.length);
        return new Uploaded(token, check, policy.businessCheckReadWait(),
                LocalDateTime.now(clock).plus(policy.businessCheckKeep()));
    }

    /** 없는 번호와 지난 번호, 이미 쓴 번호를 같은 오류로 답해 번호를 맞혀 볼 단서를 주지 않는다 */
    @Transactional(readOnly = true)
    public BusinessRegistrationCheck find(String token) {
        return checkRepository.findByTokenHash(SnsAuthService.hash(token))
                .filter(this::isUsable)
                .orElseThrow(() -> new AuthFlowException(AuthError.BUSINESS_CHECK_EXPIRED));
    }

    boolean isUsable(BusinessRegistrationCheck check) {
        return !check.isUsed()
                && !LocalDateTime.now(clock).isAfter(check.getCreatedAt().plus(policy.businessCheckKeep()));
    }

    /** 가입으로 이어지지 않은 확인은 보관 시간이 지나면 파일과 기록을 함께 지운다 (POL-049) */
    @Scheduled(cron = "${app.signup-check.sweep-cron}")
    public void sweep() {
        LocalDateTime before = LocalDateTime.now(clock).minus(policy.businessCheckKeep());
        int deleted = 0;
        for (UUID id : checkRepository.findUnusedIdsBefore(before)) {
            String storageUrl = transactionTemplate.execute(status -> checkRepository.findByIdForUpdate(id)
                    .filter(c -> !c.isUsed())
                    .map(c -> {
                        checkRepository.delete(c);
                        return c.getStorageUrl();
                    }).orElse(null));
            if (storageUrl != null) {
                deleteFile(storageUrl);
                deleted++;
            }
        }
        if (deleted > 0) {
            log.info("[signup-check] 보관 시간이 지난 확인 {}건 삭제", deleted);
        }
    }

    private void deleteFile(String storageUrl) {
        try {
            storageService.delete(storageUrl);
        } catch (RuntimeException e) {
            log.error("[signup-check] 파일 삭제 실패: {}", storageUrl, e);
        }
    }

    private byte[] contentOf(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new AuthFlowException(AuthError.BUSINESS_FILE_INVALID);
        }
        if (file.getSize() > policy.businessCheckMaxFileBytes()) {
            throw new AuthFlowException(AuthError.BUSINESS_FILE_TOO_LARGE);
        }
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("올린 사업자등록증을 읽지 못함", e);
        }
    }

    /** 확장자와 파일 앞부분이 모두 받는 형식이어야 한다. 올린 사람이 보낸 형식은 믿지 않는다 (BIZ-176) */
    private static String contentTypeOf(String fileName, byte[] content) {
        Boolean pdfName = PDF_BY_EXTENSION.get(UploadFileNames.extensionOf(fileName));
        String type = startsWith(content, PDF) ? MediaType.APPLICATION_PDF_VALUE
                : startsWith(content, JPEG) ? MediaType.IMAGE_JPEG_VALUE
                : startsWith(content, PNG) ? MediaType.IMAGE_PNG_VALUE : null;
        if (pdfName == null || type == null || pdfName != MediaType.APPLICATION_PDF_VALUE.equals(type)) {
            throw new AuthFlowException(AuthError.BUSINESS_FILE_INVALID);
        }
        return type;
    }

    private static boolean startsWith(byte[] content, byte[] head) {
        if (content.length < head.length) {
            return false;
        }
        for (int i = 0; i < head.length; i++) {
            if (content[i] != head[i]) {
                return false;
            }
        }
        return true;
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
