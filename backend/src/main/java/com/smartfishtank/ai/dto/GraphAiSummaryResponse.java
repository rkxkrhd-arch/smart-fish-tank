package com.smartfishtank.ai.dto;

import com.smartfishtank.graph.dto.GraphInterval;
import com.smartfishtank.graph.dto.GraphMetric;

/**
 * {@code GET /api/v1/tanks/{tankId}/graph/ai-summary} 응답.
 *
 * <h2>🔴 {@code summary} 는 절대 빈 문자열이 아니다</h2>
 *
 * 모델이 죽어도, 키가 없어도, 파싱이 실패해도 문장이 들어 있다. <b>빈 카드는 실패가 성공처럼
 * 보이는 화면</b>이고({@code NoDataMessages} javadoc), 화면에는 오류 표시가 없어서 사용자는
 * "AI 가 할 말이 없구나" 로 읽는다. 그래서 실패는 {@link Source} 로만 드러난다.
 *
 * <h2>시각을 싣지 않는다</h2>
 *
 * 이 저장소의 타임스탬프 직렬화가 두 갈래다 — {@code alert.triggeredAt} 은 {@code +09:00}
 * 오프셋이 붙고 {@code graph.from/to} 는 오프셋이 없다(UTC 나체). 새 응답에 시각을 실으면
 * <b>어느 쪽인지 정하는 결정</b>을 하나 더 만들게 되는데, FE 는 이 문장 말고 쓸 것이 없다.
 * 캐시가 없어 "언제 만들어진 것인가" 도 항상 "방금" 이다.
 *
 * @param interval 요청한 구간을 그대로 되돌려준다. 요약 문장이 <b>화면 구간의 버킷</b>을 보고
 *                 만들어지므로(시간/일 토글에 따라 문장이 달라진다) 클라이언트가 어느 토글의
 *                 답인지 확인할 수 있어야 한다
 * @param summary  {@code AiSummaryCard} 에 그대로 들어갈 한 문단. 최대 400자
 *                 ({@code LlmAnswerParser.SUMMARY_MAX})이고 화면은 5줄만 보여준다
 */
public record GraphAiSummaryResponse(
        Long tankId,
        GraphMetric metric,
        GraphInterval interval,
        String summary,
        Source source
) {

    /**
     * 이 문장이 어디서 왔는가.
     *
     * <h2>왜 응답에 넣는가</h2>
     *
     * FE 는 쓰지 않는다. <b>사람이 앱만 보고 구별할 수 있게</b> 하려는 것이다 — 폴백 문구도
     * 자연스러운 한국어 문장이라, 이 필드가 없으면 "모델이 이렇게 답했다" 와 "모델을 못 불렀다"
     * 가 화면에서 똑같이 보인다. 키를 받기 전까지는 후자가 기본 상태이므로 구별이 필요하다.
     */
    public enum Source {

        /** 모델이 실제로 답했다. */
        MODEL,

        /** 표본이 0건이라 모델을 부르지 않았다. 정상 동작이다 — 할 말이 없는데 크레딧을 태우지 않는다. */
        NO_DATA,

        /** 호출·파싱이 실패해 고정 문구가 나갔다. 화면은 살아 있지만 <b>기능은 축소된 상태</b>다. */
        FALLBACK
    }

    public static GraphAiSummaryResponse model(Long tankId, GraphMetric metric,
                                               GraphInterval interval, String summary) {
        return new GraphAiSummaryResponse(tankId, metric, interval, summary, Source.MODEL);
    }

    public static GraphAiSummaryResponse noData(Long tankId, GraphMetric metric,
                                                GraphInterval interval, String summary) {
        return new GraphAiSummaryResponse(tankId, metric, interval, summary, Source.NO_DATA);
    }

    public static GraphAiSummaryResponse fallback(Long tankId, GraphMetric metric,
                                                  GraphInterval interval, String summary) {
        return new GraphAiSummaryResponse(tankId, metric, interval, summary, Source.FALLBACK);
    }
}
