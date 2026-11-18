package com.biddingagency.domain.admin;

import com.biddingagency.TestHelper;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.security.CustomUserDetails;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

/** CR-207 시험 재료. 수퍼관리자 등급은 마이그레이션만 만들어 시험에서는 표시를 직접 켠다 */
public final class AdminFixtures {

    private AdminFixtures() {
    }

    public static AdminGrade superGrade() {
        AdminGrade grade = TestHelper.withId(AdminGrade.of("수퍼관리자", List.of()));
        ReflectionTestUtils.setField(grade, "superAdmin", true);
        return grade;
    }

    public static AdminGrade grade(String name, AdminMenu... menus) {
        return TestHelper.withId(AdminGrade.of(name, List.of(menus)));
    }

    public static AdminGrade allGrantable(String name) {
        return TestHelper.withId(AdminGrade.of(name, AdminMenu.grantableMenus()));
    }

    public static Member admin(String email, AdminGrade grade) {
        Member m = TestHelper.withId(Member.builder().email(email).passwordHash("hash").companyName("우리 회사")
                .role(Member.Role.ADMIN).adminGradeId(grade.getId()).build());
        return m;
    }

    public static Member customer(String email) {
        return TestHelper.withId(Member.builder().email(email).passwordHash("hash").companyName("고객 회사")
                .role(Member.Role.CUSTOMER).build());
    }

    public static Member snsCustomer(String email) {
        return TestHelper.withId(Member.builder().email(email).companyName("고객 회사")
                .role(Member.Role.CUSTOMER).build());
    }

    /** 요청마다 DB 에서 다시 읽은 회원으로 로그인한 것처럼 둔다 (JwtAuthenticationFilter) */
    public static void loginAs(Member member) {
        CustomUserDetails user = new CustomUserDetails(member,
                List.of(new SimpleGrantedAuthority("ROLE_" + member.getRole().name())));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }

    public static UUID id() {
        return UUID.randomUUID();
    }
}
