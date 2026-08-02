package com.smartfishtank.graph.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 스케줄 트리거의 예외 처리.
 *
 * <h2>🔴 스케줄러에서 예외가 새면 잡이 영구히 멈춘다</h2>
 *
 * <p>{@code @Scheduled} 메서드에서 예외가 위로 올라가면 그 잡의 다음 실행이
 * 다시 예약되지 않을 수 있다. 로그 한 줄 없이 롤업이 영영 멎고, 그래프는 빈 배열을
 * 돌려주면서 원인은 어디에도 안 남는다. <b>DB 가 잠깐 끊기는 것만으로 그렇게 된다.</b>
 * 우리 upsert 는 멱등이므로 한 번 실패해도 다음 실행이 같은 구간을 다시 덮으면 그만이다 —
 * 그러니 삼키는 것이 맞다.
 *
 * <p>기동 재집계는 더 세다. 거기서 예외가 나면 <b>앱 기동 자체가 실패한다.</b>
 * 롤업은 조회 편의를 위한 것이지 기동의 전제조건이 아니다.
 *
 * <p>스케줄러 인프라는 {@code common/scheduling/SchedulingConfig}(-230) 것을 그대로 탄다.
 * 여기서 검증하는 것은 트리거의 <b>예외 경계</b>뿐이다.
 */
class SensorRollupSchedulerTest {

    private SensorRollupService service;
    private SensorRollupScheduler scheduler;

    @BeforeEach
    void setUp() {
        service = Mockito.mock(SensorRollupService.class);
        scheduler = new SensorRollupScheduler(service);
        ReflectionTestUtils.setField(scheduler, "lookbackHours", 6L);
        ReflectionTestUtils.setField(scheduler, "rebuildOnStartup", true);
    }

    @Test
    @DisplayName("시간별 잡에서 예외가 나도 위로 올라가지 않는다 — 다음 실행이 살아 있어야 한다")
    void hourlyJobSwallowsException() {
        when(service.rollUpClosedHours(any(), any()))
                .thenThrow(new RuntimeException("DB 연결 끊김"));

        assertThatCode(() -> scheduler.rollUpHourly()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("실패해도 다음 실행이 같은 구간을 다시 덮는다 — upsert 가 멱등이라 복구된다")
    void nextRunRecoversAfterFailure() {
        when(service.rollUpClosedHours(any(), any()))
                .thenThrow(new RuntimeException("일시적 실패"))
                .thenReturn(12);

        scheduler.rollUpHourly();
        assertThatCode(() -> scheduler.rollUpHourly()).doesNotThrowAnyException();

        verify(service, Mockito.times(2)).rollUpClosedHours(any(), any());
    }

    @Test
    @DisplayName("시간별 잡은 설정된 lookback 만큼 되돌아본다 — 재시작으로 생긴 구멍을 메운다")
    void hourlyJobUsesConfiguredLookback() {
        scheduler.rollUpHourly();

        verify(service).rollUpClosedHours(any(), Mockito.eq(Duration.ofHours(6)));
    }

    @Test
    @DisplayName("🔴 기동 재집계가 실패해도 앱은 뜬다 — 롤업은 기동의 전제조건이 아니다")
    void startupFailureDoesNotBlockBoot() {
        when(service.rebuildAllFromRaw(any()))
                .thenThrow(new RuntimeException("원본 조회 실패"));

        assertThatCode(() -> scheduler.rebuildOnStartup()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("설정으로 기동 재집계를 끄면 서비스를 아예 부르지 않는다")
    void startupRebuildCanBeDisabled() {
        ReflectionTestUtils.setField(scheduler, "rebuildOnStartup", false);

        scheduler.rebuildOnStartup();

        verify(service, never()).rebuildAllFromRaw(any());
    }

    @Test
    @DisplayName("기동 재집계가 켜져 있으면 원본 전 구간을 다시 만든다")
    void startupRebuildRunsWhenEnabled() {
        when(service.rebuildAllFromRaw(any())).thenReturn(0);

        scheduler.rebuildOnStartup();

        verify(service).rebuildAllFromRaw(any());
        verify(service, never()).rollUpClosedHours(any(), any());
    }

    @Test
    @DisplayName("원본이 비어 있어 0건이 돌아와도 예외로 다루지 않는다 — 지금이 실제로 그 상태다")
    void emptySourceIsNotAnError() {
        // 마지막 센서 수신이 2026-07-31 16:11 이후 없다. 재집계할 것이 없는 것이 정상이다.
        when(service.rebuildAllFromRaw(any())).thenReturn(0);
        when(service.rollUpClosedHours(any(), any())).thenReturn(0);

        assertThatCode(() -> {
            scheduler.rebuildOnStartup();
            scheduler.rollUpHourly();
        }).doesNotThrowAnyException();
    }
}
