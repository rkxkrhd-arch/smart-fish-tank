package com.smartfishtank.ai.llm;

import java.util.List;

/**
 * LLM 이 돌려준 해설 한 벌.
 *
 * <p>사용자가 요구한 네 가지가 두 필드에 나뉘어 담긴다.
 *
 * <pre>
 * analysis         왜 그렇게 되었나 + 무엇이 문제인가 + 이 환경이 유지되면 어떻게 되나
 * recommendations  어떻게 해야 하나
 * </pre>
 *
 * <h2>🔴 빈 값이 여기까지 오면 안 된다</h2>
 *
 * {@code analysis} 가 공백이면 화면에 <b>빈 카드</b>가 뜬다. 그건 실패인데 성공처럼 보이는
 * 가장 나쁜 형태라, {@link LlmAnswerParser} 가 공백을 {@link LlmException} 으로 바꿔
 * {@code status=FAILED} 로 떨어뜨린다. 이 record 에 도달한 값은 <b>이미 비어 있지 않다.</b>
 *
 * <p>Gemini 2.5 계열은 thinking 토큰이 출력 상한을 함께 갉아먹어 <b>본문이 통째로 비는</b>
 * 실패 모드가 보고돼 있다. 위 방어는 그 경우를 겨냥한 것이다.
 *
 * @param recommendations 짧은 문장 여러 개. 비어 있을 수 있다 —
 *                        조치가 없는 상황(이미 정상으로 돌아온 값)이 실제로 있다
 */
public record LlmAnswer(String analysis, List<String> recommendations) {

    public LlmAnswer {
        recommendations = recommendations == null ? List.of() : List.copyOf(recommendations);
    }
}
