package com.smartfishtank.graph.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.graph.dto.GraphHistoryResponse;
import com.smartfishtank.graph.dto.GraphInterval;
import com.smartfishtank.graph.dto.GraphMetric;
import com.smartfishtank.graph.dto.GraphSummaryResponse;
import com.smartfishtank.graph.service.GraphQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 그래프 조회 API.
 *
 * <ul>
 *   <li>GET /api/v1/tanks/{tankId}/graph/summary — 요약 통계(24시간 고정)</li>
 *   <li>GET /api/v1/tanks/{tankId}/graph/history — 본문 버킷(커서 페이징)</li>
 * </ul>
 *
 * <h2>왜 {@code /sensors/history} 를 확장하지 않았는가</h2>
 *
 * 그쪽은 <b>원본 이력</b>이고 이쪽은 <b>집계 버킷</b>이다. 같은 {@code history} 라는 말이
 * 두 뜻을 가지면 반드시 사고가 난다 — 한쪽 계약을 고치면서 다른 쪽을 깨거나,
 * 호출부가 어느 쪽을 부르는지 헷갈린다. 응답 모양도 공통분모가 없다
 * ({@code SensorHistoryResponse} 는 행 목록, 이쪽은 버킷과 커서다).
 *
 * <h2>SecurityConfig 를 고치지 않는다</h2>
 *
 * {@code PUBLIC_PATHS} 에 {@code "/api/v1/tanks/**"} 가 <b>이미 있어</b> 이 경로는 필터를
 * 그대로 통과한다. 바꿔 말하면 <b>체인이 지켜주지 않으므로</b> 인가는 {@code GraphQueryService}
 * 에서 {@code TankAccessGuard} 로 직접 한다({@code ActuatorQueryController} 와 같은 구조).
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 {@code X-User-Id} 헤더로 식별한다.
 * {@code AlertQueryController}·{@code TankSettingController} 와 같은 방식이다.
 * -58 이후에는 {@code SecurityContext} 에서 꺼내도록 교체할 것.
 *
 * <p>헤더는 {@code required} 기본값(필수)이다. {@code required=false} 나 {@code defaultValue} 를
 * 쓰면 헤더를 빠뜨린 요청이 <b>남의 어항 데이터를 읽는다.</b> 없으면
 * {@code ServletRequestBindingException} → {@code GlobalExceptionHandler} 가 400 이다.
 *
 * <p><b>축 라벨은 만들지 않는다.</b> 응답에 있는 것은 {@code bucketStart} 타임스탬프뿐이다.
 * {@code "18:40"}·{@code "지금"}·{@code "-3"} 같은 문자열은 FE 의 {@code buildAxisLabels} 가
 * 앵커 간격까지 계산해서 만든다. 서버가 같이 만들면 두 벌이 되어 반드시 갈라진다.
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/graph")
@RequiredArgsConstructor
public class GraphController {

    private final GraphQueryService graphQueryService;

    /**
     * 요약 통계. {@code ?metric=TEMPERATURE}
     *
     * <p>⚠️ <b>{@code interval} 을 받지만 창 계산에 쓰지 않는다.</b> 요약은 화면의 시간/일 토글과
     * 무관하게 언제나 현재 시각 기준 24시간이다({@link GraphSummaryResponse} javadoc).
     * 그래도 파라미터를 받는 이유는 <b>FE 가 두 경로에 같은 쿼리스트링을 붙이기 때문</b>이고,
     * 여기서 거절하면 화면이 통째로 죽는다. 대신 잘못된 값은 그대로 400 이다 —
     * 받아 두고 검증까지 안 하면 오타가 조용히 통과한다.
     *
     * <p>응답의 {@code from}·{@code to} 를 보면 창이 안 변했다는 것을 클라이언트가 확인할 수 있다.
     */
    @GetMapping("/summary")
    public ApiResponse<GraphSummaryResponse> summary(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam GraphMetric metric,
            @RequestParam(required = false) String interval) {

        GraphInterval.from(interval);   // 값 검증만 한다. 창 계산에는 쓰지 않는다.
        return ApiResponse.ok(graphQueryService.getSummary(tankId, userId, metric));
    }

    /**
     * 본문 버킷. {@code ?metric=TEMPERATURE&interval=HOUR&cursor=2026-08-03T01:00&size=10}
     *
     * <p>{@code cursor} 는 <b>배타 상한</b>이고 생략하면 진행 중인 버킷까지 준다.
     * 다음 페이지는 응답의 {@code nextCursor} 를 그대로 다시 넣으면 된다 —
     * 🔴 <b>{@code nextCursor} 가 {@code null} 이면 멈춰야 한다.</b> 커서가 데이터가 아니라
     * 시간 격자를 따라가므로, 데이터가 영영 없는 지표에서도 빈 페이지가 끝없이 나온다.
     *
     * <p>{@code metric} 은 필수다. {@code GraphMetric} 에 없는 값은 Spring 이 enum 변환에
     * 실패해 {@code MethodArgumentTypeMismatchException} → 400 이 된다.
     * {@code WATER_LEVEL} 처럼 {@code SensorType} 에는 있지만 그래프 탭이 아닌 값도 여기서 걸린다.
     */
    @GetMapping("/history")
    public ApiResponse<GraphHistoryResponse> history(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam GraphMetric metric,
            @RequestParam(required = false) String interval,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime cursor,
            @RequestParam(required = false) Integer size) {

        return ApiResponse.ok(graphQueryService.getHistory(
                tankId, userId, metric, GraphInterval.from(interval), cursor, size));
    }
}
