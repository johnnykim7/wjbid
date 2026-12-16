package com.biddingagency.domain.member.service;

import com.biddingagency.domain.event.BusinessCheckUploadedEvent;
import com.biddingagency.domain.member.entity.BusinessReadStatus;
import com.biddingagency.domain.member.entity.BusinessRegistrationCheck;
import com.biddingagency.domain.member.entity.BusinessRegistrationCheck.ReadValues;
import com.biddingagency.domain.member.entity.DocumentCategory;
import com.biddingagency.domain.member.entity.MemberDocument;
import com.biddingagency.domain.member.repository.BusinessRegistrationCheckRepository;
import com.biddingagency.integration.llmplatform.LLMPlatformClient;
import com.biddingagency.integration.llmplatform.LLMPlatformException;
import com.biddingagency.integration.llmplatform.dto.WorkflowRunResponse;
import com.biddingagency.integration.storage.StorageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 올린 사업자등록증을 AI 로 읽는다 (CR-228, BID-AUTH-011).
 * 적힌 값을 옮기기만 하고 진위는 판단하지 않는다(BIZ-174). 파일은 읽고 나면 성공과 실패 모두 AI 서버에서 지운다.
 */
@Slf4j
@Component
public class BusinessRegistrationReader {

    private static final int BUSINESS_NUMBER_DIGITS = 10;
    private static final int COMPANY_NAME_MAX = 255;
    private static final int REPRESENTATIVE_NAME_MAX = 100;
    /** 고객이 지은 파일 이름에는 회사나 사람 이름이 들어 있을 수 있어 보내지 않는다 */
    private static final String ATTACHMENT_NAME = "business-registration";
    private static final Map<String, String> EXTENSIONS = Map.of(
            MediaType.APPLICATION_PDF_VALUE, ".pdf",
            MediaType.IMAGE_JPEG_VALUE, ".jpg",
            MediaType.IMAGE_PNG_VALUE, ".png");

    private final BusinessRegistrationCheckRepository checkRepository;
    private final SignupVerificationService verificationService;
    private final MemberDocumentService memberDocumentService;
    private final StorageService storageService;
    private final LLMPlatformClient llmPlatformClient;
    private final TransactionTemplate transactionTemplate;
    private final TaskExecutor executor;
    private final Clock clock;

    public BusinessRegistrationReader(BusinessRegistrationCheckRepository checkRepository,
                                      SignupVerificationService verificationService,
                                      MemberDocumentService memberDocumentService, StorageService storageService,
                                      LLMPlatformClient llmPlatformClient, TransactionTemplate transactionTemplate,
                                      @Qualifier("businessReadExecutor") TaskExecutor executor, Clock clock) {
        this.checkRepository = checkRepository;
        this.verificationService = verificationService;
        this.memberDocumentService = memberDocumentService;
        this.storageService = storageService;
        this.llmPlatformClient = llmPlatformClient;
        this.transactionTemplate = transactionTemplate;
        this.executor = executor;
        this.clock = clock;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUploaded(BusinessCheckUploadedEvent event) {
        try {
            executor.execute(() -> read(event.checkId()));
        } catch (TaskRejectedException e) {
            log.error("[signup-check] 읽기 대기 칸이 가득 차 읽지 못함: {}", event.checkId(), e);
            verificationService.finishRead(event.checkId(), null);
        }
    }

    /** 앞 서버가 읽다 멈춘 확인은 읽지 못함으로 둔다. 이 서버가 뜬 뒤에 올라온 것은 지금 읽는 중이라 건드리지 않는다 */
    @EventListener
    public void failInterrupted(ApplicationReadyEvent event) {
        failInterruptedBefore(Instant.ofEpochMilli(event.getApplicationContext().getStartupDate()));
    }

    void failInterruptedBefore(Instant startedAt) {
        LocalDateTime before = LocalDateTime.ofInstant(startedAt, clock.getZone());
        List<UUID> interrupted = checkRepository.findIdsByReadStatusBefore(BusinessReadStatus.READING, before);
        for (UUID id : interrupted) {
            try {
                verificationService.finishRead(id, null);
            } catch (RuntimeException e) {
                log.error("[signup-check] 끊긴 읽기를 마무리하지 못함: {}", id, e);
            }
        }
        if (!interrupted.isEmpty()) {
            log.warn("[signup-check] 서버 시작, 읽다 끊긴 확인을 읽지 못함으로 둠: {}건", interrupted.size());
        }
    }

    void read(UUID checkId) {
        ReadValues values = null;
        try {
            values = readWithAi(checkId);
        } catch (RuntimeException e) {
            log.warn("[signup-check] 등록증을 읽지 못함: {}", checkId, e);
        }
        verificationService.finishRead(checkId, values);
    }

    private ReadValues readWithAi(UUID checkId) {
        BusinessRegistrationCheck check = checkRepository.findById(checkId)
                .orElseThrow(() -> new IllegalStateException("확인 기록이 없음"));
        byte[] content = storageService.load(storageUrlOf(check));
        String session = "brn-" + checkId;
        String attachmentId = llmPlatformClient.uploadAttachment(session,
                ATTACHMENT_NAME + EXTENSIONS.get(check.getContentType()), check.getContentType(), content);
        try {
            return valuesOf(llmPlatformClient.runBusinessRegistrationRead(session, List.of(attachmentId),
                    runId -> transactionTemplate.executeWithoutResult(status ->
                            checkRepository.findByIdForUpdate(checkId).ifPresent(c -> c.recordRun(runId)))));
        } finally {
            deleteAttachment(session, attachmentId);
        }
    }

    /** 읽기를 기다리는 사이 승인 대기로 신청했으면 파일은 서류함이 맡고 있다 */
    private String storageUrlOf(BusinessRegistrationCheck check) {
        if (check.getStorageUrl() != null) {
            return check.getStorageUrl();
        }
        MemberDocument doc = check.getMemberId() == null ? null
                : memberDocumentService.findFixed(check.getMemberId(), DocumentCategory.BUSINESS_REGISTRATION);
        if (doc == null) {
            throw new IllegalStateException("등록증 파일이 없음");
        }
        return doc.getStorageUrl();
    }

    private void deleteAttachment(String session, String attachmentId) {
        try {
            llmPlatformClient.deleteAttachment(session, attachmentId);
        } catch (RuntimeException e) {
            log.error("[signup-check] AI 서버에 올린 등록증을 지우지 못함: session={}, attachment={}", session, attachmentId, e);
        }
    }

    private static ReadValues valuesOf(WorkflowRunResponse run) {
        Map<?, ?> data = structuredData(run);
        String number = text(data.get("businessNumber")).replaceAll("\\D", "");
        Object names = data.get("representativeNames");
        String representative = names instanceof List<?> list
                ? list.stream().map(BusinessRegistrationReader::text).filter(n -> !n.isEmpty()).findFirst().orElse("") : "";
        return new ReadValues(Boolean.TRUE.equals(data.get("isBusinessRegistration")),
                number.length() == BUSINESS_NUMBER_DIGITS ? number : null,
                cut(text(data.get("companyName")), COMPANY_NAME_MAX),
                cut(representative, REPRESENTATIVE_NAME_MAX),
                dateOf(text(data.get("openedOn"))));
    }

    private static Map<?, ?> structuredData(WorkflowRunResponse run) {
        Object last = null;
        if (run.getStepResults() != null) {
            for (Object step : run.getStepResults().values()) {
                last = step;
            }
        }
        if (last instanceof Map<?, ?> step && step.get("structured_data") instanceof Map<?, ?> data) {
            return data;
        }
        throw new LLMPlatformException("사업자등록증 읽기 응답에 값이 없음: runId=" + run.getId());
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static String cut(String value, int max) {
        return value.isEmpty() ? null : value.length() <= max ? value : value.substring(0, max);
    }

    private static LocalDate dateOf(String value) {
        try {
            return value.isEmpty() ? null : LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
