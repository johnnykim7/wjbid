package com.biddingagency.security;

import com.biddingagency.domain.admin.AdminMenu;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CR-207 관리자 기능 훑기 (TC-PERM-016, BIZ-155). 새 관리자 기능에 메뉴 표시를 빠뜨리면 여기서 이름이 나온다.
 * 표시를 빠뜨린 기능을 일반 등급이 부르면 403 인 것은 AdminMenuAccessInterceptorTest 가 본다.
 */
class AdminMenuMappingScanTest {

    private static final Set<String> SUPER_OR_ANY_ADMIN = Set.of(
            "AdminMeController", "AdminGradeController", "AdminAccountController", "FederalContractAdminController");

    @Test
    @DisplayName("IT-12-103 1 관리자기능훑기_메뉴표시없는기능은_내권한과수퍼관리자전용뿐")
    void 관리자기능훑기_메뉴표시없으면_수퍼관리자만() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();

        List<String> unmarked = new ArrayList<>();
        Set<String> superOrAnyAdmin = new TreeSet<>();
        int adminHandlers = 0;
        for (BeanDefinition candidate : scanner.findCandidateComponents("com.biddingagency")) {
            Class<?> type = Class.forName(candidate.getBeanClassName());
            if (type.getName().contains("Test")) {
                continue;
            }
            beans.registerBeanDefinition(type.getName(), new RootBeanDefinition(type));
            RequestMapping classMapping = AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
            String[] prefixes = classMapping == null || classMapping.path().length == 0
                    ? new String[]{""} : classMapping.path();
            for (Method method : type.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) {
                    continue;
                }
                String[] paths = mapping.path().length == 0 ? new String[]{""} : mapping.path();
                for (String prefix : prefixes) {
                    for (String path : paths) {
                        String full = prefix + path;
                        if (!full.startsWith("/admin")) {
                            continue;
                        }
                        adminHandlers++;
                        if (AnnotatedElementUtils.findMergedAnnotation(method, AdminMenuAccess.class) == null
                                && AnnotatedElementUtils.findMergedAnnotation(type, AdminMenuAccess.class) == null) {
                            unmarked.add(type.getSimpleName() + "." + method.getName() + " " + full);
                        }
                        List<AdminMenu> required = AdminMenuAccessInterceptor.requiredMenus(
                                new HandlerMethod(type.getName(), beans, method), full);
                        if (required.isEmpty() || required.equals(List.of(AdminMenu.ADMIN_PERMISSIONS))) {
                            superOrAnyAdmin.add(type.getSimpleName());
                        }
                    }
                }
            }
        }

        assertThat(adminHandlers).isGreaterThan(100);
        assertThat(unmarked).as("메뉴 표시가 없는 관리자 기능").isEmpty();
        assertThat(superOrAnyAdmin).as("모든 관리자 또는 수퍼관리자만 여는 기능").isEqualTo(new TreeSet<>(SUPER_OR_ANY_ADMIN));
    }
}
