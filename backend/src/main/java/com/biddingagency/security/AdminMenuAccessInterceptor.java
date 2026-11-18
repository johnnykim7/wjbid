package com.biddingagency.security;

import com.biddingagency.domain.admin.AdminException;
import com.biddingagency.domain.admin.AdminMenu;
import com.biddingagency.domain.admin.service.AdminAccessService;
import com.biddingagency.domain.member.entity.Member;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.UrlPathHelper;

import java.util.List;

/**
 * 관리자 메뉴 권한 확인 (CR-207, BIZ-155). 로그인과 역할은 보안 설정이 먼저 가르고, 여기서는 관리자만 본다.
 * 막으면 403 ADMIN_MENU_FORBIDDEN 과 막은 메뉴를 준다.
 *
 * 고객과 같이 쓰는 입찰 경로(/bid-requests, /bid-documents)는 컨트롤러에 메뉴 표시를 달 수 없어 경로로 가른다.
 * 고객은 지금처럼 자기 건만 쓰고, 관리자는 입찰 요청 관리 메뉴가 있어야 한다.
 */
@Component
@RequiredArgsConstructor
public class AdminMenuAccessInterceptor implements HandlerInterceptor {

    private static final UrlPathHelper PATHS = new UrlPathHelper();
    private static final List<AdminMenu> SUPER_ONLY = List.of(AdminMenu.ADMIN_PERMISSIONS);

    private final AdminAccessService adminAccessService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        Member member = currentMember();
        if (member == null || !member.isAdmin()) {
            return true;
        }
        List<AdminMenu> required = requiredMenus(method, PATHS.getPathWithinApplication(request));
        if (required == null || required.isEmpty()) {
            return true;
        }
        List<AdminMenu> open = adminAccessService.openMenus(member);
        if (required.stream().anyMatch(open::contains)) {
            return true;
        }
        throw AdminException.menuForbidden(required.get(0));
    }

    /**
     * 그 기능을 여는 메뉴. 빈 목록은 관리자면 누구나, null 은 메뉴 권한과 상관없는 기능이다.
     */
    static List<AdminMenu> requiredMenus(HandlerMethod method, String path) {
        AdminMenuAccess mark = AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), AdminMenuAccess.class);
        if (mark == null) {
            mark = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), AdminMenuAccess.class);
        }
        if (mark != null) {
            if (mark.anyAdmin()) {
                return List.of();
            }
            return mark.value().length == 0 ? SUPER_ONLY : List.of(mark.value());
        }
        if (isUnder(path, "/admin")) {
            return SUPER_ONLY;
        }
        if (isUnder(path, "/bid-requests") || isUnder(path, "/bid-documents")) {
            return List.of(AdminMenu.BID_REQUESTS);
        }
        return null;
    }

    private static boolean isUnder(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }

    private static Member currentMember() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof CustomUserDetails user)) {
            return null;
        }
        return user.getMember();
    }
}
