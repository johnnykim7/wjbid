package com.biddingagency.domain.admin.service;

import com.biddingagency.controller.admin.AdminMeController;
import com.biddingagency.domain.admin.AdminError;
import com.biddingagency.domain.admin.AdminException;
import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.entity.MemberApprovalStatus;
import com.biddingagency.domain.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.prepost.PreAuthorize;

import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.biddingagency.domain.admin.AdminFixtures.admin;
import static com.biddingagency.domain.admin.AdminFixtures.customer;
import static com.biddingagency.domain.admin.AdminFixtures.grade;
import static com.biddingagency.domain.admin.AdminFixtures.snsCustomer;
import static com.biddingagency.domain.admin.AdminFixtures.superGrade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;

/**
 * CR-207 관리자 추가와 해제 (T3-5 「관리자 추가와 해제」, BIZ-156, BIZ-157).
 * 회원 저장소는 목록 하나를 DB 처럼 두고 읽고 센다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminAccountServiceTest {

    @Mock
    private MemberRepository memberRepository;
    @Mock
    private AdminGradeRepository gradeRepository;

    private AdminAccountService service;
    private final List<Member> members = new ArrayList<>();
    private final AdminGrade superGrade = superGrade();
    private final AdminGrade sales = grade("영업", AdminMenu.MEMBERS);
    private final AdminGrade tech = grade("기술", AdminMenu.NOTICES);

    @BeforeEach
    void setUp() {
        service = new AdminAccountService(memberRepository, gradeRepository);
        for (AdminGrade g : List.of(superGrade, sales, tech)) {
            lenient().when(gradeRepository.findById(g.getId())).thenReturn(Optional.of(g));
        }
        given(gradeRepository.findAll()).willReturn(List.of(superGrade, sales, tech));
        given(gradeRepository.findSuperGradeForUpdate()).willReturn(Optional.of(superGrade));
        given(memberRepository.findByIdForUpdate(any(UUID.class))).willAnswer(i -> find(i.getArgument(0)));
        given(memberRepository.findByEmailIgnoreCase(anyString())).willAnswer(i -> members.stream()
                .filter(m -> m.getEmail().equalsIgnoreCase(i.getArgument(0))).findFirst());
        given(memberRepository.countByRoleAndAdminGradeId(eq(Member.Role.ADMIN), any(UUID.class)))
                .willAnswer(i -> members.stream().filter(m -> m.isAdmin()
                        && i.getArgument(1).equals(m.getAdminGradeId())).count());
        given(memberRepository.saveAndFlush(any(Member.class))).willAnswer(i -> i.getArgument(0));
    }

    private Optional<Member> find(UUID id) {
        return members.stream().filter(m -> m.getId().equals(id)).findFirst();
    }

    private Member add(Member m) {
        members.add(m);
        return m;
    }

    // TC-PERM-017
    @Test
    @DisplayName("없는이메일_찾기_404")
    void 없는이메일_찾기_404() {
        assertThatThrownBy(() -> service.candidate("nobody@example.com"))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.MEMBER_NOT_FOUND);
        assertThatThrownBy(() -> service.candidate("  "))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.MEMBER_NOT_FOUND);
    }

    // TC-PERM-018
    @Test
    @DisplayName("이미관리자_추가거부_등급그대로")
    void 이미관리자_추가거부_등급그대로() {
        Member a = add(admin("a@test.com", sales));

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> service.add(a.getId(), tech.getId()))
                    .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ALREADY_ADMIN);
        }
        assertThat(a.getAdminGradeId()).isEqualTo(sales.getId());
        assertThat(service.candidate(" A@test.com ").admin()).isTrue();
    }

    // TC-PERM-020
    @Test
    @DisplayName("해제한관리자_다시추가_선택등급")
    void 해제한관리자_다시추가_선택등급() {
        add(admin("super@test.com", superGrade));
        Member c = add(admin("c@test.com", sales));
        service.revoke(c.getId());

        AdminAccountService.AdminLine line = service.add(c.getId(), tech.getId());

        assertThat(c.getRole()).isEqualTo(Member.Role.ADMIN);
        assertThat(c.getAdminGradeId()).isEqualTo(tech.getId());
        assertThat(line.gradeName()).isEqualTo("기술");
    }

    // TC-PERM-021
    @Test
    @DisplayName("관리자해제_고객으로_내권한은관리자만")
    void 관리자해제_고객으로() {
        add(admin("super@test.com", superGrade));
        Member c = add(admin("c@test.com", sales));

        service.revoke(c.getId());

        assertThat(c.getRole()).isEqualTo(Member.Role.CUSTOMER);
        assertThat(c.getAdminGradeId()).isNull();
        // 남은 토큰은 요청마다 다시 읽은 회원(고객)으로 들어와 관리자 역할 검사에서 403 이다. 실제 403 은 로컬 서버로 본다
        assertThat(AdminMeController.class.getAnnotation(PreAuthorize.class).value()).isEqualTo("hasRole('ADMIN')");
    }

    // TC-PERM-022
    @Test
    @DisplayName("비밀번호없는회원_찾기와추가거부")
    void 비밀번호없는회원_추가거부() {
        Member sns = add(snsCustomer("sns@test.com"));

        assertThat(service.candidate("sns@test.com").hasPassword()).isFalse();
        assertThatThrownBy(() -> service.add(sns.getId(), sales.getId()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_PASSWORD_REQUIRED);
        assertThat(sns.getRole()).isEqualTo(Member.Role.CUSTOMER);
    }

    @Test
    @DisplayName("TC-AUTH-068 관리자추가_승인대기회원_거부")
    void 승인대기회원_추가거부() {
        Member waiting = add(customer("waiting@test.com"));
        ReflectionTestUtils.setField(waiting, "approvalStatus", MemberApprovalStatus.PENDING);

        assertThatThrownBy(() -> service.add(waiting.getId(), sales.getId()))
                .isInstanceOfSatisfying(AdminException.class,
                        e -> assertThat(e.getError()).isEqualTo(AdminError.SIGNUP_APPROVAL_PENDING));

        assertThat(waiting.getRole()).isEqualTo(Member.Role.CUSTOMER);
    }

    @Test
    @DisplayName("고객추가_선택등급의관리자")
    void 고객추가_선택등급의관리자() {
        Member c = add(customer("new@test.com"));

        AdminAccountService.AdminLine line = service.add(c.getId(), sales.getId());

        assertThat(c.getRole()).isEqualTo(Member.Role.ADMIN);
        assertThat(line.gradeName()).isEqualTo("영업");
        assertThatThrownBy(() -> service.add(c.getId(), UUID.randomUUID()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ALREADY_ADMIN);
    }

    // TC-PERM-010
    @Test
    @DisplayName("IT-12-099 1 마지막수퍼관리자_등급바꾸기거부")
    void 마지막수퍼관리자_등급바꾸기거부() {
        Member s = add(admin("super@test.com", superGrade));

        assertThatThrownBy(() -> service.changeGrade(s.getId(), sales.getId()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.LAST_SUPER_ADMIN);
        assertThat(s.getAdminGradeId()).isEqualTo(superGrade.getId());
    }

    // TC-PERM-012
    @Test
    @DisplayName("IT-12-099 2 마지막수퍼관리자_자기해제거부")
    void 마지막수퍼관리자_자기해제거부() {
        Member s = add(admin("super@test.com", superGrade));

        assertThatThrownBy(() -> service.revoke(s.getId()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.LAST_SUPER_ADMIN);
        assertThat(s.getRole()).isEqualTo(Member.Role.ADMIN);
    }

    // TC-PERM-011
    @Test
    @DisplayName("IT-12-094 1 수퍼관리자둘_서로해제_하나만되고_수퍼관리자등급행잠근뒤셈")
    void 수퍼관리자세기_수퍼관리자등급행잠금() {
        Member a = add(admin("a@test.com", superGrade));
        Member b = add(admin("b@test.com", superGrade));

        service.revoke(b.getId());
        assertThatThrownBy(() -> service.revoke(a.getId()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.LAST_SUPER_ADMIN);

        assertThat(members.stream().filter(m -> superGrade.getId().equals(m.getAdminGradeId())).count()).isEqualTo(1);
        InOrder order = inOrder(gradeRepository, memberRepository);
        order.verify(gradeRepository).findSuperGradeForUpdate();
        order.verify(memberRepository).findByIdForUpdate(b.getId());
        order.verify(memberRepository).countByRoleAndAdminGradeId(Member.Role.ADMIN, superGrade.getId());
        order.verify(gradeRepository).findSuperGradeForUpdate();
        order.verify(memberRepository).findByIdForUpdate(a.getId());
        order.verify(memberRepository).countByRoleAndAdminGradeId(Member.Role.ADMIN, superGrade.getId());
    }

    @Test
    @DisplayName("수퍼관리자둘_자기등급바꾸기됨_같은등급은그대로")
    void 수퍼관리자둘_자기등급바꾸기() {
        Member a = add(admin("a@test.com", superGrade));
        add(admin("b@test.com", superGrade));

        assertThat(service.changeGrade(a.getId(), superGrade.getId()).superAdmin()).isTrue();
        AdminAccountService.AdminLine line = service.changeGrade(a.getId(), sales.getId());

        assertThat(line.gradeName()).isEqualTo("영업");
        assertThat(a.getAdminGradeId()).isEqualTo(sales.getId());
    }

    @Test
    @DisplayName("관리자아님_등급바꾸기와해제_404")
    void 관리자아님_404() {
        Member c = add(customer("c@test.com"));

        assertThatThrownBy(() -> service.changeGrade(c.getId(), sales.getId()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_NOT_FOUND);
        assertThatThrownBy(() -> service.revoke(UUID.randomUUID()))
                .extracting(e -> ((AdminException) e).getError()).isEqualTo(AdminError.ADMIN_NOT_FOUND);
    }
}
