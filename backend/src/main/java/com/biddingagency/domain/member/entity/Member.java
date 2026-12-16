package com.biddingagency.domain.member.entity;

import com.biddingagency.common.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Member entity (회원)
 * 역할: ADMIN (관리자) / CUSTOMER (고객)
 */
@Entity
@Table(name = "members")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class Member extends BaseEntity {

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    /** 인증번호나 SNS 가 이메일을 확인한 시각. CR-146 전에 가입한 회원은 비어 있다 (BIZ-062) */
    @Column(name = "email_verified_at")
    private LocalDateTime emailVerifiedAt;

    /** SNS 로만 가입한 회원은 비어 있어 비밀번호로 로그인되지 않는다 (CR-146, BIZ-064) */
    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "company_name", nullable = false)
    private String companyName;

    @Column(name = "business_registration_number", length = 50)
    private String businessRegistrationNumber;

    @Column(name = "contact_person", length = 100)
    private String contactPerson;

    @Column(name = "phone", length = 50)
    private String phone;

    @Column(name = "address", columnDefinition = "TEXT")
    private String address;

    /** SAM.gov Unique Entity ID — 가입 후 프로필에서 입력 (CR-124) */
    @Column(name = "uei", length = 20)
    private String uei;

    /** CAGE (Commercial and Government Entity) 코드 — 가입 후 프로필에서 입력 (CR-124) */
    @Column(name = "cage_code", length = 10)
    private String cageCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    @Builder.Default
    private Role role = Role.CUSTOMER;

    /** 승인 대기면 로그인되지 않는다 (CR-228, BIZ-175) */
    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 20)
    @Builder.Default
    private MemberApprovalStatus approvalStatus = MemberApprovalStatus.APPROVED;

    /** 관리자면 반드시 있고 고객이면 비어 있다. DB 제약 chk_members_admin_grade 가 막는다 (CR-207, BIZ-157) */
    @Column(name = "admin_grade_id", columnDefinition = "BINARY(16)")
    private UUID adminGradeId;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @Column(name = "failed_login_count", nullable = false)
    @Builder.Default
    private int failedLoginCount = 0;

    @Column(name = "login_locked_until")
    private LocalDateTime loginLockedUntil;

    // Business methods

    public void updatePassword(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
    }

    public void updateProfile(String companyName, String contactPerson, String phone, String address) {
        this.companyName = companyName;
        this.contactPerson = contactPerson;
        this.phone = phone;
        this.address = address;
    }

    public void updateBusinessRegistrationNumber(String businessRegistrationNumber) {
        this.businessRegistrationNumber = businessRegistrationNumber;
    }

    /** SAM.gov 식별자 갱신 (프로필 화면, CR-124) */
    public void updateSamIdentifiers(String uei, String cageCode) {
        this.uei = uei;
        this.cageCode = cageCode;
    }

    public void updateLastLogin() {
        this.lastLoginAt = LocalDateTime.now();
    }

    public boolean isLoginLocked(LocalDateTime now) {
        return loginLockedUntil != null && now.isBefore(loginLockedUntil);
    }

    /** 한도에 이르면 잠그고 횟수를 비운다. 잠금이 풀린 뒤에는 다시 한도만큼 시도할 수 있다. */
    public void recordLoginFailure(int maxAttempts, LocalDateTime lockUntil) {
        failedLoginCount++;
        if (failedLoginCount >= maxAttempts) {
            failedLoginCount = 0;
            loginLockedUntil = lockUntil;
        }
    }

    public void clearLoginFailures() {
        failedLoginCount = 0;
        loginLockedUntil = null;
    }

    public boolean isPendingApproval() {
        return approvalStatus == MemberApprovalStatus.PENDING;
    }

    /** 되돌리지 않는다 (CR-228, BIZ-175) */
    public void approve() {
        this.approvalStatus = MemberApprovalStatus.APPROVED;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    /** 관리자 추가와 등급 바꾸기 (CR-207, BIZ-157) */
    public void assignAdminGrade(UUID gradeId) {
        this.role = Role.ADMIN;
        this.adminGradeId = gradeId;
    }

    /** 관리자 해제. 고객으로 돌리고 등급을 비운다 (CR-207, BIZ-157) */
    public void revokeAdmin() {
        this.role = Role.CUSTOMER;
        this.adminGradeId = null;
    }

    /**
     * Role enum — ADMIN + CUSTOMER only
     */
    public enum Role {
        ADMIN,      // 관리자 (입찰 대행 운영)
        CUSTOMER    // 고객 (입찰 의뢰자)
    }
}
