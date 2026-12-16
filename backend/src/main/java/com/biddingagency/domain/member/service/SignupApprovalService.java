package com.biddingagency.domain.member.service;

import com.biddingagency.domain.event.SignupDecidedEvent;
import com.biddingagency.domain.member.MembershipError;
import com.biddingagency.domain.member.MembershipException;
import com.biddingagency.domain.member.entity.BusinessReadStatus;
import com.biddingagency.domain.member.entity.BusinessRegistrationCheck;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.MemberApprovalStatus;
import com.biddingagency.domain.member.entity.MemberDocument;
import com.biddingagency.domain.member.entity.NtsResult;
import com.biddingagency.domain.member.entity.SignupCheckReason;
import com.biddingagency.domain.member.entity.SignupDecision;
import com.biddingagency.domain.member.repository.BusinessRegistrationCheckRepository;
import com.biddingagency.domain.member.repository.MemberConsentRepository;
import com.biddingagency.domain.member.repository.MemberDocumentRepository;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.member.repository.MemberSocialAccountRepository;
import com.biddingagency.integration.nts.NtsBusinessClient;
import com.biddingagency.integration.nts.NtsBusinessClient.NtsCheck;
import com.biddingagency.integration.storage.StorageService;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * 관리자의 가입 확인 보기, 국세청 재조회, 승인과 반려 (CR-228, BID-ADMIN-007, BIZ-175).
 * 승인과 반려는 한 번만 되고 되돌리지 않는다. 확인 줄을 잡고 처리해 두 관리자가 함께 눌러도 먼저 저장된 것만 남는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SignupApprovalService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final BusinessRegistrationCheckRepository checkRepository;
    private final MemberRepository memberRepository;
    private final MemberConsentRepository memberConsentRepository;
    private final MemberDocumentRepository memberDocumentRepository;
    private final MemberSocialAccountRepository socialAccountRepository;
    private final StorageService storageService;
    private final NtsBusinessClient ntsClient;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Values(String businessRegistrationNumber, String companyName, String representativeName,
                         LocalDate openedOn) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Read(BusinessReadStatus status, Boolean certificate, String businessRegistrationNumber,
                       String companyName, String representativeName, LocalDate openedOn) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Nts(NtsResult result, String businessStatus, String checkedAt) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record View(MemberApprovalStatus approvalStatus, List<SignupCheckReason> reasons, Values input, Read read,
                       Nts nts, SignupDecision decision, String decidedByEmail, String decidedAt, String requestedAt) {
    }

    @Transactional(readOnly = true)
    public View view(UUID memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MembershipException(MembershipError.MEMBER_NOT_FOUND));
        BusinessRegistrationCheck check = checkRepository.findByMemberId(memberId)
                .orElseThrow(() -> new MembershipException(MembershipError.SIGNUP_CHECK_NOT_FOUND));
        return toView(member, check);
    }

    /** 고객이 넣은 값으로 국세청을 다시 조회한다. 결과만 바꾸고 승인은 관리자가 한다 */
    public View recheck(UUID memberId) {
        Asked asked = transactionTemplate.execute(status -> {
            BusinessRegistrationCheck check = lockWaiting(memberId);
            return new Asked(check.getInputBusinessNumber(), check.getInputRepresentativeName(), check.getInputOpenedOn());
        });
        NtsCheck nts = ntsClient.validate(asked.businessNumber(), asked.representativeName(), asked.openedOn());
        return transactionTemplate.execute(status -> {
            BusinessRegistrationCheck check = lockWaiting(memberId);
            check.recordNts(nts.result(), nts.businessStatus(), LocalDateTime.now(clock));
            check.judge();
            return toView(memberRepository.findById(memberId).orElseThrow(), check);
        });
    }

    private record Asked(String businessNumber, String representativeName, LocalDate openedOn) {
    }

    public void approve(UUID memberId, UUID adminId) {
        transactionTemplate.executeWithoutResult(status -> {
            BusinessRegistrationCheck check = lockWaiting(memberId);
            Member member = lockMember(memberId);
            LocalDateTime now = LocalDateTime.now(clock);
            member.approve();
            check.approve(SignupDecision.APPROVED, adminId, now);
            eventPublisher.publishEvent(new SignupDecidedEvent(memberId, member.getEmail(), member.getCompanyName(),
                    true, null, adminId, now));
            log.info("[signup-check] admin {} approved member {}", adminId, memberId);
        });
    }

    public void reject(UUID memberId, String rawReason, UUID adminId) {
        String reason = rawReason == null ? "" : rawReason.trim();
        if (reason.isEmpty()) {
            throw new MembershipException(MembershipError.SIGNUP_REJECT_REASON_REQUIRED);
        }
        List<String> files = transactionTemplate.execute(status -> {
            BusinessRegistrationCheck check = lockWaiting(memberId);
            Member member = lockMember(memberId);
            LocalDateTime now = LocalDateTime.now(clock);
            String email = member.getEmail();
            String companyName = member.getCompanyName();
            check.reject(reason, adminId, now);
            List<String> urls = deleteMember(member);
            eventPublisher.publishEvent(new SignupDecidedEvent(memberId, email, companyName, false, reason, adminId, now));
            log.info("[signup-check] admin {} rejected signup {}", adminId, check.getId());
            return urls;
        });
        files.forEach(this::deleteFile);
    }

    /** 같은 이메일로 다시 가입할 수 있도록 회원과 딸린 기록을 지운다. 지울 파일의 자리를 돌려준다 */
    private List<String> deleteMember(Member member) {
        UUID memberId = member.getId();
        List<MemberDocument> documents = memberDocumentRepository.findByMemberIdOrderByCreatedAtDesc(memberId);
        memberDocumentRepository.deleteAll(documents);
        socialAccountRepository.deleteAll(socialAccountRepository.findByMemberId(memberId));
        memberConsentRepository.deleteAll(memberConsentRepository.findByMemberIdOrderByAgreedAtDesc(memberId));
        // 회원을 가리키는 줄이 먼저 지워져야 외래 키에 걸리지 않는다
        memberRepository.flush();
        memberRepository.delete(member);
        return documents.stream().map(MemberDocument::getStorageUrl).toList();
    }

    private void deleteFile(String storageUrl) {
        try {
            storageService.delete(storageUrl);
        } catch (RuntimeException e) {
            log.error("[signup-check] 반려한 신청의 파일을 지우지 못함: {}", storageUrl, e);
        }
    }

    /** 처리할 수 있는 신청이면 확인 줄을 잡아 돌려준다. 다른 관리자가 먼저 처리했으면 SIGNUP_ALREADY_DECIDED */
    private BusinessRegistrationCheck lockWaiting(UUID memberId) {
        UUID checkId = checkRepository.findIdByMemberId(memberId).orElse(null);
        if (checkId == null) {
            throw new MembershipException(memberRepository.existsById(memberId)
                    ? MembershipError.SIGNUP_ALREADY_DECIDED : MembershipError.MEMBER_NOT_FOUND);
        }
        return checkRepository.findByIdForUpdate(checkId)
                .filter(c -> c.getDecision() == null)
                .orElseThrow(() -> new MembershipException(MembershipError.SIGNUP_ALREADY_DECIDED));
    }

    private Member lockMember(UUID memberId) {
        return memberRepository.findByIdForUpdate(memberId)
                .orElseThrow(() -> new MembershipException(MembershipError.MEMBER_NOT_FOUND));
    }

    private View toView(Member member, BusinessRegistrationCheck check) {
        String decidedBy = check.getDecidedBy() == null ? null
                : memberRepository.findById(check.getDecidedBy()).map(Member::getEmail).orElse(null);
        return new View(member.getApprovalStatus(), check.getReasonList(),
                new Values(check.getInputBusinessNumber(), member.getCompanyName(),
                        check.getInputRepresentativeName(), check.getInputOpenedOn()),
                new Read(check.getReadStatus(), check.getReadIsCertificate(), check.getReadBusinessNumber(),
                        check.getReadCompanyName(), check.getReadRepresentativeName(), check.getReadOpenedOn()),
                new Nts(check.getNtsResult(), check.getNtsBusinessStatus(), format(check.getNtsCheckedAt())),
                check.getDecision(), decidedBy, format(check.getDecidedAt()), format(member.getCreatedAt()));
    }

    private static String format(LocalDateTime t) {
        return t == null ? null : t.format(FMT);
    }
}
