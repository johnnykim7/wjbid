package com.biddingagency.domain.notification.service;

import com.biddingagency.domain.event.SamKeyExpiringEvent;
import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.notification.entity.NotificationType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * SAM 키 교체 임박 알림 메일 (CR-203, BID-OPP-012). 템플릿 BID_SAM_KEY_EXPIRING, SAM.gov 수집 메뉴를 여는 관리자 (CR-207).
 *
 * 멱등 키에 키 행과 남은 날을 넣어, 같은 날 두 번 확인해도 관리자당 한 통만 간다(BIZ-012).
 * 키를 바꾸면 새 행이라 새 일정으로 다시 보낸다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SamKeyExpiryNotificationListener {

    /** 알림 이력 제목. 메일 제목은 템플릿이 정한다 */
    private static final String LOG_SUBJECT = "SAM.gov API 키 만료 %d일 전";
    static final String REFERENCE_TYPE = "SamApiKey";

    private final NotificationService notificationService;
    private final MemberRepository memberRepository;

    @Value("${app.admin-console-url:http://localhost:3184/admin}")
    private String adminConsoleUrl;

    @Async
    @EventListener
    public void onSamKeyExpiring(SamKeyExpiringEvent event) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("maskedKey", event.getMaskedKey());
        vars.put("expiresOn", event.getExpiresOn().toString());
        vars.put("daysRemaining", String.valueOf(event.getDaysRemaining()));
        vars.put("renewUrl", adminConsoleUrl + NotificationEventListener.COLLECTION_PATH);
        Map<String, Object> escaped = MailHtmlValues.escape(vars);

        for (Member admin : memberRepository.findAdminsWithMenu(AdminMenu.COLLECTION)) {
            if (admin.getEmail() == null || admin.getEmail().isBlank()) {
                continue;
            }
            try {
                notificationService.sendNotification(NotificationType.SAM_KEY_EXPIRING,
                        admin.getEmail(), admin.getId(),
                        String.format(LOG_SUBJECT, event.getDaysRemaining()),
                        escaped, event.getEntityId(), REFERENCE_TYPE,
                        "SAM_KEY_EXPIRY_" + event.getEntityId() + "_" + event.getDaysRemaining() + "_" + admin.getId());
            } catch (Exception e) {
                log.error("SAM 키 교체 임박 알림 실패: admin={}", admin.getId(), e);
            }
        }
    }
}
