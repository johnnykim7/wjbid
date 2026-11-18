package com.biddingagency.domain.admin.entity;

import com.biddingagency.common.BaseEntity;
import com.biddingagency.domain.admin.AdminMenu;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 관리자 등급 (CR-207, BIZ-155~157). 수퍼관리자 등급은 메뉴 행을 두지 않고 모든 메뉴로 본다.
 * 그래서 다음 CR 에서 메뉴가 늘어도 수퍼관리자는 바로 연다.
 */
@Entity
@Table(name = "admin_grades")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminGrade extends BaseEntity {

    public static final int NAME_MAX = 50;

    @Column(name = "name", nullable = false, unique = true, length = NAME_MAX)
    private String name;

    @Column(name = "super_admin", nullable = false)
    private boolean superAdmin;

    @ElementCollection
    @CollectionTable(name = "admin_grade_menus", joinColumns = @JoinColumn(name = "grade_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "menu", nullable = false, length = 40)
    private Set<AdminMenu> menus = new HashSet<>();

    public static AdminGrade of(String name, Collection<AdminMenu> menus) {
        AdminGrade grade = new AdminGrade();
        grade.name = name;
        grade.superAdmin = false;
        grade.menus.addAll(menus);
        return grade;
    }

    public void replace(String name, Collection<AdminMenu> menus) {
        this.name = name;
        this.menus.clear();
        this.menus.addAll(menus);
    }

    /** 이 등급이 여는 메뉴, 메뉴 띠 순서. 수퍼관리자는 ADMIN_PERMISSIONS 까지 모든 메뉴다 */
    public List<AdminMenu> openMenus() {
        if (superAdmin) {
            return Arrays.asList(AdminMenu.values());
        }
        return menus.isEmpty() ? List.of() : List.copyOf(EnumSet.copyOf(menus));
    }

    /** 저장한 메뉴, 메뉴 띠 순서. 수퍼관리자는 빈 목록이다 */
    public List<AdminMenu> savedMenus() {
        return menus.isEmpty() ? List.of() : List.copyOf(EnumSet.copyOf(menus));
    }
}
