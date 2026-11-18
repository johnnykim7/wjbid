package com.biddingagency.config;

import com.biddingagency.security.AdminMenuAccessInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 관리자 메뉴 권한 확인을 모든 요청에 건다. 어느 요청을 볼지는 확인기가 가른다 (CR-207) */
@Configuration
@RequiredArgsConstructor
public class AdminMenuWebConfig implements WebMvcConfigurer {

    private final AdminMenuAccessInterceptor adminMenuAccessInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(adminMenuAccessInterceptor);
    }
}
