package com.biddingagency.security;

import com.biddingagency.controller.BidDocumentController;
import com.biddingagency.controller.BidRequestController;
import com.biddingagency.controller.admin.AdminAccountController;
import com.biddingagency.controller.admin.AdminGradeController;
import com.biddingagency.controller.admin.BidRequestAdminController;
import com.biddingagency.controller.admin.MemberAdminController;
import com.biddingagency.controller.admin.NoticeAdminController;
import com.biddingagency.domain.admin.AdminExceptionHandler;
import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.entity.AdminGrade;
import com.biddingagency.domain.admin.repository.AdminGradeRepository;
import com.biddingagency.domain.admin.service.AdminAccessService;
import com.biddingagency.domain.admin.service.AdminAccountService;
import com.biddingagency.domain.admin.service.AdminGradeService;
import com.biddingagency.domain.member.entity.Member;
import com.biddingagency.domain.member.repository.MemberRepository;
import com.biddingagency.domain.member.service.MembershipService;
import com.biddingagency.domain.notice.service.NoticeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.biddingagency.domain.admin.AdminFixtures.admin;
import static com.biddingagency.domain.admin.AdminFixtures.allGrantable;
import static com.biddingagency.domain.admin.AdminFixtures.customer;
import static com.biddingagency.domain.admin.AdminFixtures.grade;
import static com.biddingagency.domain.admin.AdminFixtures.loginAs;
import static com.biddingagency.domain.admin.AdminFixtures.superGrade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CR-207 메뉴 권한 확인 (T3-5 「메뉴 권한 확인」, BIZ-155). 실제 컨트롤러를 확인기와 함께 올리고
 * 컨트롤러 뒤 서비스는 목으로 둔다. 로그인과 역할(401, 403)은 보안 설정이 먼저 가르므로 로컬 서버로 본다.
 */
class AdminMenuAccessInterceptorTest {

    private final AdminGradeRepository gradeRepository = mock(AdminGradeRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final NoticeService noticeService = mock(NoticeService.class);
    private final List<AdminGrade> grades = new ArrayList<>();
    private final List<Member> members = new ArrayList<>();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        given(gradeRepository.findById(any(UUID.class))).willAnswer(i -> grades.stream()
                .filter(g -> g.getId().equals(i.getArgument(0))).findFirst());
        given(gradeRepository.findAll()).willAnswer(i -> List.copyOf(grades));
        given(gradeRepository.findSuperGradeForUpdate()).willAnswer(i -> grades.stream()
                .filter(AdminGrade::isSuperAdmin).findFirst());
        given(memberRepository.findByIdForUpdate(any(UUID.class))).willAnswer(i -> members.stream()
                .filter(m -> m.getId().equals(i.getArgument(0))).findFirst());
        given(memberRepository.countByRoleAndAdminGradeId(eq(Member.Role.ADMIN), any(UUID.class)))
                .willAnswer(i -> members.stream().filter(m -> m.isAdmin()
                        && i.getArgument(1).equals(m.getAdminGradeId())).count());
        given(memberRepository.saveAndFlush(any(Member.class))).willAnswer(i -> i.getArgument(0));
        given(memberRepository.findAll(any(Pageable.class))).willReturn(new PageImpl<>(List.of(), org.springframework.data.domain.PageRequest.of(0, 20), 0));
        MembershipService membershipService = mock(MembershipService.class);
        given(membershipService.currentEndsOn(anyList())).willReturn(java.util.Map.of());

        AdminAccessService access = new AdminAccessService(gradeRepository);
        mvc = MockMvcBuilders.standaloneSetup(
                        new NoticeAdminController(noticeService, mock(com.biddingagency.domain.compliance.service.ComplianceService.class)),
                        controller(BidRequestAdminController.class),
                        controller(BidRequestController.class),
                        controller(BidDocumentController.class),
                        new MemberAdminController(memberRepository, mock(com.biddingagency.domain.member.service.MemberService.class),
                                membershipService, gradeRepository,
                                mock(com.biddingagency.domain.member.service.MemberDocumentService.class),
                                mock(com.biddingagency.domain.member.service.SignupApprovalService.class)),
                        new AdminGradeController(new AdminGradeService(gradeRepository, memberRepository)),
                        new AdminAccountController(new AdminAccountService(memberRepository, gradeRepository)),
                        new UnmarkedAdminController())
                .addInterceptors(new AdminMenuAccessInterceptor(access))
                .setControllerAdvice(new AdminExceptionHandler())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver(),
                        new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Member adminWith(AdminGrade grade) {
        grades.add(grade);
        Member m = admin(UUID.randomUUID() + "@test.com", grade);
        members.add(m);
        return m;
    }

    private static ResultActions forbidden(ResultActions result, AdminMenu menu) throws Exception {
        return result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("ADMIN_MENU_FORBIDDEN"))
                .andExpect(jsonPath("$.menu").value(menu.name()));
    }

    // TC-PERM-014
    @Test
    @DisplayName("메뉴없는관리자_다른메뉴기능_403_서비스부르지않음")
    void 메뉴없는관리자_다른메뉴기능_403() throws Exception {
        loginAs(adminWith(grade("회원 담당", AdminMenu.MEMBERS)));

        forbidden(mvc.perform(get("/admin/notices")), AdminMenu.NOTICES);
        then(noticeService).should(never()).findAllAsDto(any());
    }

    // TC-PERM-015
    @Test
    @DisplayName("메뉴여럿인기능_하나만있어도열림")
    void 메뉴여럿인기능_하나만있어도열림() throws Exception {
        loginAs(adminWith(grade("대시보드만", AdminMenu.DASHBOARD)));

        mvc.perform(get("/admin/bid-requests")).andExpect(status().isOk());
        mvc.perform(get("/admin/bid-requests/stats")).andExpect(status().isOk());
        forbidden(mvc.perform(get("/admin/bid-requests/" + UUID.randomUUID())), AdminMenu.BID_REQUESTS);
    }

    // TC-PERM-019
    @Test
    @DisplayName("등급과관리자계정기능_수퍼관리자만")
    void 등급과관리자계정기능_수퍼관리자만() throws Exception {
        loginAs(adminWith(allGrantable("메뉴 전부")));

        forbidden(mvc.perform(get("/admin/grades")), AdminMenu.ADMIN_PERMISSIONS);
        forbidden(mvc.perform(post("/admin/admins").contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":\"" + UUID.randomUUID() + "\",\"gradeId\":\"" + UUID.randomUUID() + "\"}")),
                AdminMenu.ADMIN_PERMISSIONS);
    }

    // TC-PERM-016
    @Test
    @DisplayName("IT-12-103 2 메뉴표시없는관리자기능_메뉴전부인일반등급도_403")
    void 메뉴표시없는기능_수퍼관리자만() throws Exception {
        loginAs(adminWith(allGrantable("메뉴 전부")));
        forbidden(mvc.perform(get("/admin/test-unmarked")), AdminMenu.ADMIN_PERMISSIONS);

        loginAs(adminWith(superGrade()));
        mvc.perform(get("/admin/test-unmarked")).andExpect(status().isOk());
    }

    // TC-PERM-027
    @Test
    @DisplayName("입찰경로_고객은그대로_관리자는입찰요청메뉴")
    void 입찰경로_고객은그대로_관리자는입찰요청메뉴() throws Exception {
        Member c = customer("c@test.com");
        loginAs(c);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/bid-requests/" + UUID.randomUUID());
        HandlerMethod handler = new HandlerMethod(controller(BidRequestController.class),
                BidRequestController.class.getMethod("getBidRequest", UUID.class, CustomUserDetails.class));
        assertThat(new AdminMenuAccessInterceptor(new AdminAccessService(gradeRepository))
                .preHandle(request, new MockHttpServletResponse(), handler)).isTrue();

        loginAs(adminWith(grade("공고문 담당", AdminMenu.NOTICES)));
        forbidden(mvc.perform(get("/bid-requests/" + UUID.randomUUID())), AdminMenu.BID_REQUESTS);
        forbidden(mvc.perform(get("/bid-documents/" + UUID.randomUUID())), AdminMenu.BID_REQUESTS);
    }

    // TC-PERM-029
    @Test
    @DisplayName("공고요구표_입찰요청메뉴만있어도열림")
    void 공고요구표_입찰요청메뉴만있어도열림() throws Exception {
        loginAs(adminWith(grade("입찰 담당", AdminMenu.BID_REQUESTS)));

        mvc.perform(get("/admin/notices/" + UUID.randomUUID() + "/compliance-matrix")).andExpect(status().isOk());
        forbidden(mvc.perform(patch("/admin/notices/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                .content("{}")), AdminMenu.NOTICES);
    }

    // TC-PERM-032
    @Test
    @DisplayName("로그인안함과고객_확인기는지나보냄_401과403은보안설정")
    void 인증실패와관리자아님_확인기는관여안함() throws Exception {
        AdminMenuAccessInterceptor interceptor = new AdminMenuAccessInterceptor(new AdminAccessService(gradeRepository));
        HandlerMethod handler = new HandlerMethod(new NoticeAdminController(noticeService, null),
                NoticeAdminController.class.getMethod("listNotices", Pageable.class));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/admin/notices");

        SecurityContextHolder.clearContext();
        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler)).isTrue();
        loginAs(customer("c@test.com"));
        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler)).isTrue();
    }

    // TC-PERM-013
    @Test
    @DisplayName("IT-12-099 3 권한바뀜_같은토큰_다음요청부터반영")
    void 권한바뀜_같은토큰_다음요청부터반영() throws Exception {
        AdminGrade superGrade = superGrade();
        Member a = adminWith(superGrade);
        adminWith(superGrade);
        AdminGrade members = grade("회원 담당", AdminMenu.MEMBERS);
        grades.add(members);
        loginAs(a);

        mvc.perform(put("/admin/admins/" + a.getId() + "/grade").contentType(MediaType.APPLICATION_JSON)
                .content("{\"gradeId\":\"" + members.getId() + "\"}")).andExpect(status().isOk());

        loginAs(a);
        forbidden(mvc.perform(get("/admin/grades")), AdminMenu.ADMIN_PERMISSIONS);
        mvc.perform(get("/admin/members")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("관리자권한메뉴는_등급에줄수없고_수퍼관리자만엶")
    void 관리자권한메뉴_수퍼관리자만() {
        assertThat(AdminMenu.grantableMenus()).doesNotContain(AdminMenu.ADMIN_PERMISSIONS).hasSize(12);
        assertThat(superGrade().openMenus()).contains(AdminMenu.ADMIN_PERMISSIONS);
        assertThat(allGrantable("메뉴 전부").openMenus()).doesNotContain(AdminMenu.ADMIN_PERMISSIONS);
        assertThat(Optional.ofNullable(AdminMenuAccessInterceptor.requiredMenus(
                handler(UnmarkedAdminController.class, "unmarked"), "/admin/test-unmarked")))
                .contains(List.of(AdminMenu.ADMIN_PERMISSIONS));
    }

    static HandlerMethod handler(Class<?> type, String method) {
        try {
            return new HandlerMethod(controller(type), type.getMethod(method));
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 생성자 인자를 모두 목으로 채운 컨트롤러 */
    static <T> T controller(Class<T> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            Object[] args = new Object[constructor.getParameterCount()];
            for (int i = 0; i < args.length; i++) {
                args[i] = mock(constructor.getParameterTypes()[i]);
            }
            return type.cast(constructor.newInstance(args));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 메뉴 표시를 달지 않은 시험용 관리자 기능 */
    @org.springframework.web.bind.annotation.RestController
    @org.springframework.web.bind.annotation.RequestMapping("/admin/test-unmarked")
    static class UnmarkedAdminController {
        @org.springframework.web.bind.annotation.GetMapping
        public String unmarked() {
            return "ok";
        }
    }
}
