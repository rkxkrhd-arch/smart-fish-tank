package com.smartfishtank.global.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 토큰 검증기. <b>여기서 고정하는 것은 "무엇이 거부되는가"</b> 다.
 *
 * <p>{@link JwtTokenProvider#validateToken(String)} 이 true 를 돌려주면 그 뒤로는 아무도
 * 다시 묻지 않는다 — {@link JwtAuthenticationFilter} 가 곧바로 SecurityContext 에 인증을
 * 싣는다. 그래서 만료·위조·형식파손이 <b>전부 false 로 떨어지는지</b>가 이 클래스의 전부다.
 *
 * <h2>왜 스프링 컨텍스트가 없는가</h2>
 *
 * 이 클래스가 의존하는 것은 {@link JwtProperties} 하나뿐이다(생성자 주입). 컨텍스트를 띄우면
 * 만료 토큰을 만들려고 시계를 흔들거나 프로퍼티를 덮어써야 하는데, 여기서는 <b>유효기간이
 * 음수인 provider</b> 를 하나 더 만들면 끝난다. 컨테이너도 브로커도 필요 없다.
 *
 * <p>⚠️ 시크릿은 HS256 이라 32바이트 이상이어야 한다({@code Keys.hmacShaKeyFor} 가
 * 짧으면 예외를 던진다). 아래 상수 길이를 줄이지 마라.
 */
class JwtTokenProviderTest {

    private static final String SECRET = "unit-test-secret-key-please-do-not-shorten-0123456789";
    private static final String OTHER_SECRET = "another-issuer-secret-key-completely-different-9876543210";

    private final JwtTokenProvider provider = providerWithValidity(1800);

    /** 유효기간만 다른 provider. 음수를 주면 "이미 만료된" 토큰을 만들 수 있다. */
    private static JwtTokenProvider providerWithValidity(long seconds) {
        return new JwtTokenProvider(new JwtProperties(SECRET, seconds, 1209600));
    }

    // --- 통과해야 하는 것 -------------------------------------------------

    @Test
    @DisplayName("방금 발급한 토큰은 검증을 통과하고 subject·권한이 그대로 나온다")
    void 발급한_토큰은_왕복한다() {
        String token = provider.createAccessToken("42", List.of("ROLE_USER", "ROLE_ADMIN"));

        assertThat(provider.validateToken(token)).isTrue();

        Authentication authentication = provider.getAuthentication(token);
        assertThat(authentication.getName()).isEqualTo("42");
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER", "ROLE_ADMIN");
        // stateless — 자격증명은 담지 않는다(DB 조회가 없다는 설계의 표현이다).
        assertThat(authentication.getCredentials()).isNull();
    }

    // --- 막아야 하는 것 ---------------------------------------------------

    @Test
    @DisplayName("🔴 만료된 토큰은 거부된다")
    void 만료된_토큰은_거부된다() {
        // 유효기간 -60초 = 발급 시점에 이미 60초 전에 죽은 토큰.
        String expired = providerWithValidity(-60).createAccessToken("42", List.of("ROLE_USER"));

        assertThat(provider.validateToken(expired)).isFalse();
    }

    @Test
    @DisplayName("🔴 다른 비밀키로 서명된 토큰(위조)은 거부된다")
    void 서명이_다른_토큰은_거부된다() {
        // 클레임은 완벽하게 정상이다. 다른 것은 서명뿐 —
        // 즉 "내용만 보고 통과시키지 않는가" 를 묻는다.
        String forged = new JwtTokenProvider(new JwtProperties(OTHER_SECRET, 1800, 1209600))
                .createAccessToken("42", List.of("ROLE_ADMIN"));

        assertThat(provider.validateToken(forged)).isFalse();
    }

    @Test
    @DisplayName("🔴 서명이 아예 없는 토큰(alg=none)은 거부된다")
    void 서명없는_토큰은_거부된다() {
        // 서명을 붙이지 않고 만든 JWT. 파서가 unsecured 토큰을 받아주면
        // 누구나 subject 를 마음대로 적어 보낼 수 있다.
        String unsigned = Jwts.builder().subject("42").claim("roles", List.of("ROLE_ADMIN")).compact();

        assertThat(provider.validateToken(unsigned)).isFalse();
    }

    @Test
    @DisplayName("🔴 형식이 깨진 문자열은 거부된다")
    void 형식이_깨진_토큰은_거부된다() {
        assertThat(provider.validateToken("not.a.jwt")).isFalse();
        assertThat(provider.validateToken("aaaa")).isFalse();
    }

    @ParameterizedTest(name = "[{index}] \"{0}\"")
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("🔴 null·빈 문자열·공백은 예외로 터지지 않고 false 가 된다")
    void 빈_토큰은_예외없이_거부된다(String token) {
        // 여기서 예외가 새어 나가면 필터가 500 을 내며 요청 전체가 죽는다.
        // JwtException 이 아니라 IllegalArgumentException 이 나는 경로라
        // validateToken 의 catch 가 두 타입을 다 잡는지가 걸려 있다.
        assertThat(provider.validateToken(token)).isFalse();
    }

    // --- 권한 클레임 해석 -------------------------------------------------

    @Test
    @DisplayName("roles 클레임이 없으면 권한 없이 인증된다 — 권한을 지어내지 않는다")
    void roles가_없으면_권한이_비어있다() {
        String token = provider.createAccessToken("42", null);

        assertThat(provider.getAuthentication(token).getAuthorities()).isEmpty();
    }

    @Test
    @DisplayName("roles 가 컬렉션이 아니면 무시한다 — 문자열 하나를 권한으로 승격시키지 않는다")
    void roles가_컬렉션이_아니면_무시한다() {
        // 손으로 만든 토큰: roles 를 배열이 아니라 문자열로 넣었다.
        // 서명은 정상이므로 검증은 통과하고, 권한 해석 단계에서만 갈린다.
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .subject("42")
                .claim("roles", "ROLE_ADMIN")
                .signWith(key)
                .compact();

        assertThat(provider.validateToken(token)).isTrue();
        assertThat(provider.getAuthentication(token).getAuthorities()).isEmpty();
    }

    @Test
    @DisplayName("roles 가 빈 목록이면 권한도 빈 목록이다")
    void roles가_빈_목록이면_권한도_비어있다() {
        String token = provider.createAccessToken("42", List.of());

        assertThat(provider.getAuthentication(token).getAuthorities()).isEmpty();
    }

    @Test
    @DisplayName("🔴 무효한 토큰에 getAuthentication 을 부르면 null 이 아니라 예외다")
    void 무효한_토큰의_인증객체_요청은_예외다() {
        // 이 계약이 중요한 이유: getAuthentication 은 스스로 검증하지 않는다.
        // 호출자가 validateToken 을 먼저 부르지 않으면 조용히 통과하는 게 아니라 터진다.
        // 즉 "검증 없이 인증 객체만 꺼내 쓰는" 코드는 만들 수 없다.
        String forged = new JwtTokenProvider(new JwtProperties(OTHER_SECRET, 1800, 1209600))
                .createAccessToken("42", List.of("ROLE_ADMIN"));

        assertThatThrownBy(() -> provider.getAuthentication(forged))
                .isInstanceOf(io.jsonwebtoken.JwtException.class);
    }
}
