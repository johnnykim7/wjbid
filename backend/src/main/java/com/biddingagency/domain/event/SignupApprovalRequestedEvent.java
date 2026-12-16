package com.biddingagency.domain.event;

import com.biddingagency.domain.member.entity.SignupCheckReason;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** 관리자가 확인할 가입 신청이 생김 (CR-228, T1-6 SignupApprovalRequested v1) */
public class SignupApprovalRequestedEvent extends DomainEvent {
    private final String companyName;
    private final String email;
    private final List<SignupCheckReason> reasons;
    private final LocalDateTime requestedAt;

    public SignupApprovalRequestedEvent(UUID memberId, String companyName, String email,
                                        List<SignupCheckReason> reasons, LocalDateTime requestedAt) {
        super("SignupApprovalRequested", memberId, "Member", memberId);
        this.companyName = companyName;
        this.email = email;
        this.reasons = reasons;
        this.requestedAt = requestedAt;
    }

    public String getCompanyName() { return companyName; }
    public String getEmail() { return email; }
    public List<SignupCheckReason> getReasons() { return reasons; }
    public LocalDateTime getRequestedAt() { return requestedAt; }
}
