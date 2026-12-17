package com.biddingagency.domain.member.service;

import com.biddingagency.domain.member.AuthError;
import com.biddingagency.domain.member.AuthFlowException;
import com.biddingagency.domain.member.EmailAlreadyExistsException;
import com.biddingagency.domain.member.MembershipError;
import com.biddingagency.domain.member.MembershipException;
import com.biddingagency.domain.member.entity.EmailCodePurpose;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.MemberApprovalStatus;
import com.biddingagency.domain.member.entity.MemberConsent;
import com.biddingagency.domain.member.repository.MemberConsentRepository;
import com.biddingagency.domain.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Member service
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberService {

    private final MemberRepository memberRepository;
    private final MemberConsentRepository memberConsentRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailCodeService emailCodeService;
    private final Clock clock;

    /** 현재 약관 버전 (CR-124) — 약관 개정 시 갱신, 동의이력에 기록 */
    private static final String CURRENT_TERMS_VERSION = "2026-12";

    /**
     * Register new member (CUSTOMER role) — CR-124: 법인 필드(사업자번호) + 가입 동의이력 저장.
     * CR-146: 인증번호 확인을 마친 메일만 받고, 그 번호는 이 가입에 쓰고 끝낸다(BIZ-062).
     * CR-228: 등록증 확인은 부르는 쪽(SignupVerificationService)이 마치고 승인 상태를 정해 넘긴다(BIZ-174, BIZ-175).
     */
    @Transactional
    public Member register(String email, String password, String companyName, String contactPerson,
                           String phone, String address, String businessRegistrationNumber,
                           boolean agreeTerms, boolean agreePrivacy, boolean agreeMarketing,
                           MemberApprovalStatus approvalStatus) {
        // 이미 가입된 메일이면 인증 안내보다 로그인 안내가 먼저다
        requireNewEmail(email);
        emailCodeService.consumeVerified(email, EmailCodePurpose.SIGNUP);
        return createCustomer(email, passwordEncoder.encode(password), LocalDateTime.now(clock), companyName,
                contactPerson, phone, address, businessRegistrationNumber, agreeTerms, agreePrivacy, agreeMarketing,
                approvalStatus);
    }

    /** register 와 같은 순서로 이메일만 먼저 본다. 가입할 수 없는 이메일로 국세청을 조회하지 않으려는 것이다 (CR-228) */
    public void requireRegistrable(String email) {
        requireNewEmail(email);
        emailCodeService.requireVerified(email, EmailCodePurpose.SIGNUP);
    }

    private void requireNewEmail(String email) {
        if (memberRepository.existsByEmail(email)) {
            throw new EmailAlreadyExistsException();
        }
    }

    /**
     * SNS 가입 (CR-146). 비밀번호 없이 만들고, 확인을 마친 이메일이므로 확인 시각을 채운다.
     * 이메일 확인과 SNS 연결은 부르는 쪽(SnsAuthService)이 같은 트랜잭션에서 한다.
     */
    @Transactional
    public Member registerSnsMember(String email, LocalDateTime emailVerifiedAt, String companyName,
                                    String contactPerson, String phone, String address,
                                    String businessRegistrationNumber,
                                    boolean agreeTerms, boolean agreePrivacy, boolean agreeMarketing,
                                    MemberApprovalStatus approvalStatus) {
        return createCustomer(email, null, emailVerifiedAt, companyName, contactPerson, phone, address,
                businessRegistrationNumber, agreeTerms, agreePrivacy, agreeMarketing, approvalStatus);
    }

    private Member createCustomer(String email, String passwordHash, LocalDateTime emailVerifiedAt,
                                  String companyName, String contactPerson, String phone, String address,
                                  String businessRegistrationNumber,
                                  boolean agreeTerms, boolean agreePrivacy, boolean agreeMarketing,
                                  MemberApprovalStatus approvalStatus) {
        requireNewEmail(email);
        if (!agreeTerms || !agreePrivacy) {
            throw new IllegalArgumentException("이용약관 및 개인정보처리방침 동의가 필요합니다");
        }

        Member member = Member.builder()
                .email(email)
                .emailVerifiedAt(emailVerifiedAt)
                .passwordHash(passwordHash)
                .companyName(companyName)
                .businessRegistrationNumber(businessRegistrationNumber)
                .contactPerson(contactPerson)
                .phone(phone)
                .address(blankToNull(address))
                .role(Member.Role.CUSTOMER)
                .approvalStatus(approvalStatus)
                .build();

        Member saved = memberRepository.save(member);

        // 동의 이력 저장 (법적 증거력 — 시점·항목·약관버전)
        memberConsentRepository.save(MemberConsent.builder()
                .memberId(saved.getId())
                .termsAgreed(agreeTerms)
                .privacyAgreed(agreePrivacy)
                .marketingAgreed(agreeMarketing)
                .termsVersion(CURRENT_TERMS_VERSION)
                .agreedAt(LocalDateTime.now())
                .build());

        log.info("New member registered: {}", saved.getEmail());
        return saved;
    }

    public Member findById(UUID id) {
        return memberRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Member not found: " + id));
    }

    public Member findByEmail(String email) {
        return memberRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Member not found: " + email));
    }

    /** 사업자등록번호가 null 이면 그대로 둔다. 배포 직후 옛 화면은 이 칸을 보내지 않는다 (CR-183) */
    @Transactional
    public Member updateProfile(UUID memberId, String companyName, String businessRegistrationNumber,
                                String contactPerson, String phone, String address) {
        Member member = findById(memberId);
        member.updateProfile(companyName, contactPerson, phone, address);
        if (businessRegistrationNumber != null) {
            member.updateBusinessRegistrationNumber(blankToNull(businessRegistrationNumber));
        }
        log.info("Member profile updated: {}", member.getEmail());
        return member;
    }

    /** 관리자 회원 정보 수정. 다섯 칸을 통째로 바꾸고 빈 칸은 지운다. 이메일과 역할은 고치지 않는다 (CR-183) */
    @Transactional
    public Member updateByAdmin(UUID memberId, String companyName, String businessRegistrationNumber,
                                String contactPerson, String phone, String address) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MembershipException(MembershipError.MEMBER_NOT_FOUND));
        member.updateProfile(companyName.trim(), blankToNull(contactPerson), blankToNull(phone), blankToNull(address));
        member.updateBusinessRegistrationNumber(blankToNull(businessRegistrationNumber));
        log.info("Member profile updated by admin: {}", member.getEmail());
        return member;
    }

    @Transactional
    public void changePassword(UUID memberId, String currentPassword, String newPassword) {
        Member member = findById(memberId);
        if (!passwordEncoder.matches(currentPassword, member.getPasswordHash())) {
            throw new IllegalArgumentException("Current password is incorrect");
        }
        member.updatePassword(passwordEncoder.encode(newPassword));
        log.info("Password changed for member: {}", member.getEmail());
    }

    /**
     * 비밀번호 재설정 (CR-186, BID-AUTH-009). 재설정 번호 확인을 마친 이메일만 바꾸고 그 번호는 여기서 쓰고 끝낸다(BIZ-097).
     * SNS 로만 가입해 비밀번호가 없던 회원도 이것으로 비밀번호를 만든다.
     */
    @Transactional
    public void resetPassword(String rawEmail, String newPassword) {
        String email = EmailCodeService.normalize(rawEmail);
        Member member = memberRepository.findByEmail(email)
                .orElseThrow(() -> new AuthFlowException(AuthError.EMAIL_NOT_REGISTERED));
        emailCodeService.consumeVerified(email, EmailCodePurpose.PASSWORD_RESET);
        member.updatePassword(passwordEncoder.encode(newPassword));
        // 메일로 본인을 확인했으므로 잠금 시간을 기다리게 하지 않는다
        member.clearLoginFailures();
        log.info("Password reset for member: {}", member.getEmail());
    }

    @Transactional
    public void updateLastLogin(UUID memberId) {
        Member member = findById(memberId);
        member.updateLastLogin();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
