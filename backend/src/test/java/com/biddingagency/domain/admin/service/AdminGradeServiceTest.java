package com.biddingagency.domain.admin.service;

import com.biddingagency.domain.admin.AdminError;
import com.biddingagency.domain.admin.AdminException;
import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.biddingagency.domain.admin.AdminFixtures.grade;
import static com.biddingagency.domain.admin.AdminFixtures.superGrade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

/** CR-207 등급 (T3-5 「등급」, BIZ-156) */
@ExtendWith(MockitoExtension.class)
class AdminGradeServiceTest {

    @Mock
    private AdminGradeRepository gradeRepository;
    @Mock
    private MemberRepository memberRepository;
    @InjectMocks
    private AdminGradeService service;

    // TC-PERM-002
    @Test
    @DisplayName("IT-12-104 1 등급고치기_메뉴통째로바꿈")
    void 등급고치기_메뉴통째로바꿈() {
        AdminGrade g = grade("영업", AdminMenu.MEMBERS, AdminMenu.NOTICES);
        given(gradeRepository.findById(g.getId())).willReturn(Optional.of(g));
        given(gradeRepository.findByName("영업")).willReturn(Optional.of(g));
        given(gradeRepository.saveAndFlush(g)).willReturn(g);

        AdminGradeService.GradeLine line = service.update(g.getId(), "영업", List.of("INQUIRIES"));

        assertThat(line.menus()).containsExactly(AdminMenu.INQUIRIES);
        assertThat(g.getMenus()).containsExactly(AdminMenu.INQUIRIES);
    }

    // TC-PERM-002
    @Test
    @DisplayName("IT-12-104 2 수퍼관리자등급_저장행없이_메뉴전부")
    void 수퍼관리자등급_저장행없이_메뉴전부() {
        AdminGrade s = superGrade();
        given(gradeRepository.findAll()).willReturn(List.of(grade("영업", AdminMenu.MEMBERS), s));
        given(memberRepository.countByRoleGroupByAdminGrade(Member.Role.ADMIN)).willReturn(List.of());

        assertThat(s.getMenus()).isEmpty();
        assertThat(s.openMenus()).containsExactlyElementsOf(Arrays.asList(AdminMenu.values()));
        List<AdminGradeService.GradeLine> lines = service.list();
        assertThat(lines.get(0).superAdmin()).isTrue();
        assertThat(lines.get(0).menus()).isEmpty();
    }

    // TC-PERM-003
    @Test
    @DisplayName("등급이름_빈값과공백_거부")
    void 등급이름_빈값과공백_거부() {
        for (String name : List.of("", "   ")) {
            assertThatThrownBy(() -> service.create(name, List.of()))
                    .isInstanceOf(AdminException.class)
                    .extracting(e -> ((AdminException) e).getError())
                    .isEqualTo(AdminError.ADMIN_GRADE_NAME_REQUIRED);
        }
        then(gradeRepository).should(never()).saveAndFlush(any());
    }

    // TC-PERM-005
    @Test
    @DisplayName("등급이름_같은이름_거부")
    void 등급이름_같은이름_거부() {
        AdminGrade sales = grade("영업");
        AdminGrade other = grade("기술");
        given(gradeRepository.findByName("영업")).willReturn(Optional.of(sales));
        given(gradeRepository.findById(other.getId())).willReturn(Optional.of(other));

        assertThatThrownBy(() -> service.create(" 영업 ", List.of()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_GRADE_NAME_DUPLICATE);
        assertThatThrownBy(() -> service.update(other.getId(), "영업", List.of()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_GRADE_NAME_DUPLICATE);
        assertThat(other.getName()).isEqualTo("기술");
    }

    // TC-PERM-023
    @Test
    @DisplayName("등급이름50자넘음_줄수없는메뉴_거부")
    void 등급이름50자넘음_줄수없는메뉴_거부() {
        assertThatThrownBy(() -> service.create("가".repeat(51), List.of()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_GRADE_NAME_TOO_LONG);
        assertThatThrownBy(() -> service.create("영업", List.of("ADMIN_PERMISSIONS")))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_MENU_INVALID);
        assertThatThrownBy(() -> service.create("영업", List.of("NOPE")))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_MENU_INVALID);
        then(gradeRepository).should(never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("같은메뉴두번_한번으로_빈목록도받음")
    void 같은메뉴두번_한번으로() {
        given(gradeRepository.findByName("영업")).willReturn(Optional.empty());
        given(gradeRepository.saveAndFlush(any(AdminGrade.class))).willAnswer(i -> i.getArgument(0));

        assertThat(service.create("영업", List.of("MEMBERS", "MEMBERS")).menus()).containsExactly(AdminMenu.MEMBERS);
        assertThat(service.create("영업", null).menus()).isEmpty();
    }

    // TC-PERM-006
    @Test
    @DisplayName("수퍼관리자등급_고치기거부")
    void 수퍼관리자등급_고치기거부() {
        AdminGrade s = superGrade();
        given(gradeRepository.findById(s.getId())).willReturn(Optional.of(s));

        assertThatThrownBy(() -> service.update(s.getId(), "바꾼 이름", List.of("MEMBERS")))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_GRADE_SUPER_LOCKED);
        assertThat(s.getName()).isEqualTo("수퍼관리자");
        assertThat(s.getMenus()).isEmpty();
    }

    // TC-PERM-007
    @Test
    @DisplayName("수퍼관리자등급_지우기거부")
    void 수퍼관리자등급_지우기거부() {
        AdminGrade s = superGrade();
        given(gradeRepository.findByIdForUpdate(s.getId())).willReturn(Optional.of(s));

        assertThatThrownBy(() -> service.delete(s.getId()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_GRADE_SUPER_LOCKED);
        then(gradeRepository).should(never()).delete(any());
    }

    // TC-PERM-008
    @Test
    @DisplayName("없는등급_지우기_404")
    void 없는등급_지우기_404() {
        AdminGrade g = grade("지운 등급");
        given(gradeRepository.findByIdForUpdate(g.getId())).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(g.getId()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_GRADE_NOT_FOUND);
    }

    // TC-PERM-009
    @Test
    @DisplayName("쓰는등급_지우기거부_관리자수")
    void 쓰는등급_지우기거부_관리자수() {
        AdminGrade g = grade("영업", AdminMenu.MEMBERS);
        given(gradeRepository.findByIdForUpdate(g.getId())).willReturn(Optional.of(g));
        given(memberRepository.countByRoleAndAdminGradeId(Member.Role.ADMIN, g.getId())).willReturn(2L);

        assertThatThrownBy(() -> service.delete(g.getId()))
                .isInstanceOfSatisfying(AdminException.class, e -> {
                    assertThat(e.getError()).isEqualTo(AdminError.ADMIN_GRADE_IN_USE);
                    assertThat(e.getDetails()).containsEntry("adminCount", 2L);
                });
        then(gradeRepository).should(never()).delete(any());
        assertThat(g.getMenus()).containsExactly(AdminMenu.MEMBERS);
    }
}
