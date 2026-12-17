package com.biddingagency.domain.member.service;

import com.biddingagency.domain.event.SignupApprovalRequestedEvent;
import com.biddingagency.domain.event.SignupDecidedEvent;
import com.biddingagency.domain.member.AuthError;
import com.biddingagency.domain.member.AuthFlowException;
import com.biddingagency.domain.member.entity.BusinessReadStatus;
import com.biddingagency.domain.member.entity.BusinessRegistrationCheck;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.MemberApprovalStatus;
import com.biddingagency.domain.member.entity.SignupCheckReason;
import com.biddingagency.domain.member.entity.SignupDecision;
import com.biddingagency.domain.member.repository.BusinessRegistrationCheckRepository;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.integration.nts.NtsBusinessClient;
import com.biddingagency.integration.nts.NtsBusinessClient.NtsCheck;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * 사업자등록증 확인을 거친 가입 (CR-228, BID-AUTH-011, BIZ-174, BIZ-175).
 *
 * 등록증에서 읽은 번호와 국세청 조회가 모두 맞으면 바로 가입시키고, 아니면 이유를 알린다.
 * 고객이 관리자 확인을 신청하면 승인 대기 회원을 만든다.
 * 국세청이 느려도 DB 줄을 잡고 있지 않도록 조회는 트랜잭션 밖에서 한다.
 */
@Slf4j
@Service
public class SignupVerificationService {

    private static final List<SignupCheckReason> READING_ONLY = List.of(SignupCheckReason.READING);

    private final BusinessRegistrationCheckService checkService;
    private final BusinessRegistrationCheckRepository checkRepository;
    private final MemberRepository memberRepository;
    private final MemberService memberService;
    private final SnsAuthService snsAuthService;
    private final MemberDocumentService memberDocumentService;
    private final NtsBusinessClient ntsClient;
    private final AuthPolicy policy;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate newTx;

    public SignupVerificationService(BusinessRegistrationCheckService checkService,
                                     BusinessRegistrationCheckRepository checkRepository,
                                     MemberRepository memberRepository, MemberService memberService,
                                     SnsAuthService snsAuthService, MemberDocumentService memberDocumentService,
                                     NtsBusinessClient ntsClient, AuthPolicy policy,
                                     ApplicationEventPublisher eventPublisher, Clock clock,
                                     PlatformTransactionManager transactionManager) {
        this.checkService = checkService;
        this.checkRepository = checkRepository;
        this.memberRepository = memberRepository;
        this.memberService = memberService;
        this.snsAuthService = snsAuthService;
        this.memberDocumentService = memberDocumentService;
        this.ntsClient = ntsClient;
        this.policy = policy;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.newTx = new TransactionTemplate(transactionManager);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 가입 요청의 등록증 칸. requestApproval 이면 확인되지 않아도 승인 대기로 신청한다 */
    public record Proof(String checkToken, String representativeName, LocalDate openedOn, boolean requestApproval) {
    }

    public record EmailSignup(String email, String password, String companyName, String contactPerson, String phone,
                              String address, String businessRegistrationNumber,
                              boolean agreeTerms, boolean agreePrivacy, boolean agreeMarketing) {
    }

    /** 돌려준 회원이 승인 대기면 토큰을 주지 않는다 */
    public Member register(EmailSignup signup, Proof proof) {
        memberService.requireRegistrable(signup.email());
        return verify(signup.email(), signup.businessRegistrationNumber(), proof,
                status -> memberService.register(signup.email(), signup.password(), signup.companyName(),
                        signup.contactPerson(), signup.phone(), signup.address(), signup.businessRegistrationNumber(),
                        signup.agreeTerms(), signup.agreePrivacy(), signup.agreeMarketing(), status));
    }

    public Member registerSns(SnsAuthService.RegisterCommand signup, Proof proof) {
        snsAuthService.requireRegistrable(signup.ticket(), signup.email());
        return verify(signup.email(), signup.businessRegistrationNumber(), proof,
                status -> snsAuthService.register(signup, status));
    }

    private Member verify(String rawEmail, String rawNumber, Proof proof,
                          Function<MemberApprovalStatus, Member> createMember) {
        if (proof.checkToken() == null || proof.checkToken().isBlank()) {
            throw new AuthFlowException(AuthError.BUSINESS_CHECK_REQUIRED);
        }
        String tokenHash = SnsAuthService.hash(proof.checkToken().trim());
        String email = EmailCodeService.normalize(rawEmail);
        String number = rawNumber.replaceAll("\\D", "");
        String representative = proof.representativeName().trim();

        boolean askNts = Boolean.TRUE.equals(tx.execute(status -> {
            BusinessRegistrationCheck check = lockUsable(tokenHash, email);
            if (check.getNtsAttempts() >= policy.businessCheckNtsAttempts()) {
                return false;
            }
            check.countNtsAttempt();
            return true;
        }));
        NtsCheck nts = askNts ? ntsClient.validate(number, representative, proof.openedOn()) : NtsCheck.UNAVAILABLE;

        Outcome outcome = tx.execute(status -> {
            BusinessRegistrationCheck check = lockUsable(tokenHash, email);
            check.recordInput(number, representative, proof.openedOn());
            check.recordNts(nts.result(), nts.businessStatus(), LocalDateTime.now(clock));
            List<SignupCheckReason> reasons = check.judge();
            if (!reasons.isEmpty() && !proof.requestApproval()) {
                return new Outcome(null, reasons);
            }
            return new Outcome(join(check, reasons, createMember), reasons);
        });
        if (outcome.member() == null) {
            throw new AuthFlowException(AuthError.BUSINESS_NOT_VERIFIED,
                    Map.of("reasons", outcome.reasons().stream().map(Enum::name).toList()));
        }
        return outcome.member();
    }

    private record Outcome(Member member, List<SignupCheckReason> reasons) {
    }

    private Member join(BusinessRegistrationCheck check, List<SignupCheckReason> reasons,
                        Function<MemberApprovalStatus, Member> createMember) {
        LocalDateTime now = LocalDateTime.now(clock);
        Member member = createMember.apply(reasons.isEmpty()
                ? MemberApprovalStatus.APPROVED : MemberApprovalStatus.PENDING);
        check.linkMember(member.getId());
        memberDocumentService.adoptBusinessRegistration(member.getId(), check.getFileName(), check.getFileSize(),
                check.getContentType(), check.handOverFile());
        if (reasons.isEmpty()) {
            check.approve(SignupDecision.AUTO_APPROVED, null, now);
        } else if (!reasons.equals(READING_ONLY)) {
            // 읽는 중이기만 하면 읽기를 마친 뒤 서버가 다시 보고, 그때도 안 되면 관리자에게 알린다
            requestApproval(member, reasons, now);
        }
        log.info("[signup-check] {} member={} reasons={}", check.getId(), member.getId(), reasons);
        return member;
    }

    /**
     * 읽기를 마쳤거나(values) 읽지 못했을 때(null) 부른다.
     * 그 사이 고객이 승인 대기로 신청했고 이유가 읽는 중뿐이었으면 조건을 다시 본다(BIZ-175).
     */
    public void finishRead(UUID checkId, BusinessRegistrationCheck.ReadValues values) {
        newTx.executeWithoutResult(status -> checkRepository.findByIdForUpdate(checkId)
                .filter(c -> c.getReadStatus() == BusinessReadStatus.READING)
                .ifPresent(check -> {
                    LocalDateTime now = LocalDateTime.now(clock);
                    // 반려한 신청에는 사람을 알아볼 값을 다시 남기지 않는다
                    if (values == null || check.getDecision() == SignupDecision.REJECTED) {
                        check.failRead(now);
                    } else {
                        check.finishRead(values, now);
                    }
                    if (check.getMemberId() != null && check.getDecision() == null) {
                        judgeAgain(check, now);
                    }
                }));
    }

    private void judgeAgain(BusinessRegistrationCheck check, LocalDateTime now) {
        boolean waitedOnlyForRead = check.getReasonList().equals(READING_ONLY);
        List<SignupCheckReason> reasons = check.judge();
        if (!waitedOnlyForRead) {
            return;
        }
        Member member = memberRepository.findByIdForUpdate(check.getMemberId()).orElseThrow();
        if (!reasons.isEmpty()) {
            requestApproval(member, reasons, now);
            return;
        }
        member.approve();
        check.approve(SignupDecision.AUTO_APPROVED, null, now);
        eventPublisher.publishEvent(new SignupDecidedEvent(member.getId(), member.getEmail(), member.getCompanyName(),
                true, null, null, now));
        log.info("[signup-check] {} 읽기를 마쳐 자동 승인 member={}", check.getId(), member.getId());
    }

    private void requestApproval(Member member, List<SignupCheckReason> reasons, LocalDateTime now) {
        eventPublisher.publishEvent(new SignupApprovalRequestedEvent(member.getId(), member.getCompanyName(),
                member.getEmail(), reasons, now));
    }

    private BusinessRegistrationCheck lockUsable(String tokenHash, String email) {
        return checkRepository.findByTokenHashForUpdate(tokenHash)
                .filter(checkService::isUsable)
                .filter(c -> email.equals(c.getEmail()))
                .orElseThrow(() -> new AuthFlowException(AuthError.BUSINESS_CHECK_EXPIRED));
    }
}
