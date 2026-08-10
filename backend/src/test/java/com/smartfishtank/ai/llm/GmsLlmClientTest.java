package com.smartfishtank.ai.llm;

import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * GMS 호출. <b>실제 네트워크로 나가지 않는다</b> — {@link MockRestServiceServer} 가 요청을 가로챈다.
 *
 * <p>외부 호출을 진짜로 하는 테스트를 만들지 않는 이유는 둘이다. 크레딧이 들고, 키가 없는
 * 환경(CI·다른 팀원)에서 <b>테스트가 무조건 실패</b>한다.
 *
 * <h2>여기서 고정하는 것</h2>
 *
 * <ul>
 *   <li>요청의 <b>모양</b> — 경로·Bearer 헤더·{@code max_tokens} 스네이크 케이스</li>
 *   <li>상태 코드 → {@code retryable} 분류. 이게 틀리면 결정론적 실패에 크레딧을 계속 태운다</li>
 *   <li>본문이 비었을 때 <b>던지지 않는다</b>는 것 — 그 판정은 {@link LlmAnswerParser} 몫이다</li>
 * </ul>
 */
class GmsLlmClientTest {

    private static final String BASE_URL = "https://gms.test/v1";
    private static final String PROMPT = "지표: 수온";

    private MockRestServiceServer server;
    private GmsLlmClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GmsLlmClient(properties(), builder);
    }

    private LlmProperties properties() {
        return new LlmProperties(true, BASE_URL, "test-key", "test-model",
                Duration.ofSeconds(8), 800, 0.2);
    }

    // =================================================================
    // 정상
    // =================================================================

    @Test
    @DisplayName("choices[0].message.content 를 꺼내 돌려준다")
    void extractsContent() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withSuccess("""
                        {"choices":[{"message":{"role":"assistant","content":"{\\"summary\\":\\"안정적입니다.\\"}"}}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.ask(PROMPT)).isEqualTo("{\"summary\":\"안정적입니다.\"}");
        server.verify();
    }

    @Test
    @DisplayName("Bearer 키와 OpenAI 호환 요청 모양을 보낸다 — max_tokens 는 스네이크 케이스다")
    void sendsOpenAiCompatibleRequest() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-key"))
                .andExpect(jsonPath("$.model").value("test-model"))
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andExpect(jsonPath("$.messages[0].content").value(PROMPT))
                .andExpect(jsonPath("$.max_tokens").value(800))
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}",
                        MediaType.APPLICATION_JSON));

        client.ask(PROMPT);
        server.verify();
    }

    @Test
    @DisplayName("🔴 response_format 을 보내지 않는다 — 게이트웨이가 그 필드를 모르면 요청 전체가 400 이다")
    void doesNotSendResponseFormat() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andExpect(jsonPath("$.response_format").doesNotExist())
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}",
                        MediaType.APPLICATION_JSON));

        client.ask(PROMPT);
        server.verify();
    }

    @Test
    @DisplayName("본문이 비어 있어도 던지지 않는다 — 빈 본문 판정은 파서 몫이다")
    void blankContentIsNotAnError() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"content\":\"\"}}]}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.ask(PROMPT)).isEmpty();
    }

    @Test
    @DisplayName("모르는 필드가 늘어나도 깨지지 않는다 — 게이트웨이가 usage·id 를 붙여 보낸다")
    void toleratesUnknownFields() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withSuccess("""
                        {"id":"x","created":1,"usage":{"total_tokens":10},
                         "choices":[{"index":0,"finish_reason":"stop",
                                     "message":{"role":"assistant","content":"ok"}}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.ask(PROMPT)).isEqualTo("ok");
    }

    // =================================================================
    // 🔴 실패 분류 — 이게 틀리면 크레딧이 새거나 회복 가능한 실패를 포기한다
    // =================================================================

    @Test
    @DisplayName("5xx 는 재시도 가능이다 — 게이트웨이가 붐빈 것이라 다음엔 될 수 있다")
    void serverErrorIsRetryable() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.ask(PROMPT))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("502")
                .extracting(e -> ((LlmException) e).retryable())
                .isEqualTo(true);
    }

    @Test
    @DisplayName("429 는 재시도 가능이다")
    void tooManyRequestsIsRetryable() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> client.ask(PROMPT))
                .isInstanceOf(LlmException.class)
                .extracting(e -> ((LlmException) e).retryable())
                .isEqualTo(true);
    }

    @Test
    @DisplayName("🔴 401 은 재시도 금지다 — 키가 틀렸는데 다시 부르면 같은 값을 같은 비용으로 받는다")
    void unauthorizedIsPermanent() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> client.ask(PROMPT))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("401")
                .extracting(e -> ((LlmException) e).retryable())
                .isEqualTo(false);
    }

    @Test
    @DisplayName("400 은 재시도 금지다 — 모델명·필드 이름이 틀린 경우다")
    void badRequestIsPermanent() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> client.ask(PROMPT))
                .isInstanceOf(LlmException.class)
                .extracting(e -> ((LlmException) e).retryable())
                .isEqualTo(false);
    }

    @Test
    @DisplayName("choices 가 없으면 형식 오류다 — base-url 이 OpenAI 호환이 아니라는 뜻이다")
    void missingChoicesIsPermanent() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withSuccess("{\"result\":\"안정적입니다\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.ask(PROMPT))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("choices");
    }

    @Test
    @DisplayName("choices 가 빈 배열이어도 형식 오류다")
    void emptyChoicesIsPermanent() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withSuccess("{\"choices\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.ask(PROMPT)).isInstanceOf(LlmException.class);
    }

    @Test
    @DisplayName("🔴 실패 메시지에 프롬프트나 응답 본문을 담지 않는다 — 로그로 어항 데이터가 새어 나간다")
    void doesNotLeakPromptIntoException() {
        server.expect(requestTo(BASE_URL + "/chat/completions"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .body("{\"error\":\"" + PROMPT + " 가 너무 깁니다\"}")
                        .contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.ask(PROMPT))
                .isInstanceOf(LlmException.class)
                .hasMessageNotContaining(PROMPT);
    }
}
