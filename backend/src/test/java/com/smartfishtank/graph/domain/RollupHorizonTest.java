package com.smartfishtank.graph.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 원본과 롤업의 경계 규칙. 이 작업의 핵심 판단이라 별도로 못박는다.
 *
 * <p>롤업 배치는 <b>매시 5분</b>에 돈다({@code SensorRollupScheduler} cron {@code 0 5 * * * *}).
 * 그래서 정시부터 5분까지는 <b>직전 시간 버킷이 아직 롤업에 없다.</b> 그 구간을 롤업에서 읽으면
 * 그래프 끝에 구멍이 뚫린다 — 데이터는 원본에 멀쩡히 있는데 화면에서만 사라진다.
 */
class RollupHorizonTest {

    @Test
    @DisplayName("롤업 지평은 직전 정시가 아니라 그보다 한 시간 더 앞이다 — 배치가 매시 5분에 돌기 때문")
    void rollupEndIsOneHourBeforeCurrentBucket() {
        // 10:03 — 09:00 버킷은 닫혔지만 배치(10:05)가 아직 안 돌았다
        RollupHorizon horizon = RollupHorizon.at(LocalDateTime.parse("2026-08-03T10:03"));

        assertThat(horizon.rollupEnd()).isEqualTo(LocalDateTime.parse("2026-08-03T09:00"));
    }

    @Test
    @DisplayName("정시 정각에도 직전 버킷을 롤업에서 읽지 않는다 — 그 순간이 가장 위험하다")
    void staysSafeExactlyOnTheHour() {
        // 10:00:00 — 09:00 버킷이 방금 닫혔다. 배치는 5분 뒤다.
        RollupHorizon horizon = RollupHorizon.at(LocalDateTime.parse("2026-08-03T10:00"));

        assertThat(horizon.rollupEnd()).isEqualTo(LocalDateTime.parse("2026-08-03T09:00"));
    }

    @Test
    @DisplayName("배치가 이미 돈 뒤(10:59)에도 같은 경계를 쓴다 — 분을 보고 흔들리면 재현이 안 된다")
    void doesNotDependOnMinutes() {
        RollupHorizon early = RollupHorizon.at(LocalDateTime.parse("2026-08-03T10:00"));
        RollupHorizon late = RollupHorizon.at(LocalDateTime.parse("2026-08-03T10:59"));

        assertThat(early.rollupEnd()).isEqualTo(late.rollupEnd());
    }

    @Test
    @DisplayName("원본이 맡는 구간은 최대 두 시간이다 — 5초 주기라도 스캔이 가볍다")
    void rawWindowStaysWithinTwoHours() {
        LocalDateTime now = LocalDateTime.parse("2026-08-03T10:59:59");

        RollupHorizon horizon = RollupHorizon.at(now);

        assertThat(java.time.Duration.between(horizon.rollupEnd(), now))
                .isLessThanOrEqualTo(java.time.Duration.ofHours(2));
    }

    @Test
    @DisplayName("창이 통째로 지평 뒤쪽이면 롤업을 쓰지 않는다 — 빈 구간을 쿼리로 보내지 않는다")
    void skipsRollupWhenWindowIsEntirelyRecent() {
        RollupHorizon horizon = RollupHorizon.at(LocalDateTime.parse("2026-08-03T10:03"));

        assertThat(horizon.hasRollupPortion(LocalDateTime.parse("2026-08-03T09:00")))
                .as("09:00 이후만 보는 창은 전부 원본이다")
                .isFalse();
        assertThat(horizon.hasRollupPortion(LocalDateTime.parse("2026-08-03T08:00")))
                .isTrue();
    }

    @Test
    @DisplayName("롤업 상한은 창의 상한을 넘지 않는다 — 과거 페이지를 볼 때 창 밖까지 긁으면 안 된다")
    void rollupUpperBoundIsClampedToWindow() {
        RollupHorizon horizon = RollupHorizon.at(LocalDateTime.parse("2026-08-03T10:03"));

        // 과거 페이지: 어제 구간만 본다. 지평(09:00)이 아니라 창의 상한이 이겨야 한다.
        assertThat(horizon.rollupEndWithin(LocalDateTime.parse("2026-08-02T12:00")))
                .isEqualTo(LocalDateTime.parse("2026-08-02T12:00"));

        // 최신 페이지: 창 상한이 지평보다 뒤라 지평이 이긴다.
        assertThat(horizon.rollupEndWithin(LocalDateTime.parse("2026-08-03T10:03")))
                .isEqualTo(LocalDateTime.parse("2026-08-03T09:00"));
    }
}
