package com.smartfishtank.ai.prompt;

import com.smartfishtank.ai.prompt.ReportContext.SpeciesFacts;
import org.springframework.stereotype.Component;

/**
 * {@link GraphContext} → 그래프 카드용 지시문. <b>순수 함수다.</b>
 *
 * <h2>알림 리포트와 다른 것 — 여기엔 사건이 없다</h2>
 *
 * {@link ReportPromptBuilder} 는 "방금 이 알림이 왜 떴는가" 를 설명한다. 이쪽은 설명할
 * 사건이 없고 <b>구간의 모양</b>만 있다. 그래서 같은 지시문을 재사용하지 않는다 —
 * 원인·전망을 물으면 모델은 아무 일도 없는 구간에서 <b>없는 이상을 만들어낸다.</b>
 *
 * <h2>출력이 한 필드다</h2>
 *
 * 화면의 {@code AiSummaryCard} 는 문자열 하나를 받아 다섯 줄까지만 그린다
 * ({@code components/graph/ai-summary-card.tsx:17} {@code numberOfLines={5}}).
 * 권장 조치를 따로 받아봐야 그릴 자리가 없고, 토큰만 더 태운다.
 *
 * <h2>표본이 0인 경우는 여기 오지 않는다</h2>
 *
 * 호출부가 {@code sampleCount == 0} 이면 모델을 부르지 않고 {@link NoDataMessages} 로 끝낸다.
 * 그래서 이 지시문은 <b>데이터가 있다</b>고 전제하고 쓰여 있다.
 */
@Component
public class GraphPromptBuilder {

    /** 지시문 버전. {@link ReportPromptBuilder#VERSION} 과 같은 목적이다. */
    public static final String VERSION = "graph-p1";

    private static final String UNKNOWN = "확인 안 됨";

    private static final String INSTRUCTION = """
            너는 해수 어항을 돌보는 사람을 돕는 도우미다.
            아래 [입력] 은 어항 그래프 화면이 지금 보여주는 한 지표의 구간 통계다.
            이것을 읽고 JSON 객체 하나만 출력한다.

            [출력 형식]
            {"summary": "..."}

            [summary 에 담는다]
            - 이 구간에서 값이 어떻게 움직였는지
            - 지금 상태가 이 어항의 생물에게 괜찮은지
            - 눈에 띄는 것이 있으면 무엇을 살펴보면 좋은지

            [규칙]
            - 한국어 존댓말. 3~4문장이고 전체가 200자를 넘기지 않는다.
            - [입력] 에 없는 수치·어종·장비를 지어내지 마라. 모르는 것은 언급하지 마라.
            - 단위를 바꾸지 마라. 염분은 ppt 이고 수온은 섭씨다.
            - 값이 정상 범위 안이면 그렇다고 말해라. 없는 이상을 만들지 마라.
            - "확인 안 됨" 이라고 적힌 값은 없는 값이다. 정상이라고 단정하지 마라.
            - 화면에 그대로 나가는 문장이다. 인사말·머리말·마크다운·코드블록을 붙이지 마라.
            """;

    public String build(GraphContext context) {
        StringBuilder sb = new StringBuilder(INSTRUCTION);

        sb.append("\n[입력]\n");
        sb.append("- 지표: ").append(context.metricLabel()).append('\n');
        sb.append("- 요약 구간: 최근 24시간\n");
        sb.append("- 표본 수: ").append(context.sampleCount()).append("건\n");

        appendStats(sb, context);
        appendTrend(sb, context);
        appendSpecies(sb, context);

        return sb.toString();
    }

    // ---------------------------------------------------------------- 절별 조립

    /**
     * 연속형과 등급형은 채워지는 칸이 다르다. 암모니아는 평균이 물리적으로 무의미해
     * ({@code GraphMetric.ValueKind.LEVEL}) 최고 등급과 이탈 횟수만 온다.
     *
     * <p>{@code null} 인 칸을 억지로 적지 않는다 — {@code "평균: null"} 을 보면 모델은
     * 그 자리를 상상해서 채운다.
     */
    private void appendStats(StringBuilder sb, GraphContext context) {
        String unit = context.unit();

        if (context.worstLevel() != null) {
            sb.append("- 24시간 최고 등급: ").append(context.worstLevel()).append('\n');
            // 🔴 이탈 횟수는 데이터가 없을 때 0 이 아니라 null 이다. 그 구분을 문장에서도 지킨다.
            //    0 이라고 적으면 모델이 "한 번도 벗어나지 않았습니다" 라고 안심시키는데,
            //    실제로는 측정 자체가 없었던 것일 수 있다.
            sb.append("- 24시간 정상 이탈 횟수: ")
                    .append(context.abnormalCount() == null ? UNKNOWN : context.abnormalCount() + "회")
                    .append('\n');
            return;
        }

        sb.append("- 24시간 최고: ").append(PromptUnits.withUnit(context.max(), unit)).append('\n');
        sb.append("- 24시간 평균: ").append(PromptUnits.withUnit(context.avg(), unit)).append('\n');
        sb.append("- 24시간 최저: ").append(PromptUnits.withUnit(context.min(), unit)).append('\n');
    }

    /**
     * 화면에 그려지는 버킷들.
     *
     * <p>이게 있어야 요약이 <b>사용자가 지금 보는 그림</b>과 맞는다. 24시간 통계만 주면
     * 시간/일 토글을 바꿔도 같은 문장이 나오고, 그러면 캐시 키에 구간을 넣을 이유도 없어진다.
     */
    private void appendTrend(StringBuilder sb, GraphContext context) {
        if (context.trend().isEmpty()) {
            sb.append("- 화면 구간 추이: ").append(UNKNOWN).append('\n');
            return;
        }

        sb.append("- 화면 구간(").append(intervalLabel(context.interval())).append(") 추이:\n");
        for (GraphContext.TrendPoint point : context.trend()) {
            sb.append("    · ").append(point.at()).append(" — ")
                    .append(PromptUnits.withUnit(point.value(), context.unit())).append('\n');
        }
    }

    private void appendSpecies(StringBuilder sb, GraphContext context) {
        if (context.species().isEmpty()) {
            sb.append("- 사육 생물: 등록된 생물이 없습니다. 특정 어종을 가정하지 마세요.\n");
            return;
        }

        sb.append("- 사육 생물:\n");
        for (SpeciesFacts species : context.species()) {
            sb.append("    · ").append(species.commonName());
            if (species.quantity() != null) {
                sb.append(' ').append(species.quantity()).append("마리");
            }
            sb.append(" — 적정 수온 ").append(range(species.tempMin(), species.tempMax(), "℃"));
            sb.append(", 적정 pH ").append(range(species.phMin(), species.phMax(), ""));
            sb.append(", 적정 염분 ")
                    .append(range(species.salinityMinPpt(), species.salinityMaxPpt(),
                            PromptUnits.SALINITY_UNIT));
            sb.append('\n');
        }
    }

    // ---------------------------------------------------------------- 표기

    /** {@code HOUR} 는 한 칸이 1시간, {@code DAY} 는 하루다. 모델에게 영문 enum 을 보내지 않는다. */
    private String intervalLabel(String interval) {
        return "DAY".equals(interval) ? "하루 단위" : "1시간 단위";
    }

    private String range(String min, String max, String unit) {
        if (min == null || max == null || min.isBlank() || max.isBlank()) {
            return UNKNOWN;
        }
        return PromptUnits.withUnit(min + " ~ " + max, unit);
    }
}
