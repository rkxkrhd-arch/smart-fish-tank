package com.smartfishtank.ai.llm;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * LLM 호출 설정 바인딩 (prefix {@code llm}).
 *
 * <h2>🔴 키를 이 파일·yml·커밋에 절대 적지 않는다</h2>
 *
 * 기본값이 <b>빈 문자열</b>인 것이 의도다. 값은 환경변수 {@code LLM_API_KEY} 로만 들어온다.
 * 예시 키라도 문자열이 소스에 한 번 들어가면 git 이력에서 지우기가 사실상 불가능하다.
 *
 * <h2>모든 항목에 {@link DefaultValue} 가 붙어 있는 이유</h2>
 *
 * {@code application.yml} 은 헤더에 적혀 있듯 {@code -42} 가 소유하는 공유 파일이고,
 * 여러 워크트리가 동시에 건드려 <b>리베이스 충돌이 가장 잦다</b>
 * ({@code AlertProperties} javadoc 이 같은 이유로 yml 을 아예 안 쓴다).
 * 여기 기본값이 다 있으면 <b>yml 블록이 충돌로 날아가도 부팅이 죽지 않는다</b> —
 * 꺼진 상태로 폴백 문구가 나갈 뿐이다.
 *
 * <p>환경변수는 Spring 의 relaxed binding 이 받아준다.
 *
 * <pre>
 * LLM_ENABLED   LLM_BASE_URL   LLM_API_KEY   LLM_MODEL   LLM_TIMEOUT
 * </pre>
 *
 * @param enabled     🔴 기본이 꺼짐이다. {@code TankSettingPublisher} 와 같은 판단 —
 *                    받을 준비(키·주소)가 되기 전에는 호출하지 않는다
 * @param baseUrl     GMS 의 OpenAI 호환 루트. {@code /chat/completions} 를 뒤에 붙인다.
 *                    끝에 슬래시를 넣지 마라 — {@code //chat/completions} 가 되어 404 다.
 *                    <p>GMS 는 <b>원래 공급자 엔드포인트를 path 로 붙이는 프록시</b>다 —
 *                    {@code https://gms.ssafy.io/gmsapi/} + {@code api.openai.com/v1}.
 *                    Gemini 를 쓰려면 루트가 달라지고 <b>인증 헤더 이름까지 달라진다</b>
 *                    ({@code x-goog-api-key}). 이 클라이언트는 OpenAI 호환 경로 전용이다
 * @param model       모델명. 게이트웨이가 아는 이름이어야 한다. 틀리면 400 이고,
 *                    400 은 재시도 대상이 아니라 그대로 폴백 문구가 나간다.
 *                    <p>2026-08-04 실측: {@code gpt-4o-mini} 가 {@code gpt-4o-mini-2024-07-18} 로
 *                    해석되고 {@code max_tokens} 를 그대로 수락한다
 * @param timeout     연결과 응답에 각각 적용한다. 그래프 본체와 분리된 요청이라 이 시간이
 *                    길어도 그래프는 이미 그려져 있다. 그래도 8초를 넘기면 사용자가
 *                    <b>카드가 고장 났다고 판단</b>하므로 그 전에 폴백으로 넘긴다
 * @param maxTokens   200자 요약에 필요한 양보다 넉넉하다. 🔴 <b>줄이지 마라</b> —
 *                    추론형 모델은 thinking 토큰이 이 한도를 먹고 본문을 비워 보낸다
 *                    ({@link LlmAnswerParser} 가 기록한 실패 모드)
 * @param temperature 낮게 둔다. 같은 구간을 다시 물었을 때 문장이 크게 달라지면
 *                    사용자는 값이 변한 줄로 읽는다
 */
@ConfigurationProperties(prefix = "llm")
public record LlmProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("https://gms.ssafy.io/gmsapi/api.openai.com/v1") String baseUrl,
        @DefaultValue("") String apiKey,
        @DefaultValue("gpt-4o-mini") String model,
        @DefaultValue("8s") Duration timeout,
        @DefaultValue("800") int maxTokens,
        @DefaultValue("0.2") double temperature
) {

    /**
     * 실제로 부를 수 있는 상태인가.
     *
     * <p>{@code enabled=true} 만 보고 부르면 키가 없는 환경에서 <b>매 조회마다 401 왕복</b>을
     * 한다. 응답은 어차피 폴백 문구라 화면은 같은데, 네트워크만 태우고 로그만 더러워진다.
     */
    public boolean callable() {
        return enabled && !baseUrl.isBlank() && !apiKey.isBlank();
    }
}
