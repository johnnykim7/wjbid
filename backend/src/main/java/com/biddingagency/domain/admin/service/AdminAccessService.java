package com.biddingagency.domain.admin.service;

import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.member.entity.Member;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 관리자가 열 수 있는 메뉴 (CR-207, BIZ-155). 요청마다 등급을 다시 읽어 수퍼관리자가 바꾼 권한이 다음 요청부터 먹는다.
 */
@Service
@RequiredArgsConstructor
public class AdminAccessService {

    private final AdminGradeRepository gradeRepository;

    @Transactional(readOnly = true)
    public List<AdminMenu> openMenus(Member member) {
        return gradeOf(member).map(AdminGrade::openMenus).orElse(List.of());
    }

    @Transactional(readOnly = true)
    public Me me(Member member) {
        Optional<AdminGrade> grade = gradeOf(member);
        return new Me(member.getId(), member.getEmail(),
                grade.map(AdminGrade::getId).orElse(null),
                grade.map(AdminGrade::getName).orElse(null),
                grade.map(AdminGrade::isSuperAdmin).orElse(false),
                grade.map(AdminGrade::openMenus).orElse(List.of()));
    }

    private Optional<AdminGrade> gradeOf(Member member) {
        if (member == null || !member.isAdmin() || member.getAdminGradeId() == null) {
            return Optional.empty();
        }
        return gradeRepository.findById(member.getAdminGradeId());
    }

    public record Me(UUID memberId, String email, UUID gradeId, String gradeName, boolean superAdmin,
                     List<AdminMenu> menus) {
    }
}
