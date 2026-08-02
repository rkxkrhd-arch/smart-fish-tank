package com.smartfishtank.graph.dto;

import com.smartfishtank.sensor.entity.AmmoniaLevel;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * {@code GET /api/v1/tanks/{tankId}/graph/history} 응답. 한 번에 <b>10칸</b>씩 준다.
 *
 * <p><b>커서는 데이터가 아니라 시간 격자에서 뽑는다.</b> 이게 이 응답의 핵심 규칙이다.
 *
 * <p>빈 버킷은 {@code points} 에 없다 — {@code GROUP BY} 는 데이터가 있는 버킷만 만들고,
 * 구멍을 0 으로 채우면 "수온이 0도로 떨어졌다" 로 보인다. 구멍은 구멍으로 두고
 * 클라이언트가 선을 끊어 그린다.
 *
 * <p>그런데 그 규칙 때문에 <b>커서를 응답 데이터에서 뽑으면 페이징이 죽는다.</b>
 * 10시간 구간이 통째로 비면 {@code points} 가 0개라 "가장 오래된 점" 이 없고,
 * 더 과거에 데이터가 있어도 다음 커서를 만들 수 없어 <b>영구히 막힌다.</b>
 * 듬성듬성한 경우에도 스와이프 한 번의 시간 점프가 매번 달라져 x축이 어긋난다.
 * 그래서 {@code from} 은 언제나 {@code cursor − size × interval} 이고 데이터와 무관하다.
 *
 * @param from        이 페이지 창의 <b>포함</b> 하한(= 가장 오래된 버킷의 시작).
 * @param to          이 페이지 창의 <b>배타</b> 상한. 요청의 {@code cursor} 가 그대로 들어온다.
 * @param nextCursor  다음(더 과거) 페이지에 쓸 커서. 값은 {@code from} 과 같다.
 *                    <b>더 과거에 데이터가 없으면 null 이다</b> — {@code hasMore} 참조.
 * @param hasMore     {@code from} 이전에 이 어항·지표의 행이 하나라도 있는가.
 *                    <p>🔴 <b>이 필드가 없으면 죽은 센서에서 무한 스와이프가 난다.</b>
 *                    커서가 시간 격자를 따라가므로 데이터가 영영 없는 지표(현재 PH·AMMONIA·ACTIVITY)에서도
 *                    빈 페이지가 끝없이 나온다. 클라이언트는 {@code nextCursor == null} 이면 멈춰야 한다.
 */
public record GraphHistoryResponse(
        Long tankId,
        GraphMetric metric,
        GraphInterval interval,
        LocalDateTime from,
        LocalDateTime to,
        LocalDateTime nextCursor,
        boolean hasMore,
        int pointCount,
        List<Point> points
) {

    public static GraphHistoryResponse of(
            Long tankId, GraphMetric metric, GraphInterval interval,
            LocalDateTime from, LocalDateTime to, boolean hasMore, List<Point> points) {

        // nextCursor 와 hasMore 가 어긋나면 클라이언트가 멈출 수 없다. 한 곳에서 같이 정한다.
        return new GraphHistoryResponse(tankId, metric, interval, from, to,
                hasMore ? from : null, hasMore, points.size(), points);
    }

    /**
     * 버킷 한 칸.
     *
     * <p>지표 종류에 따라 채워지는 칸이 다르다 — 연속형은 {@code avg·min·max},
     * 등급형(암모니아)은 {@code level} 이다. {@link GraphSummaryResponse} 와 같은 이유로
     * 안 쓰는 칸은 <b>null 을 그대로 내보낸다.</b>
     *
     * @param bucketStart 버킷 시작 시각(UTC). {@code received_at} 을 절삭한 값이다.
     *                    ⚠️ {@code measured_at} 이 아니다 — 기기 시계가 +9시간 미래라
     *                    그걸로 자르면 그래프가 통째로 9시간 밀린다.
     * @param level       그 버킷에서 <b>가장 위험했던</b> 단계. 평균이 아니라 최댓값이다 —
     *                    SAFE 와 ALARM 의 평균이 ALERT 라는 것은 물리적 의미가 없다.
     * @param count       그 버킷에 실제로 들어온 원본 행 수. 5초 주기라 1시간이면 720 이 정상이고,
     *                    그보다 작으면 그 구간에 유실이 있었다는 뜻이다. 진단에 쓸 수 있게 노출한다.
     */
    public record Point(
            LocalDateTime bucketStart,

            // ── 연속형 전용 ──
            BigDecimal avg,
            BigDecimal min,
            BigDecimal max,

            // ── 등급형(암모니아) 전용 ──
            AmmoniaLevel level,

            long count
    ) {

        public static Point continuous(LocalDateTime bucketStart,
                                       BigDecimal avg, BigDecimal min, BigDecimal max, long count) {
            return new Point(bucketStart, avg, min, max, null, count);
        }

        public static Point level(LocalDateTime bucketStart, AmmoniaLevel level, long count) {
            return new Point(bucketStart, null, null, null, level, count);
        }
    }
}
