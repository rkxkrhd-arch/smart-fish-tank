package com.smartfishtank.device.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.smartfishtank.device.DeviceWatchdogProperties;
import com.smartfishtank.device.domain.MonitoredDevice;
import com.smartfishtank.device.domain.OfflineState;
import com.smartfishtank.device.domain.WatchTarget;
import com.smartfishtank.device.service.DeviceLivenessProbe;
import com.smartfishtank.device.service.DeviceOfflineAlerts;
import com.smartfishtank.device.service.OfflineStateStore;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;

/**
 * 상태 전이표. <b>이 클래스가 "알림이 몇 번 나가는가" 를 결정한다.</b>
 *
 * <p>여기가 틀리면 60초마다 {@code alert} 행이 쌓이거나(상태를 안 보는 경우) 끊겨도 아무것도
 * 안 나간다(전이를 놓치는 경우). 컨테이너 없이 전이표를 그대로 검증한다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("DeviceWatchdogScheduler 상태 전이")
class DeviceWatchdogSchedulerTest {

    private static final long TANK = 1L;
    private static final Instant NOW = Instant.parse("2026-08-02T12:00:00Z");
    private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

    private static final Set<MonitoredDevice> PICO_DOWN = EnumSet.of(MonitoredDevice.PICO);
    private static final Set<MonitoredDevice> BOTH_DOWN =
            EnumSet.of(MonitoredDevice.PICO, MonitoredDevice.JETSON);

    private static final WatchTarget TARGET = new WatchTarget(TANK, true, NOW_UTC);

    @Mock
    private DeviceLivenessProbe probe;
    @Mock
    private OfflineStateStore stateStore;
    @Mock
    private DeviceOfflineAlerts alerts;

    private DeviceWatchdogScheduler scheduler(boolean recovery) {
        return new DeviceWatchdogScheduler(probe, stateStore, alerts,
                new DeviceWatchdogProperties(true, recovery,
                        new DeviceWatchdogProperties.Pico(Duration.ofMinutes(15), List.of(TANK)),
                        new DeviceWatchdogProperties.Jetson(Duration.ofMinutes(5))));
    }

    private void given(Set<MonitoredDevice> offlineNow, OfflineState previous) {
        when(probe.offlineDevices(TARGET, NOW_UTC)).thenReturn(offlineNow);
        when(stateStore.read(TANK)).thenReturn(Optional.ofNullable(previous));
    }

    private OfflineState state(Set<MonitoredDevice> offline, Long alertId) {
        return new OfflineState(offline, "2026-08-02T11:00:00Z", alertId);
    }

    @Nested
    @DisplayName("정상 → 정상")
    class StaysOnline {

        @Test
        @DisplayName("아무것도 하지 않는다 — 행도 알림도 상태 변경도 없다")
        void does_nothing() {
            given(Set.of(), null);

            scheduler(true).checkOne(TARGET, NOW, NOW_UTC);

            verifyNoInteractions(alerts);
            verify(stateStore, never()).write(anyLong(), any());
            verify(stateStore, never()).clear(anyLong());
            verify(stateStore, never()).touch(anyLong());
        }
    }

    @Nested
    @DisplayName("정상 → 오프라인")
    class GoesOffline {

        @Test
        @DisplayName("끊김 알림 1회 + 상태 저장. 저장되는 집합과 alertId 가 알림과 일치한다")
        void alerts_once_and_stores_state() {
            given(PICO_DOWN, null);
            when(alerts.offline(TANK, PICO_DOWN, NOW)).thenReturn(812L);

            scheduler(true).checkOne(TARGET, NOW, NOW_UTC);

            verify(alerts).offline(TANK, PICO_DOWN, NOW);

            ArgumentCaptor<OfflineState> saved = ArgumentCaptor.forClass(OfflineState.class);
            verify(stateStore).write(eq(TANK), saved.capture());
            assertThat(saved.getValue().offline()).isEqualTo(PICO_DOWN);
            // alertId 를 잃으면 복구 알림이 같은 사건을 가리키지 못한다
            assertThat(saved.getValue().alertId()).isEqualTo(812L);
            assertThat(saved.getValue().since()).isEqualTo("2026-08-02T12:00:00Z");
        }

        @Test
        @DisplayName("🔴 alert 행 생성이 실패하면 상태를 저장하지 않는다 — 저장하면 다시는 시도하지 않는다")
        void does_not_store_state_when_alert_fails() {
            given(PICO_DOWN, null);
            when(alerts.offline(TANK, PICO_DOWN, NOW))
                    .thenThrow(new QueryTimeoutException("db down"));

            assertThatThrownBy(() -> scheduler(true).checkOne(TARGET, NOW, NOW_UTC))
                    .isInstanceOf(QueryTimeoutException.class);

            verify(stateStore, never()).write(anyLong(), any());
        }
    }

    @Nested
    @DisplayName("오프라인 → 오프라인")
    class StaysOffline {

        @Test
        @DisplayName("TTL 만 연장한다 — 새 행도 새 알림도 없다")
        void only_extends_ttl() {
            given(PICO_DOWN, state(PICO_DOWN, 812L));

            scheduler(true).checkOne(TARGET, NOW, NOW_UTC);

            verify(stateStore).touch(TANK);
            verifyNoInteractions(alerts);
            verify(stateStore, never()).write(anyLong(), any());
        }

        @Test
        @DisplayName("오프라인 집합이 커져도 새 사건으로 치지 않는다 — 떨림이 행 증식이 되는 것을 막는다")
        void growing_set_is_not_a_new_event() {
            given(BOTH_DOWN, state(PICO_DOWN, 812L));

            scheduler(true).checkOne(TARGET, NOW, NOW_UTC);

            // 의도된 단순화다. 대가는 문구가 "센서 모듈" 에 머무는 것이고,
            // 사용자가 할 행동(기기를 살펴본다)이 같아서 감수한다.
            verifyNoInteractions(alerts);
            verify(stateStore).touch(TANK);
        }
    }

    @Nested
    @DisplayName("오프라인 → 정상")
    class Recovers {

        @Test
        @DisplayName("직전에 끊겼던 기기로 복구 알림을 보내고 상태를 지운다")
        void notifies_and_clears() {
            given(Set.of(), state(PICO_DOWN, 812L));

            scheduler(true).checkOne(TARGET, NOW, NOW_UTC);

            // 지금 오프라인인 것은 없다. 상태에 남은 집합이 "무엇이 돌아왔는가" 의 유일한 답이다.
            verify(alerts).online(TANK, PICO_DOWN, NOW);
            verify(stateStore).clear(TANK);
        }

        @Test
        @DisplayName("recovery=false 면 알리지 않는다. 그래도 상태는 반드시 지운다")
        void clears_state_even_when_recovery_disabled() {
            given(Set.of(), state(PICO_DOWN, 812L));

            scheduler(false).checkOne(TARGET, NOW, NOW_UTC);

            verify(alerts, never()).online(anyLong(), anySet(), any());
            // 안 지우면 다음 outage 가 "이어지는 중" 으로 읽혀 끊김 알림이 영영 안 나간다
            verify(stateStore).clear(TANK);
        }

        @Test
        @DisplayName("끊김 알림이 나간 적 없으면 복구도 나가지 않는다 — 상태가 없으면 사건도 없었다")
        void no_recovery_without_prior_offline() {
            given(Set.of(), null);

            scheduler(true).checkOne(TARGET, NOW, NOW_UTC);

            verifyNoInteractions(alerts);
        }
    }

    @Nested
    @DisplayName("Redis 장애")
    class RedisDown {

        @Test
        @DisplayName("🔴 상태를 못 읽으면 그 어항의 이번 틱을 버린다 — 없는 것으로 다루면 1분마다 행이 쌓인다")
        void skips_tick_when_state_unreadable() {
            when(probe.offlineDevices(TARGET, NOW_UTC)).thenReturn(PICO_DOWN);
            when(stateStore.read(TANK)).thenThrow(new QueryTimeoutException("redis down"));

            assertThatThrownBy(() -> scheduler(true).checkOne(TARGET, NOW, NOW_UTC))
                    .isInstanceOf(QueryTimeoutException.class);

            verifyNoInteractions(alerts);
        }

        @Test
        @DisplayName("한 어항이 터져도 나머지 어항은 계속 판정한다")
        void one_tank_failure_does_not_stop_others() {
            WatchTarget other = new WatchTarget(7L, true, null);
            when(probe.targets()).thenReturn(List.of(TARGET, other));
            when(probe.offlineDevices(TARGET, NOW_UTC))
                    .thenThrow(new QueryTimeoutException("redis down"));
            when(probe.offlineDevices(eq(other), any())).thenReturn(Set.of());
            when(stateStore.read(7L)).thenReturn(Optional.empty());

            scheduler(true).check();

            // 1번 어항의 오류가 7번 어항의 경보를 삼키면 안 된다
            verify(probe).offlineDevices(eq(other), any());
        }
    }

    @Nested
    @DisplayName("스위치")
    class Disabled {

        @Test
        @DisplayName("enabled=false 면 조회조차 하지 않는다")
        void does_nothing_when_disabled() {
            new DeviceWatchdogScheduler(probe, stateStore, alerts,
                    new DeviceWatchdogProperties(false, true,
                            new DeviceWatchdogProperties.Pico(Duration.ofMinutes(15), List.of(TANK)),
                            new DeviceWatchdogProperties.Jetson(Duration.ofMinutes(5))))
                    .check();

            verifyNoInteractions(probe, stateStore, alerts);
        }
    }
}
