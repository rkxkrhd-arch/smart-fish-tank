package com.smartfishtank.ai.llm;

/**
 * 프롬프트 하나를 모델에 보내고 <b>본문 문자열을 그대로</b> 돌려준다.
 *
 * <h2>왜 파싱을 하지 않는가</h2>
 *
 * 지시문이 두 종류이고 <b>응답 필드 이름이 서로 다르다</b> —
 * 알림 리포트는 {@code analysis}, 그래프 카드는 {@code summary} 다
 * ({@link LlmAnswerParser#parseSummary} javadoc 참조). 클라이언트가 파싱까지 하면
 * 두 계약이 한 클래스에 들어와 한쪽을 고칠 때 다른 쪽이 조용히 깨진다.
 *
 * <p>그래서 역할을 이렇게 자른다.
 *
 * <pre>
 * LlmClient        HTTP 왕복 · 타임아웃 · 상태코드 → 예외    (네트워크만 안다)
 * LlmAnswerParser  본문 문자열 → 필드                       (순수 함수, 네트워크를 모른다)
 * </pre>
 *
 * <h2>🔴 구현체는 실패를 삼키지 않는다</h2>
 *
 * 실패를 여기서 고정 문구로 바꾸면 <b>호출부가 성공과 실패를 구분할 수 없다.</b>
 * 그러면 폴백 문구가 캐시에 1시간 굳는 사고가 난다. 대신 {@link LlmException} 을 던지고,
 * 화면에 무엇을 보여줄지는 호출부({@code GraphAiSummaryService})가 정한다.
 *
 * @see DisabledLlmClient 플래그가 꺼져 있을 때의 구현체
 */
public interface LlmClient {

    /**
     * @param prompt 완성된 지시문. <b>로그에 남기지 않는다</b> — 어항 데이터가 그대로 들어 있고
     *               분량도 크다
     * @return 모델이 준 본문. <b>빈 문자열일 수 있다</b> — thinking 토큰이 출력을 다 먹는
     *         실패 모드가 실제로 있고, 그 판정은 {@link LlmAnswerParser} 가 한다
     * @throws LlmException HTTP 실패 · 타임아웃 · OpenAI 호환 형식이 아닌 응답.
     *                      {@link LlmException#retryable()} 로 재시도 가능 여부를 구분한다
     */
    String ask(String prompt);
}
