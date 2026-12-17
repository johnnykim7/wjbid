package com.biddingagency.dto;

import com.biddingagency.domain.member.entity.EmailCodePurpose;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 인증번호, 비밀번호 재설정, SNS 가입 요청 모양 (CR-146, CR-186, T3-2)
 */
public final class AuthFlowRequests {

    /** 숫자 10자리. 하이픈 같은 구분 글자는 있어도 된다 (CR-228) */
    public static final String BUSINESS_NUMBER = "(\\D*\\d){10}\\D*";

    private AuthFlowRequests() {
    }

    /** purpose 를 보내지 않으면 가입 번호다 (CR-186) */
    public record SendEmailCode(@Email @NotBlank String email, EmailCodePurpose purpose) {
        public EmailCodePurpose purposeOrSignup() {
            return purpose == null ? EmailCodePurpose.SIGNUP : purpose;
        }
    }

    public record VerifyEmailCode(@Email @NotBlank String email, @NotBlank String code, EmailCodePurpose purpose) {
        public EmailCodePurpose purposeOrSignup() {
            return purpose == null ? EmailCodePurpose.SIGNUP : purpose;
        }
    }

    /** 새 비밀번호 길이는 가입(RegisterRequest)과 같다 (CR-186) */
    public record ResetPassword(@Email @NotBlank String email, @NotBlank @Size(min = 8) String newPassword) {
    }

    public record SnsLogin(@NotBlank String ticket) {
    }

    /** 회사 정보와 동의, 등록증 칸은 이메일 가입(RegisterRequest)과 같다 (5.2 결정, CR-228) */
    public record SnsRegister(
            @NotBlank String ticket,
            @Email @NotBlank String email,
            @NotBlank String companyName,
            @NotBlank @Pattern(regexp = BUSINESS_NUMBER) String businessRegistrationNumber,
            String businessCheckToken,
            @NotBlank @Size(max = 100) String representativeName,
            @NotNull LocalDate openedOn,
            boolean requestApproval,
            @NotBlank String contactPerson,
            @NotBlank String phone,
            @Size(max = 500) String address,
            @AssertTrue boolean agreeTerms,
            @AssertTrue boolean agreePrivacy,
            boolean agreeMarketing) {
    }
}
