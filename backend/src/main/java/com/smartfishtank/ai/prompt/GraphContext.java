package com.smartfishtank.ai.prompt;

import java.util.List;

/**
 * 그래프 구간 요약을 만들 때 모델에게 준 <b>입력 스냅샷</b>.
 *
 * <h2>알림 리포트와 성격이 다르다</h2>
 *
 * <pre>
 * ReportContext   사건 하나를 설명한다. alert 에 묶여 영구 보존된다(ai_report)
 * GraphContext    구간을 요약한다. 시간이 지나면 무의미해져 Redis 에서 만료된다
 * </pre>
 *
 * 그래서 이 스냅샷은 <b>DB 에 남지 않는다.</b> {@code ai_report} 에 억지로 넣으면
 * {@code alert_id NOT NULL} + {@code uq_report_alert} 와 맞지 않아 스키마를 고쳐야 하고,
 * 그건 다른 브랜치와 충돌한다.
 *
 * @param sampleCount   창 안에 실제로 들어온 원본 행 수.
 *                      <b>0 이면 모델을 부르지 않는다</b> — 할 말이 없는데 크레딧만 태운다.
 *                      활동량이 지금 그 경우이고, {@code vision_result} 에 행이 들어오면
 *                      같은 코드가 저절로 실제 요약으로 바뀐다 ({@link NoDataMessages} 참고)
 * @param trend         화면에 그려지는 구간의 버킷들. 이게 있어야 요약이 "지금 화면" 과 맞는다.
 *                      요약 통계(24시간)만으로는 시간/일 토글을 바꿔도 같은 문장이 나온다
 * @param worstLevel    등급형(암모니아) 전용. 연속형은 {@code null}
 * @param abnormalCount 🔴 데이터가 없을 때 {@code 0} 이 아니라 {@code null} 이다.
 *                      "측정을 못 했다" 와 "한 번도 안 벗어났다" 는 정반대 뜻인데,
 *                      0 으로 주면 모델이 <b>센서가 죽은 어항을 안전하다고</b> 설명한다
 */
public record GraphContext(
        String schemaVersion,
        long tankId,
        String metric,
        String metricLabel,
        String interval,
        String from,
        String to,
        long sampleCount,
        String max,
        String avg,
        String min,
        String unit,
        String worstLevel,
        Integer abnormalCount,
        String lastReceivedAt,
        List<TrendPoint> trend,
        List<ReportContext.SpeciesFacts> species
) {

    public static final String SCHEMA_VERSION = "graph-v1";

    public GraphContext {
        trend = trend == null ? List.of() : List.copyOf(trend);
        species = species == null ? List.of() : List.copyOf(species);
    }

    /** 버킷 하나. 시각은 ISO 문자열, 값은 자리수를 고정한 문자열이다. */
    public record TrendPoint(String at, String value) {
    }
}
