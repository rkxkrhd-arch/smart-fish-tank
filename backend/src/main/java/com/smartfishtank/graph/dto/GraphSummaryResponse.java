package com.smartfishtank.graph.dto;

import com.smartfishtank.sensor.entity.AmmoniaLevel;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code GET /api/v1/tanks/{tankId}/graph/summary} 응답.
 *
 * <p><b>화면의 시간/일 토글과 무관하게 언제나 현재 시각 기준 24시간</b>이다.
 * 토글을 바꿔도 이 숫자는 변하지 않는다.
 *
 * <p><b>🔴 null 을 JSON 에서 지우지 마라.</b> 이 레코드에는 {@code @JsonInclude(NON_NULL)} 을
 * 붙이지 않았다. 데이터가 없을 때 {@code "avg": null} 이 <b>보여야</b> 클라이언트가
 * "값이 없다" 를 명시적으로 다룰 수 있다. 필드를 통째로 빼면 오타·계약 변경과 구분되지 않는다.
 *
 * <p>지표 종류에 따라 채워지는 칸이 다르다({@link GraphMetric.ValueKind}).
 * <pre>
 *   연속형(TEMPERATURE·PH·ACTIVITY)  max·avg·min 채움 / worstLevel·abnormalCount 는 null
 *   등급형(AMMONIA)                   worstLevel·abnormalCount 채움 / max·avg·min 은 null
 *   계단형(SALINITY)                  max·min 채움 / <b>avg 는 null</b> / worstLevel·abnormalCount 는 null
 * </pre>
 * 한 레코드로 합친 이유 — 화면의 요약 바는 탭에 따라 항목 3개를 갈아끼우는 하나의 컴포넌트라
 * 응답도 하나여야 분기가 단순하다. {@code valueKind} 를 보고 어느 쪽을 읽을지 정하면 된다.
 *
 * @param sampleCount    24시간 창에 실제로 들어온 원본 행 수. <b>0 은 정직한 값이라 0 으로 둔다</b>
 *                       (통계와 달리 "몇 건이었나" 에는 "없음" 이 아니라 "0건" 이 맞다).
 * @param lastReceivedAt <b>창 밖까지 포함한</b> 그 지표의 마지막 수신 시각. 한 번도 없었으면 null.
 *                       "센서 데이터가 원래 없다"(null)와 "있었는데 지금 조용하다"(값 있음)를
 *                       구분하라고 넣는다 — 둘 다 {@code points=[]} 라 이 필드 없이는 같아 보인다.
 *                       ⚠️ 미결 I. 관제탑이 "FE 가 /sensors/latest 를 쓰면 된다" 로 판단하면 지운다.
 */
public record GraphSummaryResponse(
        Long tankId,
        GraphMetric metric,

        /**
         * 이 지표를 어떻게 그려야 하는가. {@code GraphHistoryResponse.valueKind} 와 같은 값이다 —
         * 요약 바와 본문 그래프가 같은 판단을 두 곳에서 하지 않게 한다.
         */
        GraphMetric.ValueKind valueKind,
        String unit,
        LocalDateTime from,
        LocalDateTime to,
        long sampleCount,

        // ── 연속형 전용 ──
        BigDecimal max,
        BigDecimal avg,
        BigDecimal min,

        // ── 등급형(암모니아) 전용 ──
        AmmoniaLevel worstLevel,
        Integer abnormalCount,

        LocalDateTime lastReceivedAt
) {

    /** 연속형(수온·pH·활동량) 요약. 데이터가 없으면 max·avg·min 에 null 을 넣어 부른다. */
    public static GraphSummaryResponse continuous(
            Long tankId, GraphMetric metric, LocalDateTime from, LocalDateTime to,
            long sampleCount, BigDecimal max, BigDecimal avg, BigDecimal min,
            LocalDateTime lastReceivedAt) {

        return new GraphSummaryResponse(tankId, metric, metric.valueKind(), metric.unit(), from, to,
                sampleCount, max, avg, min, null, null, lastReceivedAt);
    }

    /**
     * 계단형(염도) 요약. <b>{@code avg} 를 채우지 않는다.</b>
     *
     * <p>"24시간 평균 염도 31.3 ppt" 는 <b>어떤 수위에서도 관측되지 않는 값</b>이다.
     * 접점이 둘이라 값이 셋뿐이고, 그 셋을 시간 가중으로 섞은 숫자를 평균이라고 부르면
     * 사용자는 그것을 측정값으로 읽는다. 근거 전문은 {@code GraphMetric.ValueKind.STEP} 에 있다.
     *
     * <p>{@code max}·{@code min} 은 실제로 관측된 값이라 그대로 준다 —
     * {@code max} 는 가장 말랐던 순간, {@code min} 은 가장 넘쳤던 순간이다. 염도는
     * <b>양쪽이 다 위험</b>하므로 암모니아처럼 최댓값 하나로 접을 수 없다.
     */
    public static GraphSummaryResponse step(
            Long tankId, GraphMetric metric, LocalDateTime from, LocalDateTime to,
            long sampleCount, BigDecimal max, BigDecimal min, LocalDateTime lastReceivedAt) {

        return new GraphSummaryResponse(tankId, metric, metric.valueKind(), metric.unit(), from, to,
                sampleCount, max, null, min, null, null, lastReceivedAt);
    }

    /**
     * 암모니아 요약.
     *
     * <p><b>🔴 {@code abnormalCount} 는 데이터가 없을 때 반드시 null 이다. 0 이 아니다.</b>
     * "측정을 못 했다" 와 "측정했는데 한 번도 안 벗어났다" 는 정반대 의미인데,
     * 0 을 주면 화면에 "정상 이탈 0회" 가 떠서 <b>센서가 죽었는데 안전하다고 읽힌다.</b>
     * 그래서 이 파라미터는 {@code int} 가 아니라 {@link Integer} 다.
     */
    public static GraphSummaryResponse ammonia(
            Long tankId, LocalDateTime from, LocalDateTime to,
            long sampleCount, AmmoniaLevel worstLevel, Integer abnormalCount,
            LocalDateTime lastReceivedAt) {

        return new GraphSummaryResponse(tankId, GraphMetric.AMMONIA,
                GraphMetric.AMMONIA.valueKind(), GraphMetric.AMMONIA.unit(),
                from, to, sampleCount, null, null, null, worstLevel, abnormalCount, lastReceivedAt);
    }
}
