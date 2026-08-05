package com.smartfishtank.ai.service;

import com.smartfishtank.ai.dto.CohabitAiResponse;
import com.smartfishtank.ai.llm.LlmAnswerParser;
import com.smartfishtank.ai.llm.LlmClient;
import com.smartfishtank.ai.llm.LlmException;
import com.smartfishtank.ai.prompt.CohabitContext;
import com.smartfishtank.ai.prompt.CohabitPromptBuilder;
import com.smartfishtank.cohabitation.CohabitationFacts;
import com.smartfishtank.cohabitation.CohabitationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 합사 결과 카드의 AI 해설을 채운다. {@code S15P11E205-263}.
 *
 * <pre>
 * CohabitationService  →  CohabitContext  →  CohabitPromptBuilder
 *                                                    ↓
 *              CohabitAiResponse  ←  LlmAnswerParser  ←  LlmClient
 * </pre>
 *
 * <h2>🔴 화면이 죽지 않는 것이 이 클래스의 계약이다</h2>
 *
 * {@link GraphAiSummaryService} 와 같다. LLM 타임아웃·5xx·파싱 실패·키 없음이 전부
 * <b>HTTP 200 + 고정 문구</b>로 흡수된다. 500 을 돌려주면 FE 의 {@code apiGet} 이 실패로
 * 처리해 해설 칸이 비고, <b>빈 칸은 실패가 성공처럼 보인다.</b>
 *
 * <p>단, <b>권한 실패는 삼키지 않는다.</b> 404·403 은 {@link CohabitationService} 안에서
 * 던지고 그대로 올라간다 — {@code try} 블록 <b>바깥</b>에서 부르는 것이 그 이유다.
 *
 * <h2>왜 판정 API 와 다른 요청인가</h2>
 *
 * {@code /cohabitation} 응답에 이 문장을 끼워넣으면 <b>LLM 이 느릴 때 배지도 점수도 안 뜬다.</b>
 * 규칙 판정은 DB 조회 몇 번이라 즉시 나오고, 해설만 나중에 채워져야 한다.
 * 그래프 카드가 본체와 분리된 것과 같은 판단이다.
 *
 * <h2>판정을 여기서 다시 한다 — 그리고 그게 맞다</h2>
 *
 * 앱은 같은 후보에 대해 {@code /cohabitation} 과 이 엔드포인트를 <b>둘 다</b> 부른다.
 * 규칙 판정이 두 번 도는 셈인데, 순수 함수 + 인덱스 조회 몇 번이라 값이 싸다.
 * 대신 <b>해설이 자기가 설명하는 판정과 같은 순간의 어항</b>을 보게 된다 —
 * 앱이 판정 결과를 요청 본문으로 되돌려주는 방식이면 그것을 신뢰할 수 없고,
 * 화면이 조작한 점수를 모델이 설명하게 된다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CohabitAiService {

    /**
     * 호출·해석이 실패했을 때 나가는 문장.
     *
     * <p>판정 자체는 <b>화면에 이미 다 있다</b> — 등급 배지, 적합도 점수, 생물별 이유,
     * 참고사항까지. 없는 것은 해설뿐이므로 볼 곳을 알려주는 편이 정직하다
     * ({@code GraphAiSummaryService.FALLBACK_SUMMARY} 와 같은 판단).
     */
    private static final String FALLBACK_EXPLANATION =
            "AI 해설을 지금 만들 수 없습니다. 판정 근거는 아래 생물별 판정과 참고 사항에서 확인해 주세요.";

    private final CohabitationService cohabitationService;
    private final CohabitPromptBuilder promptBuilder;
    private final LlmClient llmClient;
    private final LlmAnswerParser answerParser;

    /**
     * @param quantity 넣으려는 마리 수. 컨트롤러가 1 이상임을 보장한다
     * @throws com.smartfishtank.common.exception.BusinessException
     *         어항이 없으면 404, 구성원이 아니면 403, 어종이 없으면 404
     */
    public CohabitAiResponse explain(long tankId, long userId, long speciesId, int quantity) {

        // 🔴 try 바깥이다. 여기서 나는 404·403 은 흡수하면 안 된다.
        CohabitationFacts facts = cohabitationService.facts(tankId, userId, speciesId, quantity);

        try {
            String raw = llmClient.ask(promptBuilder.build(CohabitContext.from(facts)));
            return CohabitAiResponse.model(tankId, speciesId, quantity,
                    answerParser.parseExplanation(raw));

        } catch (LlmException e) {
            // 예상된 실패다(타임아웃·5xx·규격 위반·미설정). 프롬프트는 로그에 남기지 않는다 —
            // 어항 데이터가 그대로 들어 있다.
            log.warn("[AI] 합사 해설 실패 — 고정 문구로 대체한다 (tankId={} speciesId={} retryable={}): {}",
                    tankId, speciesId, e.retryable(), e.getMessage());
            return CohabitAiResponse.fallback(tankId, speciesId, quantity, FALLBACK_EXPLANATION);

        } catch (Exception e) {
            // 예상 밖이다. 스택은 남기되 화면은 살린다 — 해설 한 칸이 결과 화면 전체를
            // 500 으로 만들면 안 된다.
            log.error("[AI] 합사 해설 중 예상 밖의 오류 — 고정 문구로 대체한다 (tankId={} speciesId={})",
                    tankId, speciesId, e);
            return CohabitAiResponse.fallback(tankId, speciesId, quantity, FALLBACK_EXPLANATION);
        }
    }
}
