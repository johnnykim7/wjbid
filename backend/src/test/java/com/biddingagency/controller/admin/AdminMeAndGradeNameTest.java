package com.biddingagency.controller.admin;

import com.biddingagency.domain.admin.AdminExceptionHandler;
import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.admin.service.AdminAccessService;
import com.biddingagency.domain.admin.service.AdminGradeService;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.member.service.MemberDocumentService;
import com.biddingagency.domain.member.service.MemberService;
import com.biddingagency.domain.member.service.MembershipService;
import com.biddingagency.domain.member.service.SignupApprovalService;
import com.biddingagency.security.AdminMenuAccessInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static com.biddingagency.domain.admin.AdminFixtures.admin;
import static com.biddingagency.domain.admin.AdminFixtures.customer;
import static com.biddingagency.domain.admin.AdminFixtures.grade;
import static com.biddingagency.domain.admin.AdminFixtures.loginAs;
import static com.biddingagency.domain.admin.AdminFixtures.superGrade;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CR-207 내 권한(GET /admin/me)과 회원 목록의 관리자 등급 이름 (TC-PERM-030, 004, 024).
 */
class AdminMeAndGradeNameTest {

    private final AdminGradeRepository gradeRepository = mock(AdminGradeRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final MembershipService membershipService = mock(MembershipService.class);
    private final List<AdminGrade> grades = new ArrayList<>();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        given(gradeRepository.findById(any(UUID.class))).willAnswer(i -> grades.stream()
                .filter(g -> g.getId().equals(i.getArgument(0))).findFirst());
        given(gradeRepository.findAllById(any())).willAnswer(i -> grades);
        given(gradeRepository.findAll()).willAnswer(i -> List.copyOf(grades));
        given(gradeRepository.save(any(AdminGrade.class))).willAnswer(i -> {
            AdminGrade g = i.getArgument(0);
            ReflectionTestUtils.setField(g, "id", UUID.randomUUID());
            grades.add(g);
            return g;
        });
        given(gradeRepository.saveAndFlush(any(AdminGrade.class))).willAnswer(i -> gradeRepository.save(i.getArgument(0)));
        AdminAccessService access = new AdminAccessService(gradeRepository);
        mvc = MockMvcBuilders.standaloneSetup(
                        new AdminMeController(access),
                        new AdminGradeController(new AdminGradeService(gradeRepository, memberRepository)),
                        new MemberAdminController(memberRepository, mock(MemberService.class),
                                membershipService, gradeRepository, mock(MemberDocumentService.class),
                                mock(SignupApprovalService.class)))
                .addInterceptors(new AdminMenuAccessInterceptor(access))
                .setControllerAdvice(new AdminExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // TC-PERM-030
    @Test
    @DisplayName("내권한_수퍼관리자_모든메뉴와관리자권한")
    void 내권한_수퍼관리자() throws Exception {
        AdminGrade superGrade = superGrade();
        grades.add(superGrade);
        loginAs(admin("super@test.com", superGrade));

        mvc.perform(get("/admin/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.superAdmin").value(true))
                .andExpect(jsonPath("$.gradeName").value("수퍼관리자"))
                .andExpect(jsonPath("$.menus").value(org.hamcrest.Matchers.contains(
                        Arrays.stream(AdminMenu.values()).map(Enum::name).toArray())));
    }

    // TC-PERM-004
    @Test
    @DisplayName("메뉴없는등급_만들수있고_내권한빈목록")
    void 메뉴없는등급_내권한빈목록() throws Exception {
        AdminGrade superGrade = superGrade();
        grades.add(superGrade);
        loginAs(admin("super@test.com", superGrade));
        mvc.perform(post("/admin/grades").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"대기\",\"menus\":[]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.menus").isEmpty());
        AdminGrade empty = grades.stream().filter(g -> g.getName().equals("대기")).findFirst().orElseThrow();

        loginAs(admin("waiting@test.com", empty));
        mvc.perform(get("/admin/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.superAdmin").value(false))
                .andExpect(jsonPath("$.menus").isEmpty());
    }

    // TC-PERM-024
    @Test
    @DisplayName("회원목록_관리자는등급이름")
    void 회원목록_관리자는등급이름() throws Exception {
        AdminGrade sales = grade("영업", AdminMenu.MEMBERS);
        grades.add(sales);
        Member salesAdmin = admin("sales@test.com", sales);
        Member c = customer("c@test.com");
        given(memberRepository.findAll(any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(salesAdmin, c), PageRequest.of(0, 20), 2));
        loginAs(salesAdmin);

        mvc.perform(get("/admin/members"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].email").value("sales@test.com"))
                .andExpect(jsonPath("$.content[0].adminGradeName").value("영업"))
                .andExpect(jsonPath("$.content[1].email").value("c@test.com"))
                .andExpect(jsonPath("$.content[1].adminGradeName").doesNotExist());
    }

    @Test
    @DisplayName("회원목록_고객만있는쪽도_열린다")
    void 회원목록_고객만있는쪽() throws Exception {
        AdminGrade superGrade = superGrade();
        grades.add(superGrade);
        loginAs(admin("super@test.com", superGrade));
        given(memberRepository.findAll(any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(customer("c1@test.com"), customer("c2@test.com")), PageRequest.of(1, 20), 22));

        mvc.perform(get("/admin/members").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].email").value("c1@test.com"))
                .andExpect(jsonPath("$.content[0].adminGradeName").doesNotExist());
    }

    @Test
    @DisplayName("회원상세_고객은_등급이름없이_열린다")
    void 회원상세_고객() throws Exception {
        AdminGrade superGrade = superGrade();
        grades.add(superGrade);
        loginAs(admin("super@test.com", superGrade));
        Member c = customer("c@test.com");
        given(membershipService.detail(c.getId()))
                .willReturn(new MembershipService.Detail(c, new MembershipService.Status(false, null)));

        mvc.perform(get("/admin/members/" + c.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("c@test.com"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.adminGradeName").doesNotExist());
    }
}
