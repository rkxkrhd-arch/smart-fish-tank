package com.smartfishtank.global.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 인증 실패(401)·인가 실패(403) 응답 본문. <b>여기서 고정하는 것은 앱이 읽는 계약</b>이다.
 *
 * <p>이 두 핸들러는 {@code SecurityConfig.appFilterChain} 이 요청을 거절할 때만 불린다.
 * 그래서 정상 경로 테스트로는 한 번도 실행되지 않는다 — 거절이 HTML 로그인 페이지나
 * 빈 본문으로 나가도 아무도 모른다. 앱은 {@code error.code} 를 보고 재로그인 여부를
 * 판단하므로, 포맷이 어긋나면 사용자는 "아무 일도 안 일어나는" 화면을 본다.
 *
 * <p>401 과 403 의 코드가 서로 다른지도 같이 고정한다. 두 코드가 같아지면 앱이
 * "토큰이 없다(다시 로그인)" 와 "권한이 없다(로그인해도 소용없다)" 를 구분할 수 없다.
 */
class JwtErrorResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/tanks/1/alerts");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @Test
    @DisplayName("인증이 없으면 401 과 A001 을 공통 실패 포맷으로 돌려준다")
    void 미인증은_401_A001이다() throws Exception {
        new JwtAuthenticationEntryPoint(objectMapper)
                .commence(request, response, new InsufficientAuthenticationException("no token"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(response.getCharacterEncoding()).isEqualToIgnoringCase("UTF-8");

        var body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("error").get("code").asText()).isEqualTo("A001");
        assertThat(body.get("error").get("message").asText()).isEqualTo("인증이 필요합니다.");
    }

    @Test
    @DisplayName("권한이 모자라면 403 과 A002 를 공통 실패 포맷으로 돌려준다")
    void 인가실패는_403_A002다() throws Exception {
        new JwtAccessDeniedHandler(objectMapper)
                .handle(request, response, new AccessDeniedException("denied"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(response.getCharacterEncoding()).isEqualToIgnoringCase("UTF-8");

        var body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("success").asBoolean()).isFalse();
        assertThat(body.get("error").get("code").asText()).isEqualTo("A002");
        assertThat(body.get("error").get("message").asText()).isEqualTo("접근 권한이 없습니다.");
    }
}
