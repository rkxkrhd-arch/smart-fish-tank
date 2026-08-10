package com.smartfishtank.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.global.security.DeviceApiKeyFilter;
import com.smartfishtank.global.security.JwtAccessDeniedHandler;
import com.smartfishtank.global.security.JwtAuthenticationEntryPoint;
import com.smartfishtank.global.security.JwtAuthenticationFilter;
import com.smartfishtank.global.security.JwtProperties;
import com.smartfishtank.global.security.JwtTokenProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Spring Security 설정 — FIX-2: 디바이스 체인과 사용자 체인을 물리적으로 분리한다.
 *
 * <ul>
 *   <li>{@code deviceFilterChain} (@Order 1) — {@code /api/v1/ingest/**}, X-Device-Key 인증</li>
 *   <li>{@code appFilterChain} (@Order 2) — 그 외 전체, JWT 인증 (Swagger/actuator/auth는 permit)</li>
 * </ul>
 *
 * <p>필터는 각 체인 전용으로 직접 생성한다(스프링 빈으로 등록하지 않아 전역 서블릿
 * 필터로 중복 적용되는 것을 막는다).
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    private static final String[] PUBLIC_PATHS = {
            "/api/v1/auth/**",
            "/api/v1/species",
            "/api/v1/species/**",
            // 임시: 사용자 인증(-58) 구현 전까지 개방. -58 이후 제거하고 JWT 인증으로 전환.
            "/api/v1/tanks/**",
            // 알림 조회(-189). push-tokens·users 와 같은 이유로 두 줄이 다 필요하다 —
            // "/api/v1/alerts/**" 는 "/api/v1/alerts" 자체를 매칭하지 않는다.
            // 빠지면 anyRequest().authenticated() 에 걸려 컨트롤러가 아예 호출되지 않는다(로그도 없다).
            // 목록·개수는 "/api/v1/tanks/**" 로 통과하지만 상세와 읽음은 이 두 줄이 없으면 401 이다.
            "/api/v1/alerts",
            "/api/v1/alerts/**",
            // push-tokens 는 두 줄 모두 필요하다 —
            // POST 는 정확히 "/api/v1/push-tokens", DELETE 는 "/{token}" 경로변수를 붙인다.
            "/api/v1/push-tokens",
            "/api/v1/push-tokens/**",
            // 온보딩(-221). POST /users 는 신원 없이 부르는 유일한 API 다 —
            // 서버가 userId 를 새로 만들어 주므로 앱이 보낼 식별자가 없다.
            // push-tokens 와 같은 이유로 두 줄이 다 필요하다:
            // "/api/v1/users/**" 는 "/api/v1/users" 자체를 매칭하지 않는다.
            // TODO(-192): JWT 도입 시 GET /users/me 는 이 와일드카드에서 빼야 한다.
            "/api/v1/users",
            "/api/v1/users/**",
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/actuator/health",
            "/actuator/info",
            "/error"
    };

    private final ObjectMapper objectMapper;
    private final String deviceApiKey;

    public SecurityConfig(ObjectMapper objectMapper,
                          @Value("${device.api-key:}") String deviceApiKey) {
        this.objectMapper = objectMapper;
        this.deviceApiKey = deviceApiKey;
    }

    /** 디바이스(Jetson 등) 전용 체인 — X-Device-Key 인증, JWT 필터 미적용. */
    @Bean
    @Order(1)
    public SecurityFilterChain deviceFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/api/v1/ingest/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .addFilterBefore(new DeviceApiKeyFilter(deviceApiKey, objectMapper),
                        UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** 사용자(앱) 및 나머지 전체 체인 — JWT 인증. */
    @Bean
    @Order(2)
    public SecurityFilterChain appFilterChain(HttpSecurity http, JwtTokenProvider tokenProvider) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(new JwtAuthenticationEntryPoint(objectMapper))
                        .accessDeniedHandler(new JwtAccessDeniedHandler(objectMapper)))
                .addFilterBefore(new JwtAuthenticationFilter(tokenProvider),
                        UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** 비밀번호 해시 — 로그인/회원가입(다음 단계)에서 사용. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
