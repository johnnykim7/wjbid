package com.biddingagency.domain.member.service;

import com.biddingagency.config.JpaConfig;
import com.biddingagency.domain.event.BusinessCheckUploadedEvent;
import com.biddingagency.domain.event.SignupApprovalRequestedEvent;
import com.biddingagency.domain.event.SignupDecidedEvent;
import com.biddingagency.domain.member.AuthError;
import com.biddingagency.domain.member.AuthFlowException;
import com.biddingagency.domain.member.MembershipError;
import com.biddingagency.domain.member.MembershipException;
import com.biddingagency.domain.member.entity.BusinessReadStatus;
import com.biddingagency.domain.member.entity.BusinessRegistrationCheck;
import com.biddingagency.domain.member.entity.BusinessRegistrationCheck.ReadValues;
import com.biddingagency.domain.member.entity.DocumentCategory;
import com.biddingagency.domain.member.entity.EmailCodePurpose;
import com.biddingagency.domain.member.entity.EmailVerificationCode;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.MemberApprovalStatus;
import com.biddingagency.domain.member.entity.MemberDocument;
import com.biddingagency.domain.member.entity.MemberSocialAccount;
import com.biddingagency.domain.member.entity.NtsResult;
import com.biddingagency.domain.member.entity.SignupCheckReason;
import com.biddingagency.domain.member.entity.SignupDecision;
import com.biddingagency.domain.member.entity.SnsProvider;
import com.biddingagency.domain.member.repository.BusinessRegistrationCheckRepository;
import com.biddingagency.domain.member.repository.EmailVerificationCodeRepository;
import com.biddingagency.domain.member.repository.MemberConsentRepository;
import com.biddingagency.domain.member.repository.MemberDocumentRepository;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.member.repository.MemberSocialAccountRepository;
import com.biddingagency.domain.member.repository.SnsTicketRepository;
import com.biddingagency.domain.setting.service.SystemSettingService;
import com.biddingagency.integration.notification.BpNotificationClient;
import com.biddingagency.integration.nts.NtsBusinessClient;
import com.biddingagency.integration.nts.NtsBusinessClient.NtsCheck;
import com.biddingagency.integration.registration.RegistrationReaderClient;
import com.biddingagency.integration.registration.RegistrationReaderClient.Registration;
import com.biddingagency.integration.storage.StorageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * TC-AUTH-046 ~ 050, 053 ~ 064, 066, 067: 사업자등록증 확인과 가입 승인 (CR-228, BIZ-174 ~ BIZ-176, POL-049).
 * 줄을 잡고 다시 읽는 것과 커밋된 뒤의 값이 판정을 정하므로 저장소와 트랜잭션은 실제 DB 를 쓴다.
 * 저장 시각은 JPA 가 지금 시각으로 넣으므로 시계는 지금에서 앞으로 민다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SignupVerificationFlowTest {

    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final String EMAIL = "signup-check@example.com";
    private static final String NUMBER = "1234567890";
    private static final LocalDate OPENED = LocalDate.of(2020, 3, 1);
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final NtsCheck NTS_OK = new NtsCheck(NtsResult.MATCHED, "01");
    private static final ReadValues READ_OK = new ReadValues(true, NUMBER, "한빛환경", "김민수", OPENED, "경기도 가상시 시험로 1");

    @Autowired
    private BusinessRegistrationCheckRepository checkRepository;
    @Autowired
    private EmailVerificationCodeRepository codeRepository;
    @Autowired
    private MemberRepository memberRepository;
    @Autowired
    private MemberConsentRepository consentRepository;
    @Autowired
    private MemberDocumentRepository documentRepository;
    @Autowired
    private MemberSocialAccountRepository socialAccountRepository;
    @Autowired
    private SnsTicketRepository ticketRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final StorageService storage = mock(StorageService.class);
    private final NtsBusinessClient nts = mock(NtsBusinessClient.class);
    private final RegistrationReaderClient readerClient = mock(RegistrationReaderClient.class);
    private final List<Object> events = new ArrayList<>();

    private TransactionTemplate tx;
    private BusinessRegistrationCheckService checks;
    private SignupVerificationService signup;
    private SignupApprovalService approval;
    private BusinessRegistrationReader reader;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        given(storage.store(anyString(), anyString(), any(byte[].class)))
                .willAnswer(i -> i.getArgument(0) + "/" + i.getArgument(1));
        given(nts.validate(any(), any(), any())).willReturn(NTS_OK);
        startAt(Duration.ZERO);
        verifiedCode(EMAIL, Duration.ZERO);
    }

    @AfterEach
    void clean() {
        checkRepository.deleteAll();
        codeRepository.deleteAll();
        documentRepository.deleteAll();
        consentRepository.deleteAll();
        socialAccountRepository.deleteAll();
        memberRepository.deleteAll();
    }

    /** 지금부터 later 만큼 지난 때의 서버 */
    private void startAt(Duration later) {
        Clock clock = Clock.offset(Clock.system(ZONE), later);
        AuthPolicy policy = new AuthPolicy(mock(SystemSettingService.class));
        EmailCodeService codes = new EmailCodeService(codeRepository, memberRepository,
                mock(BpNotificationClient.class), policy, clock);
        MemberService members = new MemberService(memberRepository, consentRepository, new BCryptPasswordEncoder(4),
                codes, clock);
        SnsAuthService sns = new SnsAuthService(socialAccountRepository, ticketRepository, memberRepository, members,
                codes, policy, clock);
        MemberDocumentService documents = new MemberDocumentService(documentRepository, memberRepository, storage);
        checks = new BusinessRegistrationCheckService(checkRepository, codes, sns, storage, policy, events::add, tx, clock);
        signup = new SignupVerificationService(checks, checkRepository, memberRepository, members, sns, documents, nts,
                policy, events::add, clock, transactionManager);
        approval = new SignupApprovalService(checkRepository, memberRepository, consentRepository, documentRepository,
                socialAccountRepository, storage, nts, events::add, tx, clock);
        reader = new BusinessRegistrationReader(checkRepository, signup, documents, storage, readerClient, Runnable::run, clock);
    }

    private void verifiedCode(String email, Duration later) {
        LocalDateTime at = LocalDateTime.now(ZONE).plus(later);
        EmailVerificationCode code = EmailVerificationCode.builder()
                .email(email).purpose(EmailCodePurpose.SIGNUP).codeHash("h").attempts(0)
                .createdAt(at.minusMinutes(2)).expiresAt(at.plusMinutes(8)).build();
        code.markVerified(at.minusMinutes(1));
        codeRepository.save(code);
    }

    private static MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("file", name, "application/octet-stream", content.getBytes(StandardCharsets.ISO_8859_1));
    }

    /** 가입 화면처럼 트랜잭션 하나로 올린다 */
    private String upload(String email, MockMultipartFile file) {
        return tx.execute(status -> checks.upload(email, null, file)).checkToken();
    }

    private String uploadPdf() {
        return upload(EMAIL, file("등록증.pdf", "%PDF-1.4"));
    }

    private AuthError uploadError(String email, MockMultipartFile file) {
        return catchThrowableOfType(() -> upload(email, file), AuthFlowException.class).getError();
    }

    private String uploadAndRead(ReadValues values) {
        String token = uploadPdf();
        signup.finishRead(check().getId(), values);
        return token;
    }

    private BusinessRegistrationCheck check() {
        return checkRepository.findAll().get(0);
    }

    private Member register(String token, boolean requestApproval) {
        return register(EMAIL, "123-45-67890", token, requestApproval);
    }

    private Member registerAt(String address) {
        return register(EMAIL, "123-45-67890", uploadAndRead(READ_OK), false, address);
    }

    private Member register(String email, String number, String token, boolean requestApproval) {
        return register(email, number, token, requestApproval, null);
    }

    private Member register(String email, String number, String token, boolean requestApproval, String address) {
        return signup.register(
                new SignupVerificationService.EmailSignup(email, "password-1", "한빛환경", "김민수", "010-1234-5678",
                        address, number, true, true, false),
                new SignupVerificationService.Proof(token, " 김민수 ", OPENED, requestApproval));
    }

    private AuthFlowException registerError(String token) {
        return catchThrowableOfType(() -> register(token, false), AuthFlowException.class);
    }

    private UUID pendingMember() {
        given(nts.validate(any(), any(), any())).willReturn(new NtsCheck(NtsResult.MISMATCHED, null));
        UUID id = register(uploadAndRead(READ_OK), true).getId();
        events.clear();
        return id;
    }

    private <T> List<T> sent(Class<T> type) {
        return events.stream().filter(type::isInstance).map(type::cast).toList();
    }

    @Test
    @DisplayName("TC-AUTH-046 올리기_인증마친이메일_확인번호와읽기시작")
    void 올리기_읽기시작() {
        String token = uploadPdf();

        assertThat(token).isNotBlank();
        assertThat(check().getReadStatus()).isEqualTo(BusinessReadStatus.READING);
        assertThat(sent(BusinessCheckUploadedEvent.class))
                .containsExactly(new BusinessCheckUploadedEvent(check().getId()));
    }

    @Test
    @DisplayName("TC-AUTH-047 올리기_인증안한이메일_거부")
    void 올리기_인증안한이메일_거부() {
        AuthError none = uploadError("nobody@example.com", file("a.pdf", "%PDF"));
        startAt(Duration.ofMinutes(31));
        AuthError late = uploadError(EMAIL, file("a.pdf", "%PDF"));

        assertThat(List.of(none, late)).containsOnly(AuthError.EMAIL_NOT_VERIFIED);
        assertThat(checkRepository.count()).isZero();
        assertThat(events).isEmpty();
    }

    static Stream<Arguments> 받지않는파일() {
        String tooLarge = "%PDF" + "x".repeat(10 * 1024 * 1024);
        return Stream.of(
                Arguments.of("내용이 html 인 png", file("a.png", "<html></html>"), AuthError.BUSINESS_FILE_INVALID),
                Arguments.of("heic", file("a.heic", "ftypheic"), AuthError.BUSINESS_FILE_INVALID),
                Arguments.of("내용이 PDF 인 png", file("a.png", "%PDF"), AuthError.BUSINESS_FILE_INVALID),
                Arguments.of("빈 파일", file("a.pdf", ""), AuthError.BUSINESS_FILE_INVALID),
                Arguments.of("10MB 초과", file("a.pdf", tooLarge), AuthError.BUSINESS_FILE_TOO_LARGE));
    }

    @ParameterizedTest(name = "TC-AUTH-048 올리기_형식과크기_거부 {0}")
    @MethodSource("받지않는파일")
    void 올리기_형식과크기_거부(String name, MockMultipartFile file, AuthError expected) {
        assertThat(uploadError(EMAIL, file)).isEqualTo(expected);
    }

    @Test
    @DisplayName("TC-AUTH-049 올리기_하루횟수초과_거부")
    void 올리기_하루횟수초과_거부() {
        for (int i = 0; i < 5; i++) {
            uploadPdf();
        }
        AuthError today = uploadError(EMAIL, file("a.pdf", "%PDF"));
        startAt(Duration.ofDays(1));
        verifiedCode(EMAIL, Duration.ofDays(1));

        assertThat(today).isEqualTo(AuthError.BUSINESS_CHECK_DAILY_LIMIT);
        assertThat(uploadPdf()).isNotBlank();
    }

    @Test
    @DisplayName("TC-AUTH-050 확인번호_해시만저장")
    void 확인번호_해시만저장() {
        String token = uploadPdf();

        assertThat(check().getTokenHash()).isNotEqualTo(token);
        assertThat(checks.find(token).getId()).isEqualTo(check().getId());
        assertThat(catchThrowableOfType(() -> checks.find(check().getTokenHash()), AuthFlowException.class).getError())
                .isEqualTo(AuthError.BUSINESS_CHECK_EXPIRED);
    }

    @Test
    @DisplayName("TC-AUTH-053 읽기결과_빈값과공동대표")
    void 읽기결과_빈값과공동대표() {
        given(readerClient.read(any(), any())).willReturn(
                new Registration(true, "한빛환경", "123-45-67890", List.of("김민수", "이영희"), "", "경기도 가상시 시험로 1, 2층"));
        String token = uploadPdf();

        reader.read(check().getId());

        BusinessRegistrationCheck read = checks.find(token);
        assertThat(read.getReadStatus()).isEqualTo(BusinessReadStatus.READ);
        assertThat(read.getReadRepresentativeName()).isEqualTo("김민수");
        assertThat(read.getReadOpenedOn()).isNull();
        assertThat(read.getReadBusinessNumber()).isEqualTo(NUMBER);
        assertThat(read.getReadAddress()).isEqualTo("경기도 가상시 시험로 1, 2층");
    }

    @ParameterizedTest(name = "TC-AUTH-071 가입_주소저장 주소={0}")
    @CsvSource(value = {"' 경기도 가상시 시험로 1 ', 경기도 가상시 시험로 1", "'', NULL"}, nullValues = "NULL")
    void 가입_주소저장(String address, String saved) {
        given(nts.validate(any(), any(), any())).willReturn(NTS_OK);

        Member member = registerAt(address);

        assertThat(member.getApprovalStatus()).isEqualTo(MemberApprovalStatus.APPROVED);
        assertThat(memberRepository.findByEmail(EMAIL).orElseThrow().getAddress()).isEqualTo(saved);
    }

    @ParameterizedTest(name = "TC-AUTH-054 읽기_성공과실패 성공={0}")
    @ValueSource(booleans = {true, false})
    void 읽기_성공과실패(boolean success) {
        byte[] content = "%PDF-1.4".getBytes(StandardCharsets.UTF_8);
        given(storage.load(any())).willReturn(content);
        if (success) {
            given(readerClient.read(any(), any())).willReturn(new Registration(true, "", "", List.of(), "", ""));
        } else {
            given(readerClient.read(any(), any())).willThrow(new ResourceAccessException("연결 안 됨"));
        }
        uploadPdf();

        reader.read(check().getId());

        verify(readerClient).read(content, "application/pdf");
        assertThat(check().getReadStatus()).isEqualTo(success ? BusinessReadStatus.READ : BusinessReadStatus.FAILED);
    }

    @Test
    @DisplayName("TC-AUTH-055 조건모두채움_바로가입")
    void 조건모두채움_바로가입() {
        Member member = register(uploadAndRead(READ_OK), false);

        assertThat(member.getApprovalStatus()).isEqualTo(MemberApprovalStatus.APPROVED);
        assertThat(check().getDecision()).isEqualTo(SignupDecision.AUTO_APPROVED);
        assertThat(check().getStorageUrl()).isNull();
        assertThat(documentRepository.findFirstByMemberIdAndCategory(member.getId(), DocumentCategory.BUSINESS_REGISTRATION))
                .map(MemberDocument::getStorageUrl).hasValue("signup-checks/" + check().getId() + "/등록증.pdf");
        assertThat(sent(SignupDecidedEvent.class)).isEmpty();
    }

    static Stream<Arguments> 어긴조건() {
        return Stream.of(
                Arguments.of(SignupCheckReason.NOT_CERTIFICATE, new ReadValues(false, NUMBER, null, null, null, null), NTS_OK),
                Arguments.of(SignupCheckReason.UNREADABLE, new ReadValues(true, null, null, null, null, null), NTS_OK),
                Arguments.of(SignupCheckReason.UNREADABLE, null, NTS_OK),
                Arguments.of(SignupCheckReason.NUMBER_DIFFERENT, new ReadValues(true, "9999999999", null, null, null, null), NTS_OK),
                Arguments.of(SignupCheckReason.NTS_UNAVAILABLE, READ_OK, NtsCheck.UNAVAILABLE),
                Arguments.of(SignupCheckReason.NTS_MISMATCH, READ_OK, new NtsCheck(NtsResult.MISMATCHED, null)),
                Arguments.of(SignupCheckReason.BUSINESS_SUSPENDED, READ_OK, new NtsCheck(NtsResult.MATCHED, "02")),
                Arguments.of(SignupCheckReason.BUSINESS_CLOSED, READ_OK, new NtsCheck(NtsResult.MATCHED, "03")));
    }

    @ParameterizedTest(name = "TC-AUTH-056 조건하나씩빠짐_이유코드 {0}")
    @MethodSource("어긴조건")
    void 조건하나씩빠짐_이유코드(SignupCheckReason expected, ReadValues read, NtsCheck answer) {
        given(nts.validate(any(), any(), any())).willReturn(answer);

        AuthFlowException error = registerError(uploadAndRead(read));

        assertThat(error.getError()).isEqualTo(AuthError.BUSINESS_NOT_VERIFIED);
        assertThat(error.getDetails()).isEqualTo(Map.of("reasons", List.of(expected.name())));
        assertThat(memberRepository.count()).isZero();
        assertThat(codeRepository.findAll().get(0).getConsumedAt()).isNull();
    }

    @Test
    @DisplayName("TC-AUTH-056 읽는중_이유코드READING")
    void 읽는중_이유코드() {
        assertThat(registerError(uploadPdf()).getDetails()).isEqualTo(Map.of("reasons", List.of("READING")));
    }

    @Test
    @DisplayName("TC-AUTH-057 이유여러개_정한순서")
    void 이유여러개_정한순서() {
        given(nts.validate(any(), any(), any())).willReturn(new NtsCheck(NtsResult.MATCHED, "03"));

        AuthFlowException error = registerError(uploadAndRead(new ReadValues(true, "9999999999", null, null, null, null)));

        assertThat(error.getDetails()).isEqualTo(Map.of("reasons", List.of("NUMBER_DIFFERENT", "BUSINESS_CLOSED")));
    }

    @Test
    @DisplayName("TC-AUTH-058 재기동_끊긴읽기_FAILED")
    void 재기동_끊긴읽기_FAILED() {
        register(uploadPdf(), true);

        reader.failInterruptedBefore(Instant.now().plusSeconds(1));

        assertThat(check().getReadStatus()).isEqualTo(BusinessReadStatus.FAILED);
        assertThat(sent(SignupApprovalRequestedEvent.class)).singleElement()
                .extracting(SignupApprovalRequestedEvent::getReasons).isEqualTo(List.of(SignupCheckReason.UNREADABLE));
    }

    @Test
    @DisplayName("TC-AUTH-058 재기동뒤올린것_읽는중그대로")
    void 재기동뒤올린것_읽는중그대로() {
        uploadPdf();

        reader.failInterruptedBefore(Instant.now().minusSeconds(60));

        assertThat(check().getReadStatus()).isEqualTo(BusinessReadStatus.READING);
    }

    @Test
    @DisplayName("TC-AUTH-059 확인번호_없음과만료와사용됨")
    void 확인번호_없음과만료와사용됨() {
        String token = uploadAndRead(READ_OK);
        AuthError none = registerError(" ").getError();
        verifiedCode("other@example.com", Duration.ZERO);
        AuthError others = catchThrowableOfType(() -> register("other@example.com", NUMBER, token, false),
                AuthFlowException.class).getError();
        startAt(Duration.ofHours(25));
        verifiedCode(EMAIL, Duration.ofHours(25));
        AuthError late = registerError(token).getError();
        startAt(Duration.ZERO);
        register(token, false);
        verifiedCode("other@example.com", Duration.ZERO);
        AuthError used = catchThrowableOfType(() -> register("other@example.com", NUMBER, token, false),
                AuthFlowException.class).getError();

        assertThat(none).isEqualTo(AuthError.BUSINESS_CHECK_REQUIRED);
        assertThat(List.of(others, late, used)).containsOnly(AuthError.BUSINESS_CHECK_EXPIRED);
    }

    @Test
    @DisplayName("TC-AUTH-060 조회횟수초과_국세청안부름")
    void 조회횟수초과_국세청안부름() {
        String token = uploadAndRead(new ReadValues(true, "9999999999", null, null, null, null));
        for (int i = 0; i < 10; i++) {
            registerError(token);
        }
        clearInvocations(nts);

        AuthFlowException error = registerError(token);
        Member member = register(token, true);

        verify(nts, never()).validate(any(), any(), any());
        assertThat(error.getDetails()).isEqualTo(Map.of("reasons", List.of("NUMBER_DIFFERENT", "NTS_UNAVAILABLE")));
        assertThat(member.isPendingApproval()).isTrue();
    }

    @Test
    @DisplayName("TC-AUTH-061 승인대기신청_PENDING과관리자알림")
    void 승인대기신청() {
        given(nts.validate(any(), any(), any())).willReturn(new NtsCheck(NtsResult.MISMATCHED, null));

        Member member = register(uploadAndRead(READ_OK), true);

        assertThat(member.getApprovalStatus()).isEqualTo(MemberApprovalStatus.PENDING);
        assertThat(documentRepository.findByMemberIdOrderByCreatedAtDesc(member.getId())).hasSize(1);
        assertThat(check().getDecision()).isNull();
        assertThat(sent(SignupApprovalRequestedEvent.class)).singleElement()
                .extracting(SignupApprovalRequestedEvent::getReasons).isEqualTo(List.of(SignupCheckReason.NTS_MISMATCH));
    }

    @Test
    @DisplayName("TC-AUTH-062 읽는중신청_번호같음_자동승인")
    void 읽는중신청_번호같음_자동승인() {
        UUID memberId = register(uploadPdf(), true).getId();
        assertThat(sent(SignupApprovalRequestedEvent.class)).isEmpty();

        signup.finishRead(check().getId(), READ_OK);

        assertThat(memberRepository.findById(memberId)).map(Member::getApprovalStatus)
                .hasValue(MemberApprovalStatus.APPROVED);
        assertThat(check().getDecision()).isEqualTo(SignupDecision.AUTO_APPROVED);
        assertThat(sent(SignupDecidedEvent.class)).singleElement().extracting(SignupDecidedEvent::isApproved).isEqualTo(true);
        assertThat(sent(SignupApprovalRequestedEvent.class)).isEmpty();
    }

    @Test
    @DisplayName("TC-AUTH-062 읽는중신청_번호다름_관리자알림")
    void 읽는중신청_번호다름_관리자알림() {
        UUID memberId = register(uploadPdf(), true).getId();

        signup.finishRead(check().getId(), new ReadValues(true, "9999999999", null, null, null, null));

        assertThat(memberRepository.findById(memberId)).map(Member::isPendingApproval).hasValue(true);
        assertThat(sent(SignupDecidedEvent.class)).isEmpty();
        assertThat(sent(SignupApprovalRequestedEvent.class)).hasSize(1);
    }

    @Test
    @DisplayName("TC-AUTH-063 동시처리_먼저저장된것만")
    void 동시처리_먼저저장된것만() {
        UUID memberId = register(uploadPdf(), true).getId();
        approval.approve(memberId, ADMIN_ID);
        events.clear();

        List<Throwable> errors = List.of(catchThrowable(() -> approval.approve(memberId, ADMIN_ID)),
                catchThrowable(() -> approval.reject(memberId, "사유", ADMIN_ID)),
                catchThrowable(() -> approval.recheck(memberId)));
        signup.finishRead(check().getId(), READ_OK);

        assertThat(errors).allSatisfy(e -> assertThat(((MembershipException) e).getError())
                .isEqualTo(MembershipError.SIGNUP_ALREADY_DECIDED));
        assertThat(check().getDecision()).isEqualTo(SignupDecision.APPROVED);
        assertThat(check().getDecidedBy()).isEqualTo(ADMIN_ID);
        assertThat(events).isEmpty();
    }

    @Test
    @DisplayName("TC-AUTH-063 국세청재조회_맞음이어도승인상태그대로")
    void 재조회_승인상태그대로() {
        UUID memberId = pendingMember();
        given(nts.validate(NUMBER, "김민수", OPENED)).willReturn(NTS_OK);

        SignupApprovalService.View view = approval.recheck(memberId);

        assertThat(view.approvalStatus()).isEqualTo(MemberApprovalStatus.PENDING);
        assertThat(view.reasons()).isEmpty();
        assertThat(view.nts().result()).isEqualTo(NtsResult.MATCHED);
    }

    @Test
    @DisplayName("TC-AUTH-064 승인대기회원_고객알림대상아님")
    void 승인대기회원_고객알림대상아님() {
        pendingMember();

        assertThat(memberRepository.findByRoleAndApprovalStatus(Member.Role.CUSTOMER, MemberApprovalStatus.APPROVED))
                .isEmpty();
    }

    @Test
    @DisplayName("TC-AUTH-066 반려_회원과파일삭제_기록남김")
    void 반려_회원과파일삭제_기록남김() {
        UUID memberId = pendingMember();
        String file = documentRepository.findByMemberIdOrderByCreatedAtDesc(memberId).get(0).getStorageUrl();
        socialAccountRepository.save(MemberSocialAccount.builder().memberId(memberId).provider(SnsProvider.KAKAO)
                .providerUserId("1").createdAt(LocalDateTime.now()).build());

        approval.reject(memberId, " 휴업 중인 사업자입니다 ", ADMIN_ID);

        assertThat(memberRepository.count() + consentRepository.count() + documentRepository.count()
                + socialAccountRepository.count()).isZero();
        verify(storage).delete(file);
        assertThat(check()).usingRecursiveComparison().ignoringFields("createdAt", "updatedAt", "decidedAt",
                "readFinishedAt", "ntsCheckedAt").isEqualTo(rejectedRow(check()));
        assertThat(check().getDecidedAt()).isNotNull();
        assertThat(sent(SignupDecidedEvent.class)).singleElement()
                .satisfies(e -> assertThat(List.of(e.getEmail(), e.getReason())).containsExactly(EMAIL, "휴업 중인 사업자입니다"));
    }

    /** 반려한 줄에 남아야 하는 값만 채운 줄. 나머지는 비어 있어야 한다 */
    private static BusinessRegistrationCheck rejectedRow(BusinessRegistrationCheck saved) {
        BusinessRegistrationCheck row = BusinessRegistrationCheck.builder()
                .tokenHash(saved.getTokenHash()).readStatus(BusinessReadStatus.READ)
                .inputBusinessNumber(NUMBER).ntsResult(NtsResult.MISMATCHED).ntsAttempts(1).reasons("NTS_MISMATCH")
                .decision(SignupDecision.REJECTED).decisionReason("휴업 중인 사업자입니다").decidedBy(ADMIN_ID).build();
        ReflectionTestUtils.setField(row, "id", saved.getId());
        return row;
    }

    @Test
    @DisplayName("TC-AUTH-066 반려뒤같은이메일_다시가입됨")
    void 반려뒤같은이메일_다시가입됨() {
        approval.reject(pendingMember(), "사유", ADMIN_ID);
        checkRepository.deleteAll();
        verifiedCode(EMAIL, Duration.ZERO);
        given(nts.validate(any(), any(), any())).willReturn(NTS_OK);

        assertThat(register(uploadAndRead(READ_OK), false).getApprovalStatus()).isEqualTo(MemberApprovalStatus.APPROVED);
    }

    @Test
    @DisplayName("TC-AUTH-067 보관시간지난확인_파일과기록삭제")
    void 보관시간지난확인_파일과기록삭제() {
        UUID rejected = pendingMember();
        approval.reject(rejected, "사유", ADMIN_ID);
        UUID rejectedCheck = check().getId();
        given(nts.validate(any(), any(), any())).willReturn(NTS_OK);
        verifiedCode(EMAIL, Duration.ZERO);
        String used = uploadPdf();
        UUID joinedCheck = checks.find(used).getId();
        signup.finishRead(joinedCheck, READ_OK);
        register(used, false);
        verifiedCode("left@example.com", Duration.ZERO);
        UUID leftCheck = checks.find(upload("left@example.com", file("남은.pdf", "%PDF"))).getId();

        checks.sweep();
        assertThat(checkRepository.existsById(leftCheck)).isTrue();
        startAt(Duration.ofHours(25));
        checks.sweep();

        assertThat(checkRepository.findAll()).extracting(BusinessRegistrationCheck::getId)
                .containsExactlyInAnyOrder(rejectedCheck, joinedCheck);
        verify(storage).delete("signup-checks/" + leftCheck + "/남은.pdf");
    }
}
