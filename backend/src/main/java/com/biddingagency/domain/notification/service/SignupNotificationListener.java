package com.biddingagency.domain.notification.service;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.event.SignupApprovalRequestedEvent;
import com.biddingagency.domain.event.SignupDecidedEvent;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.SignupCheckReason;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.notification.entity.NotificationType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 가입 승인 요청을 관리자에게, 승인과 반려 결과를 신청한 고객에게 메일로 알린다 (CR-228, BID-ADMIN-007).
 * 신청과 처리가 커밋된 뒤에 비동기로 돌아 메일이 실패해도 신청, 승인, 반려는 그대로다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SignupNotificationListener {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    static final String REFERENCE_TYPE = "Member";
    /** 알림 이력 제목. 메일 제목은 템플릿이 정한다 */
    private static final String REQUEST_SUBJECT = "가입 승인 요청";
    private static final String APPROVED_SUBJECT = "가입 승인";
    private static final String REJECTED_SUBJECT = "가입 신청 반려";

    private final NotificationService notificationService;
    private final MemberRepository memberRepository;

    @Value("${app.admin-console-url}")
    private String adminConsoleUrl;

    @Value("${app.customer-portal-url}")
    private String customerPortalUrl;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onApprovalRequested(SignupApprovalRequestedEvent event) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("companyName", event.getCompanyName());
        vars.put("customerEmail", event.getEmail());
        vars.put("reasons", event.getReasons().stream().map(SignupCheckReason::getLabel)
                .collect(Collectors.joining(", ")));
        vars.put("requestedAt", event.getRequestedAt().format(FMT));
        vars.put("reviewUrl", adminConsoleUrl + "/members");
        // 받는 사람마다 키를 따로 둔다. 함께 쓰면 첫 사람만 받는다
        for (Member admin : memberRepository.findAdminsWithMenu(AdminMenu.MEMBERS)) {
            send(NotificationType.SIGNUP_APPROVAL_REQUESTED, admin.getEmail(), admin.getId(), REQUEST_SUBJECT, vars,
                    event.getEntityId(), "SIGNUP_APPROVAL_REQUESTED_" + event.getEntityId() + "_" + admin.getEmail());
        }
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onDecided(SignupDecidedEvent event) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("companyName", event.getCompanyName());
        String key = "SIGNUP_DECIDED_" + event.getEntityId();
        if (event.isApproved()) {
            vars.put("loginUrl", customerPortalUrl + "/login");
            send(NotificationType.SIGNUP_APPROVED, event.getEmail(), event.getEntityId(), APPROVED_SUBJECT, vars,
                    event.getEntityId(), key);
        } else {
            vars.put("rejectReason", event.getReason());
            vars.put("registerUrl", customerPortalUrl + "/register");
            send(NotificationType.SIGNUP_REJECTED, event.getEmail(), null, REJECTED_SUBJECT, vars,
                    event.getEntityId(), key);
        }
    }

    private void send(NotificationType type, String to, UUID recipientId, String subject, Map<String, Object> vars,
                      UUID memberId, String key) {
        try {
            notificationService.sendNotification(type, to, recipientId, subject, MailHtmlValues.escape(vars),
                    memberId, REFERENCE_TYPE, key);
        } catch (Exception e) {
            log.error("가입 확인 메일 실패: type={}, member={}", type, memberId, e);
        }
    }
}
