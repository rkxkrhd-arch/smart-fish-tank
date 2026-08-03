package com.smartfishtank.ai.prompt;

import com.smartfishtank.ai.prompt.GraphContext.TrendPoint;
import com.smartfishtank.ai.prompt.ReportContext.SpeciesFacts;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 그래프 카드 지시문 조립.
 *
 * <p>알림 리포트와 달리 <b>설명할 사건이 없다.</b> 그래서 원인·전망을 묻지 않는다 —
 * 물으면 모델은 아무 일도 없는 구간에서 없는 이상을 만들어낸다.
 */
class GraphPromptBuilderTest {

    private final GraphPromptBuilder builder = new GraphPromptBuilder();

    private static final SpeciesFacts CLOWNFISH = new SpeciesFacts(
            "흰동가리", "Amphiprion ocellaris", 1,
            "24.0", "26.0", "8.0", "8.4", "26.60", "33.20");

    @Test
    @DisplayName("연속형은 최고·평균·최저를 준다")
    void continuousMetricGivesMaxAvgMin() {
        String prompt = builder.build(continuous());

        assertThat(prompt)
                .contains("지표: 수온")
                .contains("24시간 최고: 26.8 ℃")
                .contains("24시간 평균: 25.9 ℃")
                .contains("24시간 최저: 25.1 ℃");
    }

    @Test
    @DisplayName("등급형은 최고 등급과 이탈 횟수를 준다 — 평균은 물리적으로 무의미해 넣지 않는다")
    void levelMetricGivesWorstAndCount() {
        String prompt = builder.build(ammonia("ALARM", 3));

        assertThat(prompt)
                .contains("24시간 최고 등급: ALARM")
                .contains("24시간 정상 이탈 횟수: 3회")
                .doesNotContain("24시간 평균");
    }

    @Test
    @DisplayName("🔴 이탈 횟수가 없으면 \"확인 안 됨\" 이다 — 0회라고 적으면 죽은 센서를 안전하다고 설명한다")
    void missingAbnormalCountIsNotZero() {
        String prompt = builder.build(ammonia("SAFE", null));

        assertThat(prompt)
                .contains("24시간 정상 이탈 횟수: 확인 안 됨")
                .doesNotContain("0회");
    }

    @Test
    @DisplayName("화면 구간의 버킷을 준다 — 이게 없으면 시간/일 토글을 바꿔도 같은 문장이 나온다")
    void includesTrendOfVisibleWindow() {
        String prompt = builder.build(continuous());

        assertThat(prompt)
                .contains("화면 구간(1시간 단위) 추이:")
                .contains("2026-08-03T04:00:00Z — 25.4 ℃")
                .contains("2026-08-03T05:00:00Z — 26.8 ℃");
    }

    @Test
    @DisplayName("구간 이름을 한국어로 바꿔 준다 — 모델에게 영문 enum 을 보내지 않는다")
    void translatesIntervalLabel() {
        GraphContext day = new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "TEMPERATURE", "수온",
                "DAY", "2026-08-02T05:00:00Z", "2026-08-03T05:00:00Z", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, "2026-08-03T05:00:00Z",
                List.of(new TrendPoint("2026-08-02T15:00:00Z", "25.4")), List.of());

        assertThat(builder.build(day)).contains("화면 구간(하루 단위) 추이:");
    }

    @Test
    @DisplayName("어종이 없으면 가정하지 말라고 못 박는다")
    void tellsModelNotToAssumeSpecies() {
        assertThat(builder.build(continuous())).contains("등록된 생물이 없습니다");
    }

    @Test
    @DisplayName("어종이 있으면 도감 범위를 ppt 로 준다")
    void includesSpeciesRangesInPpt() {
        GraphContext withSpecies = new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "TEMPERATURE", "수온",
                "HOUR", "2026-08-02T05:00:00Z", "2026-08-03T05:00:00Z", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, "2026-08-03T05:00:00Z",
                List.of(), List.of(CLOWNFISH));

        assertThat(builder.build(withSpecies)).contains("적정 염분 26.60 ~ 33.20 ppt");
    }

    @Test
    @DisplayName("없는 이상을 만들지 말라고 지시한다 — 사건이 없는 구간이 대부분이다")
    void forbidsInventingProblems() {
        assertThat(builder.build(continuous()))
                .contains("값이 정상 범위 안이면 그렇다고 말해라. 없는 이상을 만들지 마라.");
    }

    // ---------------------------------------------------------------- 픽스처

    private GraphContext continuous() {
        return new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "TEMPERATURE", "수온",
                "HOUR", "2026-08-02T05:00:00Z", "2026-08-03T05:00:00Z", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, "2026-08-03T05:00:00Z",
                List.of(new TrendPoint("2026-08-03T04:00:00Z", "25.4"),
                        new TrendPoint("2026-08-03T05:00:00Z", "26.8")),
                List.of());
    }

    private GraphContext ammonia(String worstLevel, Integer abnormalCount) {
        return new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "AMMONIA", "암모니아",
                "HOUR", "2026-08-02T05:00:00Z", "2026-08-03T05:00:00Z", 1440,
                null, null, null, "", worstLevel, abnormalCount, "2026-08-03T05:00:00Z",
                List.of(), List.of());
    }
}
