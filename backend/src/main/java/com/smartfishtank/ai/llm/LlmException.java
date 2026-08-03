package com.smartfishtank.ai.llm;

/**
 * LLM 호출·해석 실패. <b>이 예외는 사용자에게 500 이 되지 않는다</b> —
 * 호출자가 잡아서 {@code ai_report.status = FAILED} 로 기록하고 화면은 그대로 뜬다.
 *
 * <p>제목·측정값·발생 시각은 LLM 과 무관하게 만들어지므로, 해설이 없어도 상세 화면의
 * 나머지는 전부 채워진다. 그래서 이 실패는 <b>기능 축소</b>이지 오류가 아니다.
 *
 * <h2>{@code retryable} 이 있는 이유 — 크레딧을 태우지 않기 위해서다</h2>
 *
 * 결정론적 실패(401 키 오류 · 400 요청 오류 · JSON 규격 위반)를 재시도하면 <b>같은 결과가
 * 같은 비용으로</b> 돌아온다. 재시도해도 되는 것은 일시적 실패(408 · 429 · 5xx · 타임아웃)뿐이다.
 * 화이트리스트 방식이라 <b>모르는 코드는 자동으로 재시도하지 않는 쪽</b>으로 떨어진다 —
 * 크레딧 소진이 어느 코드로 오는지 모르기 때문에 이 방향이 안전하다.
 */
public class LlmException extends RuntimeException {

    private final boolean retryable;

    private LlmException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    /** 다시 불러도 같은 결과가 나온다. 재시도 금지. */
    public static LlmException permanent(String message) {
        return new LlmException(message, false, null);
    }

    public static LlmException permanent(String message, Throwable cause) {
        return new LlmException(message, false, cause);
    }

    /** 일시적 실패. 상한 안에서 한 번 더 시도해도 된다. */
    public static LlmException transientFailure(String message) {
        return new LlmException(message, true, null);
    }

    public static LlmException transientFailure(String message, Throwable cause) {
        return new LlmException(message, true, cause);
    }

    public boolean retryable() {
        return retryable;
    }
}
