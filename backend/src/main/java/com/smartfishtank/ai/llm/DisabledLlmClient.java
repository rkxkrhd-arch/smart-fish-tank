package com.smartfishtank.ai.llm;

import lombok.extern.slf4j.Slf4j;

/**
 * 아무것도 부르지 않는 {@link LlmClient}. 키가 오기 전까지 이것이 등록된다.
 *
 * <h2>왜 빈 문자열이 아니라 예외인가</h2>
 *
 * 여기서 고정 문구를 돌려주면 호출부가 <b>성공과 구분할 수 없다.</b> 그러면
 * {@code GraphAiSummaryService} 가 그 문구를 진짜 요약으로 보고 <b>1시간 캐시에 굳힌다</b> —
 * 그 사이에 키를 넣고 재배포해도 카드는 한 시간 동안 그대로다.
 *
 * <p>예외로 던지면 실패 처리 경로가 <b>한 곳</b>이다. 타임아웃·5xx·파싱 실패·미설정이
 * 전부 같은 자리에서 같은 문구로 흡수되고, 캐시에 들어가지 않는다.
 *
 * <h2>{@code permanent} 인 이유</h2>
 *
 * 다시 불러도 설정은 그대로다. 재시도하면 왕복 없이 CPU 만 두 번 쓴다.
 *
 * <h2>로그가 {@code debug} 인 이유</h2>
 *
 * {@code TankSettingPublisher} 와 같은 판단이다 — <b>꺼져 있는 것은 사고가 아니라 기본
 * 상태</b>다. {@code warn} 으로 남기면 조회마다 한 줄씩 쌓여서, 정작 봐야 할 경고가 묻힌다.
 * "왜 꺼져 있는지" 는 부팅 때 {@link LlmClientConfig} 가 한 번 알린다.
 */
@Slf4j
public class DisabledLlmClient implements LlmClient {

    @Override
    public String ask(String prompt) {
        log.debug("[LLM] 호출 생략 — llm.enabled=false 이거나 base-url·api-key 가 비어 있다");
        throw LlmException.permanent("LLM 이 비활성이다 — 설정을 확인할 것");
    }
}
