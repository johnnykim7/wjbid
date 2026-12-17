package com.biddingagency.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * Member registration request DTO
 */
@Data
public class RegisterRequest {

    @Email(message = "Invalid email format")
    @NotBlank(message = "Email is required")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(min = 8, message = "Password must be at least 8 characters")
    private String password;

    @NotBlank(message = "Company name is required")
    private String companyName;

    @NotBlank(message = "Contact person is required")
    private String contactPerson;

    @NotBlank(message = "Phone is required")
    private String phone;

    @NotBlank(message = "Business registration number is required")
    @Pattern(regexp = AuthFlowRequests.BUSINESS_NUMBER, message = "사업자등록번호는 숫자 10자리입니다")
    private String businessRegistrationNumber;

    // 사업자등록증 확인 (CR-228). 확인 번호가 없으면 서비스가 정한 오류로 알린다
    private String businessCheckToken;

    @NotBlank
    @Size(max = 100)
    private String representativeName;

    @NotNull
    private LocalDate openedOn;

    private boolean requestApproval;

    @Size(max = 500)
    private String address;

    // 가입 동의 (CR-124) — 약관·개인정보는 필수, 마케팅은 선택
    @AssertTrue(message = "이용약관 동의가 필요합니다")
    private boolean agreeTerms;

    @AssertTrue(message = "개인정보처리방침 동의가 필요합니다")
    private boolean agreePrivacy;

    private boolean agreeMarketing;
}
