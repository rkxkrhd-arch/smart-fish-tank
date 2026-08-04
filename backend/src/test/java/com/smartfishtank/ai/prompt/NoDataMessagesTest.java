package com.smartfishtank.ai.prompt;

import com.smartfishtank.graph.dto.GraphMetric;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class NoDataMessagesTest {

    @ParameterizedTest(name = "{0}")
    @DisplayName("모든 지표에 문구가 있다 — 빈 카드는 실패가 성공처럼 보이는 화면이다")
    @EnumSource(GraphMetric.class)
    void everyMetricHasAMessage(GraphMetric metric) {
        assertThat(NoDataMessages.of(metric)).isNotBlank();
    }

    @Test
    @DisplayName("활동량은 카메라 모듈을 가리킨다 — 센서 문구로 뭉치면 무엇을 확인할지 알 수 없다")
    void activityPointsAtTheCamera() {
        assertThat(NoDataMessages.of(GraphMetric.ACTIVITY)).contains("카메라 모듈");
    }

    @Test
    @DisplayName("수질 지표는 센서를 가리킨다 — 원인도 사용자가 할 일도 다르다")
    void sensorMetricsPointAtTheSensor() {
        assertThat(NoDataMessages.of(GraphMetric.TEMPERATURE)).contains("센서");
        assertThat(NoDataMessages.of(GraphMetric.TEMPERATURE)).doesNotContain("카메라");
    }
}
