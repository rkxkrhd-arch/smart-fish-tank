package com.smartfishtank.ai.controller;

import com.smartfishtank.ai.dto.GraphAiSummaryResponse;
import com.smartfishtank.ai.service.GraphAiSummaryService;
import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.graph.dto.GraphInterval;
import com.smartfishtank.graph.dto.GraphMetric;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 그래프 AI 요약 API. {@code GET /api/v1/tanks/{tankId}/graph/ai-summary}
 *
 * <h2>🔴 그래프 본체와 다른 요청이어야 한다</h2>
 *
 * {@code /graph/summary}·{@code /history} 에 요약을 끼워넣지 않는다. LLM 이 느릴 때
 * <b>그래프가 통째로 안 뜬다.</b> 그래프는 즉시 그려지고 이 카드만 나중에 채워진다.
 *
 * <h2>왜 {@code GraphController} 에 메서드를 더하지 않았나</h2>
 *
 * 의존 방향 때문이다. {@code ai} 패키지가 이미 {@code graph} 를 참조한다
 * ({@code GraphMetric}·{@code GraphSummaryResponse}·{@code NoDataMessages}).
 * {@code GraphController} 가 {@code ai.service} 를 부르면 <b>두 패키지가 서로를 참조</b>하게 된다.
 * 클래스를 나누면 참조가 한쪽뿐이고, "별도 요청" 이라는 설계 결정이 파일 단위로도 보인다.
 *
 * <p>경로 prefix 가 {@code GraphController} 와 같지만 메서드 매핑이 겹치지 않아 문제가 없다.
 *
 * <h2>SecurityConfig 를 고치지 않는다</h2>
 *
 * {@code PUBLIC_PATHS} 에 {@code "/api/v1/tanks/**"} 가 <b>이미 있어</b> 이 경로는 필터를
 * 그대로 통과한다. 바꿔 말하면 <b>체인이 지켜주지 않으므로</b> 인가는
 * {@code GraphQueryService} 가 {@code TankAccessGuard} 로 직접 한다.
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 {@code X-User-Id} 헤더로 식별한다.
 * {@code GraphController}·{@code AlertQueryController} 와 같은 방식이다.
 *
 * <p>헤더는 {@code required} 기본값(필수)이다. {@code required=false} 나 {@code defaultValue} 를
 * 쓰면 헤더를 빠뜨린 요청이 <b>남의 어항 요약을 읽는다.</b>
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/graph")
@RequiredArgsConstructor
public class GraphAiSummaryController {

    private final GraphAiSummaryService graphAiSummaryService;

    /**
     * AI 요약 한 문단. {@code ?metric=TEMPERATURE&interval=HOUR}
     *
     * <p><b>{@code interval} 을 실제로 쓴다</b> — {@code /graph/summary} 와 다른 점이다.
     * 요약 통계는 언제나 24시간 고정이지만, 이 문장은 <b>화면에 그려진 버킷</b>을 보고
     * 만들어지므로 시간/일 토글에 따라 다른 문장이 나온다. 생략하면 {@code HOUR} 다.
     *
     * <p>🔴 <b>이 엔드포인트는 실패해도 200 이다.</b> 모델을 못 불렀을 때 500 을 주면 카드가
     * 비고, 빈 카드는 실패가 성공처럼 보인다. 실패 여부는 응답의 {@code source} 로 구분한다.
     * 400·403·404 는 그대로 나간다 — 그건 요약의 실패가 아니라 <b>요청 자체가 잘못된 것</b>이다.
     */
    @GetMapping("/ai-summary")
    public ApiResponse<GraphAiSummaryResponse> aiSummary(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam GraphMetric metric,
            @RequestParam(required = false) String interval) {

        return ApiResponse.ok(graphAiSummaryService.summarize(
                tankId, userId, metric, GraphInterval.from(interval)));
    }
}
