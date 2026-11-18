package com.biddingagency.domain.notification.service;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.TestHelper;
import com.biddingagency.domain.event.SamKeyExpiringEvent;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.notification.entity.NotificationType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.times;

/**
 * TC-SAMKEY-021, 022 (CR-203, BID-OPP-012)
 */
@ExtendWith(MockitoExtension.class)
class SamKeyExpiryNotificationListenerTest {

    private static final UUID KEY_ID = UUID.fromString("00000000-0000-0000-0000-000000000203");

    @Mock
    private NotificationService notificationService;
    @Mock
    private MemberRepository memberRepository;
    @InjectMocks
    private SamKeyExpiryNotificationListener listener;

    private final UUID adminA = UUID.randomUUID();
    private final UUID adminB = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(listener, "adminConsoleUrl", "https://admin.test/admin");
        given(memberRepository.findAdminsWithMenu(AdminMenu.COLLECTION)).willReturn(List.of(admin("a@test.com", adminA), admin("b@test.com", adminB)));
    }

    private static Member admin(String email, UUID id) {
        return TestHelper.withId(Member.builder().email(email).passwordHash("hash").role(Member.Role.ADMIN).build(), id);
    }

    private static SamKeyExpiringEvent event() {
        return new SamKeyExpiringEvent(KEY_ID, "SAM-0a1b2c3d…", LocalDate.of(2027, 2, 12), 14);
    }

    // TC-SAMKEY-021
    @Test
    @DisplayName("교체임박알림_관리자마다틀과값")
    @SuppressWarnings("unchecked")
    void 교체임박알림_관리자마다틀과값() {
        listener.onSamKeyExpiring(event());

        ArgumentCaptor<NotificationType> type = ArgumentCaptor.forClass(NotificationType.class);
        ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.forClass(Map.class);
        then(notificationService).should(times(2)).sendNotification(
                type.capture(), anyString(), any(), anyString(), vars.capture(), eq(KEY_ID), anyString(), anyString());
        assertThat(type.getAllValues()).allMatch(t -> "BID_SAM_KEY_EXPIRING".equals(t.getTemplateCode()));
        Map<String, Object> v = vars.getValue();
        assertThat(v).containsEntry("maskedKey", "SAM-0a1b2c3d…")
                .containsEntry("expiresOn", "2027-02-12")
                .containsEntry("daysRemaining", "14")
                .containsEntry("renewUrl", "https://admin.test/admin/collection");
    }

    // TC-SAMKEY-022
    @Test
    @DisplayName("교체임박알림_같은날두번_관리자당같은멱등키")
    void 교체임박알림_같은날두번_관리자당같은멱등키() {
        listener.onSamKeyExpiring(event());
        listener.onSamKeyExpiring(event());

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        then(notificationService).should(times(4)).sendNotification(
                any(), anyString(), any(), anyString(), any(), any(), anyString(), keys.capture());
        assertThat(keys.getAllValues()).containsExactly(
                "SAM_KEY_EXPIRY_" + KEY_ID + "_14_" + adminA, "SAM_KEY_EXPIRY_" + KEY_ID + "_14_" + adminB,
                "SAM_KEY_EXPIRY_" + KEY_ID + "_14_" + adminA, "SAM_KEY_EXPIRY_" + KEY_ID + "_14_" + adminB);
    }
}
