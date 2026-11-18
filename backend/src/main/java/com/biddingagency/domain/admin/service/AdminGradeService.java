package com.biddingagency.domain.admin.service;

import com.biddingagency.domain.admin.AdminError;
import com.biddingagency.domain.admin.AdminException;
import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 관리자 등급 만들기, 고치기, 지우기 (CR-207, BID-ADMIN-005, BIZ-156)
 */
@Service
@RequiredArgsConstructor
public class AdminGradeService {

    private final AdminGradeRepository gradeRepository;
    private final MemberRepository memberRepository;

    @Transactional(readOnly = true)
    public List<GradeLine> list() {
        Map<UUID, Long> counts = adminCounts();
        return gradeRepository.findAll().stream()
                .sorted(Comparator.comparing((AdminGrade g) -> !g.isSuperAdmin()).thenComparing(AdminGrade::getName))
                .map(g -> GradeLine.of(g, counts.getOrDefault(g.getId(), 0L)))
                .toList();
    }

    @Transactional
    public GradeLine create(String rawName, List<String> rawMenus) {
        String name = validName(rawName);
        Set<AdminMenu> menus = validMenus(rawMenus);
        if (gradeRepository.findByName(name).isPresent()) {
            throw new AdminException(AdminError.ADMIN_GRADE_NAME_DUPLICATE);
        }
        AdminGrade saved = saveUnique(AdminGrade.of(name, menus));
        return GradeLine.of(saved, 0L);
    }

    @Transactional
    public GradeLine update(UUID gradeId, String rawName, List<String> rawMenus) {
        AdminGrade grade = gradeRepository.findById(gradeId)
                .orElseThrow(() -> new AdminException(AdminError.ADMIN_GRADE_NOT_FOUND));
        if (grade.isSuperAdmin()) {
            throw new AdminException(AdminError.ADMIN_GRADE_SUPER_LOCKED);
        }
        String name = validName(rawName);
        Set<AdminMenu> menus = validMenus(rawMenus);
        gradeRepository.findByName(name)
                .filter(other -> !other.getId().equals(gradeId))
                .ifPresent(other -> {
                    throw new AdminException(AdminError.ADMIN_GRADE_NAME_DUPLICATE);
                });
        grade.replace(name, menus);
        AdminGrade saved = saveUnique(grade);
        return GradeLine.of(saved, memberRepository.countByRoleAndAdminGradeId(Member.Role.ADMIN, gradeId));
    }

    @Transactional
    public void delete(UUID gradeId) {
        AdminGrade grade = gradeRepository.findByIdForUpdate(gradeId)
                .orElseThrow(() -> new AdminException(AdminError.ADMIN_GRADE_NOT_FOUND));
        if (grade.isSuperAdmin()) {
            throw new AdminException(AdminError.ADMIN_GRADE_SUPER_LOCKED);
        }
        long adminCount = memberRepository.countByRoleAndAdminGradeId(Member.Role.ADMIN, gradeId);
        if (adminCount > 0) {
            throw new AdminException(AdminError.ADMIN_GRADE_IN_USE, Map.of("adminCount", adminCount));
        }
        gradeRepository.delete(grade);
    }

    /** 같은 이름을 동시에 만들면 먼저 검사를 지나도 이름 유일 제약이 하나를 막는다 */
    private AdminGrade saveUnique(AdminGrade grade) {
        try {
            return gradeRepository.saveAndFlush(grade);
        } catch (DataIntegrityViolationException e) {
            throw new AdminException(AdminError.ADMIN_GRADE_NAME_DUPLICATE);
        }
    }

    private Map<UUID, Long> adminCounts() {
        Map<UUID, Long> counts = new HashMap<>();
        for (Object[] row : memberRepository.countByRoleGroupByAdminGrade(Member.Role.ADMIN)) {
            counts.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return counts;
    }

    static String validName(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty()) {
            throw new AdminException(AdminError.ADMIN_GRADE_NAME_REQUIRED);
        }
        if (name.codePointCount(0, name.length()) > AdminGrade.NAME_MAX) {
            throw new AdminException(AdminError.ADMIN_GRADE_NAME_TOO_LONG);
        }
        return name;
    }

    static Set<AdminMenu> validMenus(List<String> raw) {
        Set<AdminMenu> menus = EnumSet.noneOf(AdminMenu.class);
        if (raw == null) {
            return menus;
        }
        for (String value : raw) {
            AdminMenu menu = parse(value);
            if (menu == null || !menu.grantable()) {
                throw new AdminException(AdminError.ADMIN_MENU_INVALID);
            }
            menus.add(menu);
        }
        return menus;
    }

    private static AdminMenu parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            return AdminMenu.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public record GradeLine(UUID id, String name, boolean superAdmin, List<AdminMenu> menus, long adminCount) {
        static GradeLine of(AdminGrade g, long adminCount) {
            return new GradeLine(g.getId(), g.getName(), g.isSuperAdmin(), g.savedMenus(), adminCount);
        }
    }
}
