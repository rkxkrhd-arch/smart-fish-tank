package com.smartfishtank.ai.service;

import com.smartfishtank.ai.dto.GraphAiSummaryResponse;
import com.smartfishtank.ai.llm.LlmAnswerParser;
import com.smartfishtank.ai.llm.LlmClient;
import com.smartfishtank.ai.llm.LlmException;
import com.smartfishtank.ai.prompt.GraphContext;
import com.smartfishtank.ai.prompt.GraphPromptBuilder;
import com.smartfishtank.ai.prompt.NoDataMessages;
import com.smartfishtank.graph.dto.GraphHistoryResponse;
import com.smartfishtank.graph.dto.GraphInterval;
import com.smartfishtank.graph.dto.GraphMetric;
import com.smartfishtank.graph.dto.GraphSummaryResponse;
import com.smartfishtank.graph.service.GraphQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 그래프 화면의 AI 요약 카드를 채운다. {@code S15P11E205-251}.
 *
 * <h2>이 클래스가 잇는 것</h2>
 *
 * 순수 함수 계층은 {@code S15P11E205-240}(MR !71)이 테스트까지 붙여 만들어 뒀지만
 * <b>프로덕션 호출자가 0건</b>이었다 — 컴파일도 되고 단위 테스트도 통과하는데 실행되는
 * 경로가 없는 상태였다({@code -228} 이 1,012줄을 0 호출자로 머지한 것과 같은 상황).
 * 이 클래스가 그 사이를 잇는다.
 *
 * <pre>
 * GraphQueryService  →  GraphAiContextFactory  →  GraphPromptBuilder
 *                                                        ↓
 *                    GraphAiSummaryResponse  ←  LlmAnswerParser  ←  LlmClient
 * </pre>
 *
 * <h2>🔴 화면이 죽지 않는 것이 이 클래스의 계약이다</h2>
 *
 * LLM 타임아웃·5xx·파싱 실패·키 없음이 전부 <b>HTTP 200 + 고정 문구</b>로 흡수된다.
 * 500 을 돌려주면 FE 의 {@code apiGet} 이 실패로 처리해 카드가 비고, 그러면
 * <b>빈 카드가 실패가 성공처럼 보이는 화면</b>이 된다({@code NoDataMessages} javadoc).
 *
 * <p>단, <b>권한 실패는 삼키지 않는다.</b> 404·403 은 {@code GraphQueryService} 안에서
 * {@code TankAccessGuard} 가 던지고 그대로 올라간다 — {@code try} 블록 <b>바깥</b>에서
 * 부르는 것이 그 이유다. 없는 어항을 200 으로 답하면 앱이 낡은 어항 번호를 영원히 물고 있는다.
 *
 * <h2>캐시가 없다 (2026-08-04 관제탑 결정)</h2>
 *
 * 조회마다 호출한다. 캐시 키·정시 절삭·실패 쿨다운을 두는 복잡도보다 <b>항상 방금 만든
 * 문장</b>이라는 단순함을 택했다. 부수 효과로 브리핑이 걱정한 "재시작하면 캐시가 비어 시연
 * 첫 조회가 느리다" 문제가 사라진다 — 대신 탭에 처음 들어갈 때마다 2~5초가 걸리고,
 * 그 대기는 FE 가 카드 안에서 처리한다.
 *
 * <p>비용을 줄이는 장치는 하나 남는다 — {@code sampleCount == 0} 이면 부르지 않는다.
 * 그건 캐시가 아니라 <b>할 말이 없는데 크레딧을 태우지 않는다</b>는 규칙이다.
 *
 * <h2>왜 그래프 본체와 다른 요청인가</h2>
 *
 * {@code /graph/summary}·{@code /history} 에 이 문장을 끼워넣으면 <b>LLM 이 느릴 때 그래프가
 * 통째로 안 뜬다.</b> 그래프는 즉시 그려지고 카드만 나중에 채워져야 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GraphAiSummaryService {

    /**
     * 호출·해석이 실패했을 때 나가는 문장.
     *
     * <h4>{@link NoDataMessages} 를 재사용하지 않는 이유</h4>
     *
     * 그쪽은 <b>데이터가 없다</b>는 뜻이고("센서가 연결되면 보여드립니다") 여기는
     * <b>데이터는 있는데 요약을 못 만들었다</b>는 뜻이다. 두 문장을 합치면 센서가 멀쩡히
     * 돌고 있는데 "센서가 연결되면" 이라고 안내하게 되고, 사용자는 기기를 의심한다.
     *
     * <p>그래프를 가리키는 이유 — 이 문장이 나가는 순간에도 <b>숫자는 화면에 다 있다.</b>
     * 요약만 없는 것이니 볼 곳을 알려주는 편이 정직하다.
     */
    private static final String FALLBACK_SUMMARY =
            "AI 요약을 지금 만들 수 없습니다. 최근 24시간 통계와 추이는 위 그래프에서 확인해 주세요.";

    /**
     * 프롬프트에 실을 추이 칸 수. {@code S15P11E205-274}.
     *
     * <h4>🔴 이 값을 넘기지 않으면 24시간이 10시간이 된다</h4>
     *
     * {@code null} 을 주면 {@code GraphQueryService.DEFAULT_SIZE}(10)이 쓰인다. 그런데
     * 프롬프트에는 {@code "요약 구간: 최근 24시간"} 이라고 적혀 있어서, 모델은 <b>24시간
     * 흐름을 봤다고 믿고</b> 실제로는 최근 10시간만 보고 문장을 썼다. 통계(최고·평균·최저)만
     * 진짜 24시간이었다.
     *
     * <p>증상이 조용하다는 것이 이 결함의 성질이다 — 파싱이 깨지지도, 500 이 나지도 않고,
     * <b>새벽에 있었던 사건을 그냥 언급하지 않는다.</b> "요약이 그래프보다 빈약하다" 는
     * 인상의 1차 원인이 이것이었다.
     *
     * <h4>24 가 두 토글에서 다 맞는다</h4>
     *
     * <pre>
     * HOUR   24칸 = 24시간   요약 창과 <b>정확히</b> 같아진다
     * DAY    24칸 = 24일     통계는 24시간이지만 화면이 그만큼 보여준다
     * </pre>
     *
     * {@code DAY} 에서 통계 창보다 넓은 것은 의도다 — 그 절의 제목이
     * {@code "화면 구간(하루 단위) 추이"} 이고, 목적이 <b>사용자가 지금 보는 그림과 맞추는
     * 것</b>이기 때문이다({@code GraphPromptBuilder.appendTrend}).
     *
     * <p>토큰은 칸당 20자 남짓이라 14칸이 늘어도 300자 수준이다. 대신
     * {@code GraphQueryService.MAX_SIZE}(100) 안이어야 한다 — 넘기면 조용히 보정된다.
     */
    private static final int TREND_BUCKETS = 24;

    private final GraphQueryService graphQueryService;
    private final GraphAiContextFactory contextFactory;
    private final GraphPromptBuilder promptBuilder;
    private final LlmClient llmClient;
    private final LlmAnswerParser answerParser;

    /**
     * @param interval 화면의 시간/일 토글. <b>요약 통계에는 영향이 없지만</b> 프롬프트에 실리는
     *                 버킷을 바꾸므로 문장이 달라진다 — 그래서 인자로 받는다
     * @throws com.smartfishtank.common.exception.BusinessException 어항이 없으면 404, 구성원이 아니면 403
     */
    public GraphAiSummaryResponse summarize(long tankId, long userId,
                                            GraphMetric metric, GraphInterval interval) {

        // 🔴 try 바깥이다. 여기서 나는 404·403 은 흡수하면 안 된다.
        GraphSummaryResponse summary = graphQueryService.getSummary(tankId, userId, metric);

        if (summary.sampleCount() == 0) {
            // 모델을 부르지 않는다. 빈 입력으로 "24시간을 요약해라" 하면 그럴듯한 거짓이 나온다.
            log.debug("[AI] 표본이 0건이라 모델을 부르지 않는다 (tankId={} metric={})", tankId, metric);
            return GraphAiSummaryResponse.noData(tankId, metric, interval, NoDataMessages.of(metric));
        }

        GraphHistoryResponse history = graphQueryService.getHistory(
                tankId, userId, metric, interval, null, TREND_BUCKETS);
        GraphContext context = contextFactory.build(tankId, metric, interval, summary, history);

        try {
            String raw = llmClient.ask(promptBuilder.build(context));
            return GraphAiSummaryResponse.model(tankId, metric, interval, answerParser.parseSummary(raw));

        } catch (LlmException e) {
            // 예상된 실패다(타임아웃·5xx·규격 위반·미설정). 프롬프트는 로그에 남기지 않는다.
            log.warn("[AI] 요약 실패 — 고정 문구로 대체한다 (tankId={} metric={} retryable={}): {}",
                    tankId, metric, e.retryable(), e.getMessage());
            return GraphAiSummaryResponse.fallback(tankId, metric, interval, FALLBACK_SUMMARY);

        } catch (Exception e) {
            // 예상 밖이다. 스택은 남기되 화면은 살린다 — 요약 카드 하나가 그래프 탭 전체를
            // 500 으로 만들면 안 된다.
            log.error("[AI] 요약 중 예상 밖의 오류 — 고정 문구로 대체한다 (tankId={} metric={})",
                    tankId, metric, e);
            return GraphAiSummaryResponse.fallback(tankId, metric, interval, FALLBACK_SUMMARY);
        }
    }
}
