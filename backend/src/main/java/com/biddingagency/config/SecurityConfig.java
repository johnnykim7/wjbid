package com.biddingagency.config;

import com.biddingagency.security.JwtAuthenticationFilter;
import com.biddingagency.security.sns.CookieAuthorizationRequestRepository;
import com.biddingagency.security.sns.NoStoreAuthorizedClientRepository;
import com.biddingagency.security.sns.SnsAuthorizationRequestResolver;
import com.biddingagency.security.sns.SnsLoginHandlers;
import jakarta.servlet.DispatcherType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import org.springframework.beans.factory.annotation.Value;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Security Configuration
 *
 * Configures Spring Security with JWT authentication
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final UserDetailsService userDetailsService;

    @Value("${APP_CORS_ALLOWED_ORIGINS:}")
    private String extraCorsOrigins;

    @Bean
    // SNS 처리기는 회원 서비스를 거쳐 이 설정의 PasswordEncoder 를 쓰므로 필드가 아니라 여기서 받아 순환을 피한다
    public SecurityFilterChain filterChain(HttpSecurity http,
                                           CookieAuthorizationRequestRepository snsAuthorizationRequestRepository,
                                           SnsAuthorizationRequestResolver snsAuthorizationRequestResolver,
                                           SnsLoginHandlers snsLoginHandlers) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // 오류 응답을 쓰는 내부 재요청(/error)에는 JWT 필터가 돌지 않아 미인증으로 보인다.
                        // 막으면 500·404·400 이 전부 401 로 바뀌어 FE 가 세션 만료로 처리한다(CR-130).
                        // 권한 검사는 원래 요청에서 이미 끝났다. 밖에서 /error 를 직접 부르는 요청은 계속 인증 필요.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()

                        // Public endpoints
                        .requestMatchers("/auth/**").permitAll()
                        // CR-146: SNS 로그인 시작과 SNS 가 돌려보내는 주소
                        .requestMatchers("/oauth2/**", "/login/oauth2/**").permitAll()
                        .requestMatchers("/actuator/**").permitAll()
                        .requestMatchers("/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()

                        // FlowGuard — 헬스체크 + Validation API (내부 네트워크 전용)
                        .requestMatchers(HttpMethod.GET, "/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/validation/**").permitAll()

                        // MCP Server — Aimbase에서 server-to-server 호출 (JWT 불필요, CR-002)
                        // 로그인 대신 Aimbase 열쇠를 McpAccessFilter 가 확인한다 (CR-144, BIZ-061)
                        .requestMatchers("/mcp/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/mcp").permitAll()

                        // Public read endpoints (opportunities)
                        .requestMatchers(HttpMethod.GET, "/opportunities/**").permitAll()

                        // Public read endpoints (pricing)
                        .requestMatchers(HttpMethod.GET, "/pricing/**").permitAll()

                        // CR-153: 고객 화면 사진 목록과 올린 사진 파일은 로그인 전 화면에도 나온다
                        .requestMatchers(HttpMethod.GET, "/site-photos/**").permitAll()

                        // CR-132: 1:1 문의는 비로그인도 접수한다. 토큰이 있으면 필터가 인증을 넣어 회원과 묶인다
                        .requestMatchers(HttpMethod.GET, "/inquiries/types").permitAll()
                        .requestMatchers(HttpMethod.GET, "/inquiries/attachment-rules").permitAll()
                        .requestMatchers(HttpMethod.POST, "/inquiries").permitAll()

                        // Admin endpoints
                        // 자료실 브라우저 내려받기는 토큰 대신 받기 허가 때 받은 일회용 표를 본다 (CR-206)
                        .requestMatchers(HttpMethod.GET, "/admin/shared-files/download/*").permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")

                        // 관리자는 여기에 더해 메뉴 권한을 본다. 고객과 같이 쓰는 입찰 경로는 입찰 요청 관리 메뉴다
                        // (AdminMenuAccessInterceptor, CR-207)

                        // Bid document endpoints (admin only for editing)
                        .requestMatchers("/bid-documents/**").hasRole("ADMIN")

                        // Customer + Admin endpoints
                        .requestMatchers("/bid-requests/**").hasAnyRole("CUSTOMER", "ADMIN")
                        .requestMatchers("/bookmarks/**").hasAnyRole("CUSTOMER", "ADMIN")
                        .requestMatchers("/members/**").authenticated()

                        // All other requests require authentication
                        .anyRequest().authenticated()
                )
                // 인증 실패(미인증·토큰 만료/무효)는 401 — FE가 401만 보고 세션 만료 처리.
                // 권한 부족(인증은 됐으나 ROLE 불일치)은 기본 403 유지 → 둘을 구분.
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                )
                // CR-146: 네이버, 카카오 로그인. 세션 없이 로그인 요청은 서명한 쿠키에, SNS 토큰은 남기지 않는다
                .oauth2Login(oauth -> oauth
                        .authorizationEndpoint(a -> a
                                .authorizationRequestRepository(snsAuthorizationRequestRepository)
                                .authorizationRequestResolver(snsAuthorizationRequestResolver))
                        .authorizedClientRepository(new NoStoreAuthorizedClientRepository())
                        .successHandler(snsLoginHandlers)
                        .failureHandler(snsLoginHandlers)
                )
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
        authProvider.setUserDetailsService(userDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authConfig) throws Exception {
        return authConfig.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        List<String> origins = new ArrayList<>(List.of(
                "http://localhost:3000",
                "http://localhost:3183",
                "http://localhost:3184",
                "http://localhost:5173",
                "http://localhost:5174",
                "http://59.8.160.12:3183",
                "http://59.8.160.12:3184"
        ));
        if (extraCorsOrigins != null && !extraCorsOrigins.isBlank()) {
            origins.addAll(Arrays.asList(extraCorsOrigins.split(",")));
        }
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
