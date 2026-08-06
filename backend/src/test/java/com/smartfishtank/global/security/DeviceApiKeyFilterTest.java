package com.smartfishtank.global.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 디바이스 주입 경로({@code /api/v1/ingest/**})의 문지기.
 * <b>여기서 고정하는 것은 "틀린 키가 실제로 막히는가"</b> 다.
 *
 * <p>{@code TelemetryIngestApiTest} 는 <b>키가 설정되지 않은</b> 상태에서 경로가 살아 있는지만
 * 확인한다(그 클래스 주석에 "키가 설정된 상태에서 틀린 키가 401 이 되는지는 별도 컨텍스트가
 * 필요해 여기서 다루지 않는다" 고 적혀 있다). 그 빈칸이 여기다 — 필터를 직접 만들면
 * 스프링 컨텍스트 없이 설정된 키와 틀린 키를 같은 테스트 안에서 다룰 수 있다.
 *
 * <h2>🔴 미설정이면 통과시킨다</h2>
 *
 * {@code device.api-key} 기본값은 빈 문자열이고({@code application.yml}),
 * 그 경우 필터는 <b>경고 로그만 남기고 인증 없이 통과시킨다</b>. dev 편의 장치다.
 * 아래 "키 미설정" 테스트들은 그 동작이 <b>의도된 것임을 문서로 고정</b>하는 동시에,
 * prod 에서 키 주입을 빠뜨리면 무엇이 열리는지를 눈에 보이게 남긴다.
 *
 * <p>⚠️ {@link SecurityContextHolder} 는 ThreadLocal 이라 테스트마다 비운다.
 * 이 필터는 통과시킬 때 {@code ROLE_DEVICE} 를 심고 지우지 않는다.
 */
class DeviceApiKeyFilterTest {

    private static final String CONFIGURED_KEY = "device-api-key-for-unit-test";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private MockFilterChain chain;

    @BeforeEach
    void setUp() {
        request = new MockHttpServletRequest("POST", "/api/v1/ingest/telemetry");
        response = new MockHttpServletResponse();
        chain = new MockFilterChain();
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private DeviceApiKeyFilter filterWithKey(String configuredKey) {
        return new DeviceApiKeyFilter(configuredKey, objectMapper);
    }

    private boolean chainProceeded() {
        return chain.getRequest() != null;
    }

    // --- 키가 설정된 경우(= prod) -----------------------------------------

    @Test
    @DisplayName("키가 일치하면 통과하고 ROLE_DEVICE 로 인증된다")
    void 키가_일치하면_통과한다() throws Exception {
        request.addHeader(DeviceApiKeyFilter.DEVICE_KEY_HEADER, CONFIGURED_KEY);

        filterWithKey(CONFIGURED_KEY).doFilter(request, response, chain);

        assertThat(chainProceeded()).isTrue();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.getName()).isEqualTo("device");
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_DEVICE");
    }

    @Test
    @DisplayName("🔴 키가 틀리면 401 이고 컨트롤러까지 가지 않는다")
    void 키가_틀리면_401이다() throws Exception {
        request.addHeader(DeviceApiKeyFilter.DEVICE_KEY_HEADER, "wrong-key");

        filterWithKey(CONFIGURED_KEY).doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        // 체인이 끊겼는지가 핵심이다. 401 을 쓰고도 체인을 계속 태우면
        // 컨트롤러가 실행돼 데이터가 들어가 버린다.
        assertThat(chainProceeded()).isFalse();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @ParameterizedTest(name = "[{index}] X-Device-Key = {0}")
    @NullSource
    @ValueSource(strings = {"", "   ", "device-api-key-for-unit-tes", "DEVICE-API-KEY-FOR-UNIT-TEST"})
    @DisplayName("🔴 헤더 누락·빈 값·한 글자 차이·대소문자 차이는 모두 401 이다")
    void 어긋난_키는_모두_401이다(String provided) throws Exception {
        if (provided != null) {
            request.addHeader(DeviceApiKeyFilter.DEVICE_KEY_HEADER, provided);
        }

        filterWithKey(CONFIGURED_KEY).doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(chainProceeded()).isFalse();
    }

    @Test
    @DisplayName("401 응답은 공통 실패 포맷 JSON 이다 — 앱이 파싱할 수 있어야 한다")
    void 거절_응답은_공통_JSON_포맷이다() throws Exception {
        filterWithKey(CONFIGURED_KEY).doFilter(request, response, chain);

        // startsWith 인 이유: setCharacterEncoding 이 Content-Type 뒤에 charset 을 덧붙인다.
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(response.getCharacterEncoding()).isEqualToIgnoringCase("UTF-8");

        var body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("success").asBoolean()).isFalse();
        // ⚠️ 현재 동작을 그대로 적는다. 상태코드는 401 인데 본문 코드는 C001
        // (INVALID_INPUT_VALUE = 입력값 오류)이다. 401 계열인 A001 과 어긋나 있다.
        // 이 티켓은 테스트를 붙이는 범위라 고치지 않고 있는 그대로 고정한다.
        assertThat(body.get("error").get("code").asText()).isEqualTo("C001");
        assertThat(body.get("error").get("message").asText()).isEqualTo("유효하지 않은 디바이스 키입니다.");
    }

    // --- 키가 설정되지 않은 경우(= dev 기본값) ----------------------------

    @ParameterizedTest(name = "[{index}] device.api-key = {0}")
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("🔴 키가 설정되지 않으면 헤더 없이도 통과한다 — prod 에서 주입을 빠뜨리면 열린다")
    void 키_미설정이면_무조건_통과한다(String configuredKey) throws Exception {
        // 공백뿐인 값도 "미설정" 으로 친다(StringUtils.hasText 기준).
        // .env 에 DEVICE_API_KEY=" " 처럼 들어가면 설정한 줄 알고 열려 있게 된다.
        filterWithKey(configuredKey).doFilter(request, response, chain);

        assertThat(chainProceeded()).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_DEVICE");
    }

    @Test
    @DisplayName("🔴 키가 설정되지 않으면 틀린 키를 보내도 통과한다 — 검사 자체를 건너뛴다")
    void 키_미설정이면_틀린_키도_통과한다() throws Exception {
        request.addHeader(DeviceApiKeyFilter.DEVICE_KEY_HEADER, "anything-goes");

        filterWithKey("").doFilter(request, response, chain);

        assertThat(chainProceeded()).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }
}
