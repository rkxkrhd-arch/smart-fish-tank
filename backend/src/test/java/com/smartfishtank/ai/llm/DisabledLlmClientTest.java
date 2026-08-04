package com.smartfishtank.ai.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 플래그가 꺼져 있을 때의 클라이언트.
 *
 * <p>여기서 고정하는 것은 <b>빈 문자열을 돌려주지 않는다</b>는 것 하나다. 돌려주면 호출부가
 * 성공과 실패를 구분할 수 없고, 그러면 폴백 문구가 진짜 요약처럼 다뤄진다.
 */
class DisabledLlmClientTest {

    private final LlmClient client = new DisabledLlmClient();

    @Test
    @DisplayName("🔴 빈 문자열이 아니라 예외다 — 호출부가 실패를 알아야 폴백 문구를 고를 수 있다")
    void throwsInsteadOfReturningBlank() {
        assertThatThrownBy(() -> client.ask("아무 프롬프트"))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("비활성");
    }

    @Test
    @DisplayName("재시도 금지다 — 다시 불러도 설정은 그대로라 왕복 없이 CPU 만 쓴다")
    void isNotRetryable() {
        assertThatThrownBy(() -> client.ask("아무 프롬프트"))
                .isInstanceOf(LlmException.class)
                .extracting(e -> ((LlmException) e).retryable())
                .isEqualTo(false);
    }
}
