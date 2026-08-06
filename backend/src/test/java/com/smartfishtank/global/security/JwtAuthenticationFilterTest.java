package com.smartfishtank.global.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 사용자 요청의 인증 부착. <b>여기서 고정하는 것은 두 가지</b>다.
 *
 * <ol>
 *   <li>무효한 토큰이 SecurityContext 에 <b>실리지 않는다</b> — 실리면 그 뒤 모든 인가 판단이 무의미해진다</li>
 *   <li>무효한 토큰이어도 <b>필터 체인은 끊기지 않는다</b> — 이 필터는 인증을 "부착만" 하고,
 *       거절은 {@code SecurityFilterChain.authorizeHttpRequests} 가 한다</li>
 * </ol>
 *
 * <p>2번이 특히 조용한 위험이다. 여기서 예외를 던지거나 체인을 끊으면
 * {@code SecurityConfig.PUBLIC_PATHS} 로 열어 둔 경로들(온보딩 {@code POST /api/v1/users} 등)이
 * <b>망가진 Authorization 헤더 하나에</b> 같이 죽는다. 그 경로들은 애초에 토큰이 없거나
 * 이상해도 통과해야 하는 경로다.
 *
 * <p>⚠️ {@link SecurityContextHolder} 는 ThreadLocal 이다. 이 필터는 컨텍스트를 채우기만 하고
 * 비우지 않으므로(비우는 것은 스프링 시큐리티의 바깥 필터 몫이다), 테스트마다 직접 비운다.
 * 안 비우면 <b>앞 테스트의 인증이 뒤 테스트를 통과시킨다</b>.
 */
class JwtAuthenticationFilterTest {

    private static final String SECRET = "unit-test-secret-key-please-do-not-shorten-0123456789";

    private final JwtTokenProvider provider =
            new JwtTokenProvider(new JwtProperties(SECRET, 1800, 1209600));
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(provider);

    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private MockFilterChain chain;

    @BeforeEach
    void setUp() {
        request = new MockHttpServletRequest("GET", "/api/v1/tanks/1");
        response = new MockHttpServletResponse();
        chain = new MockFilterChain();   // MockFilterChain 은 한 번만 통과시킨다 — 테스트마다 새로 만든다
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Authentication authenticationInContext() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    /** 체인이 실제로 다음으로 넘어갔는지 — MockFilterChain 은 통과해야만 request 를 기억한다. */
    private boolean chainProceeded() {
        return chain.getRequest() != null;
    }

    // --- 인증이 실려야 하는 경우 ------------------------------------------

    @Test
    @DisplayName("유효한 Bearer 토큰이면 SecurityContext 에 인증이 실린다")
    void 유효한_토큰은_인증을_싣는다() throws Exception {
        String token = provider.createAccessToken("42", List.of("ROLE_USER"));
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);

        filter.doFilter(request, response, chain);

        Authentication authentication = authenticationInContext();
        assertThat(authentication).isNotNull();
        assertThat(authentication.getName()).isEqualTo("42");
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
        assertThat(chainProceeded()).isTrue();
    }

    // --- 인증이 실리면 안 되는 경우 ---------------------------------------

    @Test
    @DisplayName("🔴 만료된 토큰은 인증을 싣지 않는다 — 그리고 요청은 그대로 통과한다")
    void 만료된_토큰은_인증을_싣지_않는다() throws Exception {
        String expired = new JwtTokenProvider(new JwtProperties(SECRET, -60, 1209600))
                .createAccessToken("42", List.of("ROLE_USER"));
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + expired);

        filter.doFilter(request, response, chain);

        assertThat(authenticationInContext()).isNull();
        assertThat(chainProceeded()).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);   // 이 필터는 스스로 거절하지 않는다
    }

    @Test
    @DisplayName("🔴 위조된 토큰은 인증을 싣지 않는다")
    void 위조된_토큰은_인증을_싣지_않는다() throws Exception {
        String forged = new JwtTokenProvider(
                new JwtProperties("another-issuer-secret-key-completely-different-9876543210", 1800, 1209600))
                .createAccessToken("42", List.of("ROLE_ADMIN"));
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + forged);

        filter.doFilter(request, response, chain);

        assertThat(authenticationInContext()).isNull();
        assertThat(chainProceeded()).isTrue();
    }

    @Test
    @DisplayName("Authorization 헤더가 아예 없으면 인증 없이 통과한다")
    void 헤더가_없으면_인증없이_통과한다() throws Exception {
        filter.doFilter(request, response, chain);

        assertThat(authenticationInContext()).isNull();
        assertThat(chainProceeded()).isTrue();
    }

    // 값을 작은따옴표로 감싼 이유: CsvSource 는 따옴표 없는 값의 앞뒤 공백을 지운다.
    // 'Bearer ' 처럼 뒤 공백 자체가 검사 대상인 칸이 있어서 감싸지 않으면 다른 것을 검사하게 된다.
    @ParameterizedTest(name = "[{index}] Authorization: \"{0}\" — {1}")
    @CsvSource(delimiter = '|', value = {
            "''               | 빈 헤더",
            "'   '            | 공백뿐인 헤더",
            "'Token abc.def'  | Bearer 가 아닌 스킴",
            "'Basic dXNlcjpw' | Basic 인증 헤더",
            "'Bearer '        | Bearer 뒤가 비어 있다",
            "'Bearer    '     | Bearer 뒤가 공백뿐이다",
            "'BearerX abc'    | 접두어가 비슷하지만 다르다",
    })
    @DisplayName("🔴 헤더가 규격에 맞지 않으면 인증 없이 통과한다 — 예외로 터지지 않는다")
    void 규격에_맞지않는_헤더는_인증없이_통과한다(String header, String why) throws Exception {
        request.addHeader(HttpHeaders.AUTHORIZATION, header);

        filter.doFilter(request, response, chain);

        assertThat(authenticationInContext()).as(why).isNull();
        assertThat(chainProceeded()).as(why).isTrue();
    }

    @Test
    @DisplayName("접두어 대소문자를 가린다 — \"bearer\" 는 인증이 실리지 않는다(현재 동작)")
    void 소문자_bearer는_인식되지_않는다() throws Exception {
        // ⚠️ 현재 동작을 그대로 고정한 것이지 "옳다" 는 뜻이 아니다.
        // RFC 7235 는 인증 스킴 이름을 대소문자 무시로 본다. 클라이언트가 "bearer" 로
        // 보내면 토큰이 멀쩡해도 비인증으로 처리된다 — 바꾸려면 별도 티켓이다.
        String token = provider.createAccessToken("42", List.of("ROLE_USER"));
        request.addHeader(HttpHeaders.AUTHORIZATION, "bearer " + token);

        filter.doFilter(request, response, chain);

        assertThat(authenticationInContext()).isNull();
        assertThat(chainProceeded()).isTrue();
    }
}
