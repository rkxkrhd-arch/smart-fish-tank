package com.smartfishtank.ai.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * SSAFY GMS 호출. OpenAI 호환 {@code POST {base-url}/chat/completions} 한 번이 전부다.
 *
 * <h2>🔴 프롬프트도 응답 본문도 로그에 남기지 않는다</h2>
 *
 * 프롬프트에는 어항 데이터가 그대로 들어 있고, 실패 응답 본문에는 <b>게이트웨이가 프롬프트를
 * 되돌려주는 경우</b>가 있다. 그래서 예외 메시지에 {@code getResponseBodyAsString()} 을
 * 넣지 않는다 — {@link LlmAnswerParser#unwrap} 이 원문을 예외에 안 넣는 것과 같은 이유다.
 * 남기는 것은 <b>모델명·소요 시간·상태 코드·글자 수</b>뿐이다.
 *
 * <h2>{@code response_format} 을 보내지 않는다</h2>
 *
 * OpenAI 는 {@code {"type":"json_object"}} 로 JSON 을 강제할 수 있지만, <b>게이트웨이가
 * 그 필드를 모르면 요청 전체가 400</b> 이 된다. 그러면 재시도 불가능한 실패라 요약이
 * <b>영구히 폴백 문구</b>가 되는데, 로그에는 400 한 줄만 남아 원인이 안 보인다.
 *
 * <p>강제하지 않아도 되는 이유가 있다 — {@link LlmAnswerParser} 가 코드펜스와 앞뒤 잡소리를
 * 이미 흡수한다. <b>있는 안전망을 쓰는 편이 없는 기능을 가정하는 것보다 낫다.</b>
 *
 * <h2>재시도 가능 여부를 상태 코드로 가른다</h2>
 *
 * <pre>
 * 5xx · 429 · 408 · 타임아웃 · 연결 실패   transient   일시적이다. 다시 부를 값이 있다
 * 그 밖의 4xx (401 키 · 400 요청)          permanent   같은 요청은 같은 결과다. 크레딧만 태운다
 * choices 없음                             permanent   OpenAI 호환 형식이 아니다. 주소가 틀렸다
 * </pre>
 *
 * 화이트리스트 방식이라 <b>모르는 코드는 재시도하지 않는 쪽</b>으로 떨어진다
 * ({@link LlmException} javadoc 의 판단을 그대로 따른다).
 *
 * <h2>지금 이 클래스는 재시도를 하지 않는다</h2>
 *
 * {@code retryable} 을 채워 두되 반복은 호출부에 맡긴다. 그래프 카드는 <b>1시간에 한 번</b>
 * 부르는 조회라 즉시 재시도의 이득이 작고, 여기서 루프를 돌리면 타임아웃 8초가 16초가 되어
 * FE 요청이 먼저 끊긴다.
 */
@Slf4j
public class GmsLlmClient implements LlmClient {

    private final LlmProperties properties;
    private final RestClient restClient;

    /**
     * @param builder 타임아웃이 <b>이미 걸린</b> 빌더를 받는다. 여기서 요청 팩토리를 덮어쓰지
     *                않는 것이 의도다 — 테스트가
     *                {@code MockRestServiceServer.bindTo(builder)} 로 꽂아 둔 가짜 팩토리를
     *                지워버리면 단위 테스트가 <b>실제 네트워크로 나간다</b>
     */
    public GmsLlmClient(LlmProperties properties, RestClient.Builder builder) {
        this.properties = properties;
        this.restClient = builder
                .baseUrl(properties.baseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public String ask(String prompt) {
        long startedAt = System.nanoTime();

        try {
            ChatCompletion completion = restClient.post()
                    .uri("/chat/completions")
                    .body(new ChatRequest(properties.model(),
                            List.of(new ChatMessage("user", prompt)),
                            properties.temperature(),
                            properties.maxTokens()))
                    .retrieve()
                    .body(ChatCompletion.class);

            String content = contentOf(completion);
            log.info("[LLM] 응답 수신 model={} {}ms {}자", properties.model(), elapsedMs(startedAt),
                    content.length());
            return content;

        } catch (RestClientResponseException e) {
            throw byStatus(e.getStatusCode(), startedAt, e);
        } catch (ResourceAccessException e) {
            // 연결 실패·읽기 타임아웃. 게이트웨이가 붐비면 다음 번엔 될 수 있다.
            throw LlmException.transientFailure(
                    "LLM 연결 실패 또는 응답 지연 (" + elapsedMs(startedAt) + "ms)", e);
        } catch (LlmException e) {
            throw e;
        } catch (Exception e) {
            // 직렬화 실패 등. 같은 입력이면 같은 결과라 재시도 대상이 아니다.
            throw LlmException.permanent("LLM 호출이 예상 밖으로 실패했다", e);
        }
    }

    // ---------------------------------------------------------------- 내부

    /**
     * {@code choices[0].message.content} 를 꺼낸다.
     *
     * <p>본문이 <b>비어 있어도 예외로 만들지 않는다.</b> 그 판정은 {@link LlmAnswerParser} 몫이다 —
     * "본문이 비었다" 는 응답 <b>형식</b>이 아니라 <b>내용</b>의 문제이고, 그 규칙이 두 곳에
     * 나뉘면 한쪽을 고칠 때 다른 쪽이 남는다.
     *
     * <p>반대로 {@code choices} 자체가 없으면 여기서 던진다. 그건 형식 문제이고, 원인이
     * 대개 <b>주소가 OpenAI 호환 엔드포인트가 아닌 것</b>이라 파서가 아니라 설정을 봐야 한다.
     */
    private String contentOf(ChatCompletion completion) {
        if (completion == null || completion.choices() == null || completion.choices().isEmpty()) {
            throw LlmException.permanent(
                    "LLM 응답에 choices 가 없다 — base-url 이 OpenAI 호환 엔드포인트인지 확인할 것");
        }

        ChatMessage message = completion.choices().get(0).message();
        return message == null || message.content() == null ? "" : message.content();
    }

    private LlmException byStatus(HttpStatusCode status, long startedAt, Exception cause) {
        String where = "LLM HTTP " + status.value() + " (" + elapsedMs(startedAt) + "ms)";

        if (status.is5xxServerError()
                || status.value() == HttpStatus.TOO_MANY_REQUESTS.value()
                || status.value() == HttpStatus.REQUEST_TIMEOUT.value()) {
            return LlmException.transientFailure(where, cause);
        }
        return LlmException.permanent(where, cause);
    }

    private long elapsedMs(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    // ---------------------------------------------------------------- 전송 형식

    /**
     * 요청 본문.
     *
     * <p>{@code max_tokens} 는 스네이크 케이스다 — 이름이 하나 틀리면 게이트웨이가 400 을 주고,
     * 400 은 재시도 대상이 아니라 <b>요약이 영구히 폴백</b>이 된다.
     *
     * <p>⚠️ 일부 최신 모델은 {@code max_tokens} 대신 {@code max_completion_tokens} 를 요구한다.
     * 키를 받은 뒤 400 이 나오면 여기가 첫 번째 확인 지점이다.
     */
    record ChatRequest(
            String model,
            List<ChatMessage> messages,
            double temperature,
            @JsonProperty("max_tokens") int maxTokens
    ) {
    }

    /** 요청과 응답이 같은 모양이라 하나로 쓴다. {@code role} 은 응답에서 {@code "assistant"} 다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatMessage(String role, String content) {
    }

    /**
     * 응답 본문에서 <b>필요한 가지만</b> 받는다.
     *
     * <p>{@code usage}·{@code id}·{@code created} 등은 선언하지 않는다 —
     * {@link JsonIgnoreProperties} 로 무시하므로 게이트웨이가 필드를 추가해도 깨지지 않는다.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatCompletion(List<Choice> choices) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        record Choice(ChatMessage message) {
        }
    }
}
