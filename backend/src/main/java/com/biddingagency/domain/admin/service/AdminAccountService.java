package com.biddingagency.domain.admin.service;

import com.biddingagency.domain.admin.AdminError;
import com.biddingagency.domain.admin.AdminException;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 관리자 추가, 등급 바꾸기, 해제 (CR-207, BID-ADMIN-006, BIZ-156, BIZ-157).
 *
 * 수퍼관리자 수가 바뀔 수 있는 요청은 맨 먼저 수퍼관리자 등급 행을 잡는다. 서로를 동시에 내리는 두 요청이
 * 한 줄로 서고, 뒤 요청의 수 세기는 앞 요청이 끝난 뒤의 값을 본다. 잡는 순서는 늘 등급 행, 회원 행이다.
 */
@Service
@RequiredArgsConstructor
public class AdminAccountService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final MemberRepository memberRepository;
    private final AdminGradeRepository gradeRepository;

    @Transactional(readOnly = true)
    public List<AdminLine> list() {
        Map<UUID, AdminGrade> grades = gradeRepository.findAll().stream()
                .collect(Collectors.toMap(AdminGrade::getId, Function.identity()));
        return memberRepository.findByRoleOrderByEmailAsc(Member.Role.ADMIN).stream()
                .map(m -> AdminLine.of(m, grades.get(m.getAdminGradeId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public Candidate candidate(String rawEmail) {
        String email = rawEmail == null ? "" : rawEmail.strip();
        Member m = email.isEmpty() ? null : memberRepository.findByEmailIgnoreCase(email).orElse(null);
        if (m == null) {
            throw new AdminException(AdminError.MEMBER_NOT_FOUND);
        }
        return new Candidate(m.getId(), m.getEmail(), m.getCompanyName(), m.getContactPerson(),
                format(m.getCreatedAt()), m.isAdmin(), m.getPasswordHash() != null);
    }

    @Transactional
    public AdminLine add(UUID memberId, UUID gradeId) {
        if (memberId == null) {
            throw new AdminException(AdminError.MEMBER_NOT_FOUND);
        }
        lockSuperGrade();
        Member member = memberRepository.findByIdForUpdate(memberId)
                .orElseThrow(() -> new AdminException(AdminError.MEMBER_NOT_FOUND));
        if (member.isAdmin()) {
            throw new AdminException(AdminError.ALREADY_ADMIN);
        }
        if (member.isPendingApproval()) {
            // 반려하면 회원이 지워지므로 관리자 계정까지 없어진다
            throw new AdminException(AdminError.SIGNUP_APPROVAL_PENDING);
        }
        if (member.getPasswordHash() == null) {
            throw new AdminException(AdminError.ADMIN_PASSWORD_REQUIRED);
        }
        AdminGrade grade = findGrade(gradeId);
        member.assignAdminGrade(grade.getId());
        flush(member);
        return AdminLine.of(member, grade);
    }

    @Transactional
    public AdminLine changeGrade(UUID memberId, UUID gradeId) {
        Optional<AdminGrade> superGrade = lockSuperGrade();
        Member member = lockAdmin(memberId);
        AdminGrade grade = findGrade(gradeId);
        if (grade.getId().equals(member.getAdminGradeId())) {
            return AdminLine.of(member, grade);
        }
        if (!grade.isSuperAdmin()) {
            requireAnotherSuper(member, superGrade);
        }
        member.assignAdminGrade(grade.getId());
        flush(member);
        return AdminLine.of(member, grade);
    }

    @Transactional
    public void revoke(UUID memberId) {
        Optional<AdminGrade> superGrade = lockSuperGrade();
        Member member = lockAdmin(memberId);
        requireAnotherSuper(member, superGrade);
        member.revokeAdmin();
        memberRepository.save(member);
    }

    private Optional<AdminGrade> lockSuperGrade() {
        return gradeRepository.findSuperGradeForUpdate();
    }

    private Member lockAdmin(UUID memberId) {
        Member member = memberRepository.findByIdForUpdate(memberId).orElse(null);
        if (member == null || !member.isAdmin()) {
            throw new AdminException(AdminError.ADMIN_NOT_FOUND);
        }
        return member;
    }

    /** 수퍼관리자에서 빠지는 계정이면 다른 수퍼관리자가 남아야 한다 (BIZ-156) */
    private void requireAnotherSuper(Member member, Optional<AdminGrade> superGrade) {
        if (superGrade.isEmpty() || !superGrade.get().getId().equals(member.getAdminGradeId())) {
            return;
        }
        long supers = memberRepository.countByRoleAndAdminGradeId(Member.Role.ADMIN, superGrade.get().getId());
        if (supers <= 1) {
            throw new AdminException(AdminError.LAST_SUPER_ADMIN);
        }
    }

    private AdminGrade findGrade(UUID gradeId) {
        if (gradeId == null) {
            throw new AdminException(AdminError.ADMIN_GRADE_NOT_FOUND);
        }
        return gradeRepository.findById(gradeId)
                .orElseThrow(() -> new AdminException(AdminError.ADMIN_GRADE_NOT_FOUND));
    }

    /** 고른 등급이 그 사이 지워졌으면 외래키가 막는다 */
    private void flush(Member member) {
        try {
            memberRepository.saveAndFlush(member);
        } catch (DataIntegrityViolationException e) {
            throw new AdminException(AdminError.ADMIN_GRADE_NOT_FOUND);
        }
    }

    private static String format(LocalDateTime t) {
        return t != null ? t.format(FMT) : null;
    }

    public record AdminLine(UUID memberId, String email, String contactPerson, String companyName,
                            UUID gradeId, String gradeName, boolean superAdmin, String lastLoginAt) {
        static AdminLine of(Member m, AdminGrade grade) {
            return new AdminLine(m.getId(), m.getEmail(), m.getContactPerson(), m.getCompanyName(),
                    grade != null ? grade.getId() : m.getAdminGradeId(),
                    grade != null ? grade.getName() : null,
                    grade != null && grade.isSuperAdmin(),
                    format(m.getLastLoginAt()));
        }
    }

    public record Candidate(UUID memberId, String email, String companyName, String contactPerson,
                            String createdAt, boolean admin, boolean hasPassword) {
    }
}
