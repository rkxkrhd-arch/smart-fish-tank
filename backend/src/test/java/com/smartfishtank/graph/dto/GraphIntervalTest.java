package com.smartfishtank.graph.dto;

import com.smartfishtank.common.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 버킷 경계. <b>경계는 조용히 틀리는 자리라 값을 못박아 둔다.</b>
 *
 * <p>저장값은 UTC({@code received_at} = 서버가 찍은 시각)인데 사용자가 보는 "하루" 는
 * KST 자정 기준이다. 그래서 <b>일 버킷만</b> 9시간을 더해 자르고 되돌린다.
 * <b>시간 버킷은 그 처리가 필요 없다</b> — KST 오프셋이 정확히 +9시간(분 단위가 아님)이라
 * UTC 의 정시와 KST 의 정시가 같은 순간이다. 불필요한 변환을 넣지 않았다는 것도 여기서 지킨다.
 */
class GraphIntervalTest {

    @Test
    @DisplayName("시간 버킷은 분·초·밀리초를 버린다")
    void hourTruncatesBelowHour() {
        assertThat(GraphInterval.HOUR.truncate(LocalDateTime.parse("2026-08-02T01:59:59.999")))
                .isEqualTo(LocalDateTime.parse("2026-08-02T01:00"));
    }

    @Test
    @DisplayName("이미 정시면 시간 버킷이 그대로다 — 한 칸 밀리지 않는다")
    void hourOnBoundaryIsUnchanged() {
        LocalDateTime 정시 = LocalDateTime.parse("2026-08-02T01:00");
        assertThat(GraphInterval.HOUR.truncate(정시)).isEqualTo(정시);
    }

    @Test
    @DisplayName("시간 버킷은 타임존 보정이 필요 없다 — KST 오프셋이 정확히 정시 단위라서다")
    void hourNeedsNoTimezoneShift() {
        LocalDateTime utc = LocalDateTime.parse("2026-08-02T14:30");

        // KST 로 옮겨 자른 뒤 되돌려도 결과가 같다. 그래서 HOUR 에는 그 왕복을 넣지 않았다.
        LocalDateTime kst경유 = utc.plusHours(9).truncatedTo(ChronoUnit.HOURS).minusHours(9);

        assertThat(GraphInterval.HOUR.truncate(utc)).isEqualTo(kst경유);
    }

    /**
     * 🔴 일 버킷의 핵심 — KST 자정은 UTC 15:00 이다.
     *
     * <p>UTC 자정으로 자르면 하루가 <b>KST 오전 9시에 시작</b>해 일 그래프가 통째로 9시간 밀린다.
     * 화면 축 라벨이 {@code "7/6"}·{@code "오늘"} 이라 사용자는 KST 자정을 기대한다.
     */
    @ParameterizedTest(name = "UTC {0} → 버킷 {1}")
    @DisplayName("일 버킷은 KST 자정에서 끊긴다 — 경계는 UTC 15:00")
    @CsvSource({
            // KST 2026-08-02 하루 = UTC 08-01 15:00 ~ 08-02 15:00
            "2026-08-01T15:00, 2026-08-01T15:00",   // KST 08-02 00:00 정각 — 새 버킷 시작
            "2026-08-01T23:59, 2026-08-01T15:00",   // KST 08-02 08:59
            "2026-08-02T00:00, 2026-08-01T15:00",   // KST 08-02 09:00 — UTC 자정이지만 같은 KST 하루다
            "2026-08-02T14:59, 2026-08-01T15:00",   // KST 08-02 23:59 — 아직 같은 날
            "2026-08-02T15:00, 2026-08-02T15:00",   // KST 08-03 00:00 — 여기서 넘어간다
    })
    void dayBucketBreaksAtKstMidnight(String utc, String expected) {
        assertThat(GraphInterval.DAY.truncate(LocalDateTime.parse(utc)))
                .isEqualTo(LocalDateTime.parse(expected));
    }

    @Test
    @DisplayName("UTC 자정으로 자르면 KST 기준과 달라진다 — 이 차이가 9시간 밀림의 정체다")
    void utcTruncationWouldBeWrong() {
        LocalDateTime utc = LocalDateTime.parse("2026-08-02T14:59");   // KST 08-02 23:59

        LocalDateTime kst기준 = GraphInterval.DAY.truncate(utc);
        LocalDateTime utc기준 = utc.truncatedTo(ChronoUnit.DAYS);

        assertThat(kst기준).isEqualTo(LocalDateTime.parse("2026-08-01T15:00"));
        assertThat(utc기준).isEqualTo(LocalDateTime.parse("2026-08-02T00:00"));
        assertThat(kst기준)
                .as("둘이 같아지면 KST 보정이 사라진 것이다")
                .isNotEqualTo(utc기준);
    }

    @Test
    @DisplayName("버킷 길이는 시간 1시간·일 24시간이다 — 창 크기가 이 값 곱하기 10이다")
    void stepSizes() {
        assertThat(GraphInterval.HOUR.step().toHours()).isEqualTo(1);
        assertThat(GraphInterval.DAY.step().toHours()).isEqualTo(24);
    }

    @ParameterizedTest(name = "\"{0}\" → HOUR")
    @DisplayName("interval 을 생략하거나 대소문자가 달라도 해석한다")
    @ValueSource(strings = {"HOUR", "hour", "Hour", " "})
    void parsesLenientlyToHour(String raw) {
        assertThat(GraphInterval.from(raw)).isEqualTo(GraphInterval.HOUR);
    }

    @Test
    @DisplayName("null 이면 기본값 HOUR 다")
    void nullDefaultsToHour() {
        assertThat(GraphInterval.from(null)).isEqualTo(GraphInterval.HOUR);
    }

    @Test
    @DisplayName("모르는 interval 은 400 이다 — 조용히 기본값으로 떨어뜨리지 않는다")
    void unknownIntervalIsRejected() {
        // 조용히 HOUR 로 떨어뜨리면 오타 난 요청이 "왜 일 그래프가 아니지" 로 돌아온다.
        assertThatThrownBy(() -> GraphInterval.from("WEEK"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("WEEK");
    }
}
