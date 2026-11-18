package com.biddingagency.domain.notification.service;

import com.biddingagency.config.JpaConfig;
import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.bid.entity.BidRequest;
import com.biddingagency.domain.bid.entity.BidRequestState;
import com.biddingagency.domain.bid.repository.BidRequestRepository;
import com.biddingagency.domain.event.BidRequestCreatedEvent;
import com.biddingagency.domain.event.CollectionFailedEvent;
import com.biddingagency.domain.event.DeadlineApproachingEvent;
import com.biddingagency.domain.event.DocumentGeneratedEvent;
import com.biddingagency.domain.event.InquiryReceivedEvent;
import com.biddingagency.domain.event.OpportunitiesCollectedEvent;
import com.biddingagency.domain.event.OpportunityAnalysisCompletedEvent;
import com.biddingagency.domain.event.SamKeyExpiringEvent;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.member.service.MembershipService;
import com.biddingagency.domain.notification.entity.NotificationType;
import com.biddingagency.domain.opportunity.entity.Opportunity;
import com.biddingagency.domain.opportunity.repository.OpportunityRepository;
import com.biddingagency.domain.setting.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * CR-207 관리자 알림 메일은 그 메뉴를 여는 관리자에게만 간다 (TC-PERM-025, 026, BIZ-158).
 * 받는 사람 조회는 실제 DB 로 하고, 메일 보내기만 목으로 받아 적는다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
class AdminNotificationRecipientsTest {

    private static final String SUPER = "super@test.com";
    private static final String COLLECT = "collect@test.com";
    private static final String NOTICE = "notice@test.com";
    private static final String BID_INQ = "bid-inquiry@test.com";
    private static final String OPP = "opportunity@test.com";
    private static final String EMPTY = "empty@test.com";
    private static final String CUSTOMER = "customer@test.com";

    @Autowired
    private MemberRepository memberRepository;
    @Autowired
    private AdminGradeRepository gradeRepository;

    private final NotificationService notificationService = mock(NotificationService.class);
    private final BidRequestRepository bidRequestRepository = mock(BidRequestRepository.class);
    private NotificationEventListener listener;
    private SamKeyExpiryNotificationListener samKeyListener;
    private InquiryNotificationListener inquiryListener;
    private Member customer;

    @BeforeEach
    void setUp() {
        AdminGrade superGrade = AdminGrade.of("수퍼관리자", List.of());
        ReflectionTestUtils.setField(superGrade, "superAdmin", true);
        admin(SUPER, gradeRepository.save(superGrade));
        admin(COLLECT, gradeRepository.save(AdminGrade.of("수집 담당", List.of(AdminMenu.COLLECTION))));
        admin(NOTICE, gradeRepository.save(AdminGrade.of("공고문 담당", List.of(AdminMenu.NOTICES))));
        admin(BID_INQ, gradeRepository.save(AdminGrade.of("입찰과 문의",
                List.of(AdminMenu.BID_REQUESTS, AdminMenu.INQUIRIES))));
        admin(OPP, gradeRepository.save(AdminGrade.of("원본 공고 담당", List.of(AdminMenu.OPPORTUNITIES))));
        admin(EMPTY, gradeRepository.save(AdminGrade.of("메뉴 없음", List.of())));
        customer = memberRepository.saveAndFlush(Member.builder().email(CUSTOMER).passwordHash("hash")
                .companyName("고객 회사").role(Member.Role.CUSTOMER).build());

        listener = new NotificationEventListener(notificationService, memberRepository,
                mock(OpportunityRepository.class), bidRequestRepository, mock(MembershipService.class));
        samKeyListener = new SamKeyExpiryNotificationListener(notificationService, memberRepository);
        SystemSettingService settings = mock(SystemSettingService.class);
        given(settings.findValue(any())).willReturn(Optional.empty());
        inquiryListener = new InquiryNotificationListener(notificationService, memberRepository, settings);
    }

    private void admin(String email, AdminGrade grade) {
        memberRepository.saveAndFlush(Member.builder().email(email).passwordHash("hash").companyName("우리 회사")
                .role(Member.Role.ADMIN).adminGradeId(grade.getId()).build());
    }

    private List<String> sentTo(NotificationType type) {
        return Mockito.mockingDetails(notificationService).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("sendNotification") && i.getArgument(0) == type)
                .map(i -> (String) i.getArgument(1))
                .sorted()
                .toList();
    }

    @Test
    @DisplayName("IT-12-087 1 수집완료_수집실패_SAM키교체임박_수퍼관리자와수집등급에게만")
    void 수집메일_수집메뉴관리자만() {
        listener.onOpportunitiesCollected(new OpportunitiesCollectedEvent(UUID.randomUUID(), 5, 5, 2, 7));
        listener.onCollectionFailed(new CollectionFailedEvent("411TH CSB", 4, 401, "body", true));
        samKeyListener.onSamKeyExpiring(new SamKeyExpiringEvent(UUID.randomUUID(), "SAM-0a1b…",
                LocalDate.of(2027, 2, 12), 14));

        assertThat(sentTo(NotificationType.COLLECTION_COMPLETE)).containsExactly(COLLECT, SUPER);
        assertThat(sentTo(NotificationType.COLLECTION_FAILED)).containsExactly(COLLECT, SUPER);
        assertThat(sentTo(NotificationType.SAM_KEY_EXPIRING)).containsExactly(COLLECT, SUPER);
    }

    @Test
    @DisplayName("IT-12-087 2 입찰요청_문서생성_마감임박_문의_입찰과문의등급에게_공고문등급은빠짐")
    void 입찰과문의메일_그메뉴관리자만() {
        UUID bidRequestId = UUID.randomUUID();
        BidRequest br = BidRequest.builder().member(customer)
                .opportunity(Opportunity.builder().title("USFK Facility Maintenance").noticeId("W912-26-R-0001")
                        .responseDeadline(LocalDateTime.of(2026, 12, 1, 17, 0)).build())
                .state(BidRequestState.DOCS_PENDING).build();
        ReflectionTestUtils.setField(br, "id", bidRequestId);
        given(bidRequestRepository.findByIdWithDetails(bidRequestId)).willReturn(Optional.of(br));

        listener.onBidRequestCreated(new BidRequestCreatedEvent(bidRequestId, customer.getId(),
                UUID.randomUUID(), UUID.randomUUID()));
        listener.onDocumentGenerated(new DocumentGeneratedEvent(UUID.randomUUID(), bidRequestId, "PROPOSAL", 1));
        listener.onDeadlineApproaching(new DeadlineApproachingEvent(bidRequestId, 7,
                LocalDateTime.of(2026, 12, 1, 17, 0)));
        inquiryListener.onInquiryReceived(new InquiryReceivedEvent(UUID.randomUUID(), "서비스 이용 문의", "제목",
                "내용", "홍길동", "guest@example.com", null, LocalDateTime.of(2026, 11, 18, 10, 0)));

        assertThat(sentTo(NotificationType.BID_REQUEST_CREATED)).containsExactly(BID_INQ, SUPER);
        assertThat(sentTo(NotificationType.DOCUMENT_GENERATED)).containsExactly(BID_INQ, SUPER);
        assertThat(sentTo(NotificationType.DEADLINE_ALERT)).containsExactly(BID_INQ, CUSTOMER, SUPER);
        assertThat(sentTo(NotificationType.INQUIRY_RECEIVED)).containsExactly(BID_INQ, SUPER);
        assertThat(Mockito.mockingDetails(notificationService).getInvocations().stream()
                .map(i -> i.getArgument(1)).toList()).doesNotContain(NOTICE, COLLECT, OPP, EMPTY);
    }

    @Test
    @DisplayName("IT-12-087 3 공고사전분석_완료와실패_원본공고메뉴관리자에게만")
    void 사전분석메일_원본공고메뉴관리자만() {
        listener.onOpportunityAnalysisCompleted(new OpportunityAnalysisCompletedEvent(UUID.randomUUID(),
                UUID.randomUUID(), true, null));
        listener.onOpportunityAnalysisCompleted(new OpportunityAnalysisCompletedEvent(UUID.randomUUID(),
                UUID.randomUUID(), false, "실패"));

        assertThat(sentTo(NotificationType.OPPORTUNITY_ANALYSIS_COMPLETED)).containsExactly(OPP, OPP, SUPER, SUPER);
    }
}
