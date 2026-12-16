package com.biddingagency.domain.member.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 가입할 때 올린 사업자등록증 하나의 확인 기록 (CR-228, BIZ-174 ~ BIZ-176).
 * 확인 번호 원문은 올린 사람에게만 주고 여기에는 해시만 둔다. 회원이 이어지면 다시 가입에 쓰지 못한다.
 */
@Entity
@Table(name = "business_registration_checks")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class BusinessRegistrationCheck extends BaseEntity {

    private static final String STATUS_SUSPENDED = "02";
    private static final String STATUS_CLOSED = "03";

    @Column(name = "token_hash", nullable = false, unique = true, length = 100)
    private String tokenHash;

    @Column(name = "email")
    private String email;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "content_type", length = 100)
    private String contentType;

    @Column(name = "file_size")
    private Long fileSize;

    /** 서류함으로 넘기면 비운다 */
    @Column(name = "storage_url", length = 1000)
    private String storageUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "read_status", nullable = false, length = 20)
    @Builder.Default
    private BusinessReadStatus readStatus = BusinessReadStatus.READING;

    @Column(name = "read_is_certificate")
    private Boolean readIsCertificate;

    @Column(name = "read_business_number", length = 20)
    private String readBusinessNumber;

    @Column(name = "read_company_name")
    private String readCompanyName;

    @Column(name = "read_representative_name", length = 100)
    private String readRepresentativeName;

    @Column(name = "read_opened_on")
    private LocalDate readOpenedOn;

    @Column(name = "read_finished_at")
    private LocalDateTime readFinishedAt;

    @Column(name = "workflow_run_id", length = 100)
    private String workflowRunId;

    @Column(name = "input_business_number", length = 20)
    private String inputBusinessNumber;

    @Column(name = "input_representative_name", length = 100)
    private String inputRepresentativeName;

    @Column(name = "input_opened_on")
    private LocalDate inputOpenedOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "nts_result", length = 20)
    private NtsResult ntsResult;

    @Column(name = "nts_business_status", length = 2)
    private String ntsBusinessStatus;

    @Column(name = "nts_checked_at")
    private LocalDateTime ntsCheckedAt;

    @Column(name = "nts_attempts", nullable = false)
    private int ntsAttempts;

    @Column(name = "reasons", length = 300)
    private String reasons;

    @Column(name = "member_id", columnDefinition = "BINARY(16)")
    private UUID memberId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", length = 20)
    private SignupDecision decision;

    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    @Column(name = "decided_by", columnDefinition = "BINARY(16)")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    /** 등록증에서 읽은 값. 안 보이는 값은 비어 있다 */
    public record ReadValues(boolean certificate, String businessNumber, String companyName,
                             String representativeName, LocalDate openedOn) {
    }

    public void attachFile(String storageUrl) {
        this.storageUrl = storageUrl;
    }

    /** 서류함이 파일을 맡는다. 같은 자리의 파일을 가리키므로 이 기록은 더 지우지 않는다 */
    public String handOverFile() {
        String url = storageUrl;
        storageUrl = null;
        return url;
    }

    public void recordRun(String workflowRunId) {
        this.workflowRunId = workflowRunId;
    }

    public void finishRead(ReadValues values, LocalDateTime at) {
        this.readStatus = BusinessReadStatus.READ;
        this.readIsCertificate = values.certificate();
        this.readBusinessNumber = values.businessNumber();
        this.readCompanyName = values.companyName();
        this.readRepresentativeName = values.representativeName();
        this.readOpenedOn = values.openedOn();
        this.readFinishedAt = at;
    }

    public void failRead(LocalDateTime at) {
        this.readStatus = BusinessReadStatus.FAILED;
        this.readFinishedAt = at;
    }

    public void recordInput(String businessNumber, String representativeName, LocalDate openedOn) {
        this.inputBusinessNumber = businessNumber;
        this.inputRepresentativeName = representativeName;
        this.inputOpenedOn = openedOn;
    }

    public void countNtsAttempt() {
        this.ntsAttempts++;
    }

    public void recordNts(NtsResult result, String businessStatus, LocalDateTime at) {
        this.ntsResult = result;
        this.ntsBusinessStatus = businessStatus;
        this.ntsCheckedAt = at;
    }

    public boolean isUsed() {
        return memberId != null || decision != null;
    }

    public void linkMember(UUID memberId) {
        this.memberId = memberId;
    }

    public void approve(SignupDecision decision, UUID adminId, LocalDateTime at) {
        this.decision = decision;
        this.decidedBy = adminId;
        this.decidedAt = at;
    }

    /** 같은 이메일로 다시 가입할 수 있고 사람을 알아볼 값은 남기지 않는다 (BIZ-175) */
    public void reject(String reason, UUID adminId, LocalDateTime at) {
        this.decision = SignupDecision.REJECTED;
        this.decisionReason = reason;
        this.decidedBy = adminId;
        this.decidedAt = at;
        this.memberId = null;
        this.email = null;
        this.fileName = null;
        this.contentType = null;
        this.fileSize = null;
        this.storageUrl = null;
        this.inputRepresentativeName = null;
        this.inputOpenedOn = null;
        this.readIsCertificate = null;
        this.readBusinessNumber = null;
        this.readCompanyName = null;
        this.readRepresentativeName = null;
        this.readOpenedOn = null;
    }

    public List<SignupCheckReason> getReasonList() {
        if (reasons == null || reasons.isBlank()) {
            return List.of();
        }
        return Arrays.stream(reasons.split(",")).map(SignupCheckReason::valueOf).toList();
    }

    /** 지금 값으로 자동 승인 조건을 다시 보고, 채우지 못한 이유를 순서대로 남긴다 (BIZ-174) */
    public List<SignupCheckReason> judge() {
        List<SignupCheckReason> found = new ArrayList<>();
        if (readStatus == BusinessReadStatus.READING) {
            found.add(SignupCheckReason.READING);
        } else if (readStatus == BusinessReadStatus.READ && !Boolean.TRUE.equals(readIsCertificate)) {
            found.add(SignupCheckReason.NOT_CERTIFICATE);
        } else if (readStatus == BusinessReadStatus.FAILED || readBusinessNumber == null) {
            found.add(SignupCheckReason.UNREADABLE);
        } else if (!readBusinessNumber.equals(inputBusinessNumber)) {
            found.add(SignupCheckReason.NUMBER_DIFFERENT);
        }
        if (ntsResult == null || ntsResult == NtsResult.UNAVAILABLE) {
            found.add(SignupCheckReason.NTS_UNAVAILABLE);
        } else if (ntsResult == NtsResult.MISMATCHED) {
            found.add(SignupCheckReason.NTS_MISMATCH);
        } else if (STATUS_SUSPENDED.equals(ntsBusinessStatus)) {
            found.add(SignupCheckReason.BUSINESS_SUSPENDED);
        } else if (STATUS_CLOSED.equals(ntsBusinessStatus)) {
            found.add(SignupCheckReason.BUSINESS_CLOSED);
        }
        this.reasons = found.isEmpty() ? null : found.stream().map(Enum::name).collect(Collectors.joining(","));
        return found;
    }
}
