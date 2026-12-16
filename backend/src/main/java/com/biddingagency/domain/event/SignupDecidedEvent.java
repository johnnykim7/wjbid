package com.biddingagency.domain.event;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 승인 대기 신청이 승인되거나 반려됨 (CR-228, T1-6 SignupDecided v1).
 * 반려는 회원이 지워진 뒤에 알리므로 이메일과 회사명을 싣는다. 자동 승인이면 처리한 사람이 비어 있다.
 */
public class SignupDecidedEvent extends DomainEvent {
    private final String email;
    private final String companyName;
    private final boolean approved;
    private final String reason;
    private final LocalDateTime decidedAt;

    public SignupDecidedEvent(UUID memberId, String email, String companyName, boolean approved, String reason,
                              UUID adminId, LocalDateTime decidedAt) {
        super("SignupDecided", memberId, "Member", adminId);
        this.email = email;
        this.companyName = companyName;
        this.approved = approved;
        this.reason = reason;
        this.decidedAt = decidedAt;
    }

    public String getEmail() { return email; }
    public String getCompanyName() { return companyName; }
    public boolean isApproved() { return approved; }
    public String getReason() { return reason; }
    public LocalDateTime getDecidedAt() { return decidedAt; }
}
