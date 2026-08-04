package com.smartfishtank.device.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartfishtank.device.DeviceWatchdogProperties;
import com.smartfishtank.device.domain.MonitoredDevice;
import com.smartfishtank.device.domain.WatchTarget;
import com.smartfishtank.device.repository.DeviceLivenessRepository;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * 생존 판정. <b>이 클래스가 이 티켓의 핵심 로직이다.</b>
 *
 * <p>Redis 도 DB 도 스프링 컨텍스트도 쓰지 않는다 — 판정 함수가 기준 시각을 인자로 받고
 * 저장소를 주입받게 설계했기 때문이다. 컨테이너 없이 돌릴 수 있다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("DeviceLivenessProbe")
class DeviceLivenessProbeTest {

    private static final long TANK = 1L;
    private static final Duration PICO_THRESHOLD = Duration.ofMinutes(15);
    private static final Duration JETSON_THRESHOLD = Duration.ofMinutes(5);

    /** 고정 기준 시각. {@code now()} 를 쓰면 경계 테스트가 실행 순간에 따라 흔들린다. */
    private static final LocalDateTime NOW =
            LocalDateTime.of(2026, Month.AUGUST, 2, 12, 0, 0);

    @Mock
    private DeviceLivenessRepository repository;

    private DeviceLivenessProbe probe;

    @BeforeEach
    void setUp() {
        probe = new DeviceLivenessProbe(repository, properties(List.of(TANK)));
    }

    private DeviceWatchdogProperties properties(List<Long> picoTanks) {
        return new DeviceWatchdogProperties(
                true, true,
                new DeviceWatchdogProperties.Pico(PICO_THRESHOLD, picoTanks),
                new DeviceWatchdogProperties.Jetson(JETSON_THRESHOLD));
    }

    /** Pico 만 있는 대상. */
    private WatchTarget picoOnly() {
        return new WatchTarget(TANK, true, null);
    }

    /** Jetson 만 있는 대상. */
    private WatchTarget jetsonOnly(LocalDateTime lastSeen) {
        return new WatchTarget(TANK, false, lastSeen);
    }

    @Nested
    @DisplayName("Pico — sensor_reading.received_at 으로 판정한다")
    class Pico {

        @Test
        @DisplayName("임계보다 어리면 온라인이다")
        void online_when_fresh() {
            when(repository.findLastSensorReceivedAt(TANK))
                    .thenReturn(Optional.of(NOW.minusMinutes(14).minusSeconds(59)));

            assertThat(probe.offlineDevices(picoOnly(), NOW)).isEmpty();
        }

        @Test
        @DisplayName("나이가 임계와 정확히 같으면 오프라인이다 — 경계는 오프라인 쪽에 속한다")
        void offline_on_exact_threshold() {
            when(repository.findLastSensorReceivedAt(TANK))
                    .thenReturn(Optional.of(NOW.minus(PICO_THRESHOLD)));

            assertThat(probe.offlineDevices(picoOnly(), NOW))
                    .containsExactly(MonitoredDevice.PICO);
        }

        @Test
        @DisplayName("27시간 끊겨 있으면 오프라인이다 — 조회에 기간 상한이 없다")
        void offline_after_long_outage() {
            when(repository.findLastSensorReceivedAt(TANK))
                    .thenReturn(Optional.of(NOW.minusHours(27)));

            assertThat(probe.offlineDevices(picoOnly(), NOW))
                    .containsExactly(MonitoredDevice.PICO);
        }

        @Test
        @DisplayName("받은 값이 하나도 없으면 오프라인이다 — 대상에 들어온 이상 있어야 할 값이다")
        void offline_when_never_received() {
            when(repository.findLastSensorReceivedAt(TANK)).thenReturn(Optional.empty());

            assertThat(probe.offlineDevices(picoOnly(), NOW))
                    .containsExactly(MonitoredDevice.PICO);
        }

        @Test
        @DisplayName("🔴 수신 시각이 미래여도 오프라인이 아니다 — 나이가 음수인 것은 죽은 게 아니다")
        void future_timestamp_is_not_offline() {
            // received_at 은 서버가 찍으므로 실제로 미래가 될 일은 없다. 그래도 고정한다 —
            // 누군가 measured_at(+9시간 미래)으로 바꾸면 이 테스트가 먼저 깨져야 한다.
            // 그 컬럼을 쓰면 나이가 -9시간이라 영원히 온라인으로 나오고, 증상이 "알림이 안 온다" 뿐이라
            // 아무도 원인을 찾지 못한다.
            when(repository.findLastSensorReceivedAt(TANK))
                    .thenReturn(Optional.of(NOW.plusHours(9)));

            assertThat(probe.offlineDevices(picoOnly(), NOW)).isEmpty();
        }

        @Test
        @DisplayName("Pico 가 없는 어항은 센서 수신을 조회조차 하지 않는다")
        void skips_query_when_no_pico() {
            probe.offlineDevices(jetsonOnly(NOW), NOW);

            verify(repository, never()).findLastSensorReceivedAt(anyLong());
        }
    }

    @Nested
    @DisplayName("Jetson — device.last_seen_at 으로 판정한다")
    class Jetson {

        @Test
        @DisplayName("임계보다 어리면 온라인이다")
        void online_when_fresh() {
            assertThat(probe.offlineDevices(jetsonOnly(NOW.minusMinutes(4)), NOW)).isEmpty();
        }

        @Test
        @DisplayName("나이가 임계와 정확히 같으면 오프라인이다")
        void offline_on_exact_threshold() {
            assertThat(probe.offlineDevices(jetsonOnly(NOW.minus(JETSON_THRESHOLD)), NOW))
                    .containsExactly(MonitoredDevice.JETSON);
        }

        @Test
        @DisplayName("last_seen_at 이 없는 어항은 Jetson 을 판정하지 않는다 — 없는 기기가 죽었다고 말하지 않는다")
        void not_judged_when_never_seen() {
            when(repository.findLastSensorReceivedAt(TANK))
                    .thenReturn(Optional.of(NOW));   // Pico 는 정상

            assertThat(probe.offlineDevices(new WatchTarget(TANK, true, null), NOW)).isEmpty();
        }

        @Test
        @DisplayName("Pico 임계(15분)가 아니라 자기 임계(5분)를 쓴다")
        void uses_own_threshold() {
            // 8분 전 — Pico 였다면 온라인이지만 Jetson 은 오프라인이다
            assertThat(probe.offlineDevices(jetsonOnly(NOW.minusMinutes(8)), NOW))
                    .containsExactly(MonitoredDevice.JETSON);
        }
    }

    @Nested
    @DisplayName("두 기기가 함께 죽은 경우")
    class BothOffline {

        @Test
        @DisplayName("둘 다 담기고 순서는 PICO → JETSON 으로 고정된다")
        void keeps_declaration_order() {
            when(repository.findLastSensorReceivedAt(TANK))
                    .thenReturn(Optional.of(NOW.minusHours(1)));

            Set<MonitoredDevice> offline =
                    probe.offlineDevices(new WatchTarget(TANK, true, NOW.minusHours(1)), NOW);

            // 순서가 흔들리면 같은 상황에서 "센서·카메라" 와 "카메라·센서" 가 번갈아 나가고,
            // 사용자에게는 서로 다른 사건으로 보인다.
            assertThat(offline).containsExactly(MonitoredDevice.PICO, MonitoredDevice.JETSON);
        }
    }

    @Nested
    @DisplayName("감시 대상 선정")
    class Targets {

        @Test
        @DisplayName("device 테이블의 Jetson 과 설정의 Pico 어항을 합친다")
        void merges_both_sources() {
            when(repository.findJetsonTargets())
                    .thenReturn(List.of(new WatchTarget(7L, false, NOW.minusMinutes(1))));
            probe = new DeviceLivenessProbe(repository, properties(List.of(1L)));

            List<WatchTarget> targets = probe.targets();

            assertThat(targets).hasSize(2);
            assertThat(targets).anySatisfy(t -> {
                assertThat(t.tankId()).isEqualTo(7L);
                assertThat(t.pico()).isFalse();
                assertThat(t.hasJetson()).isTrue();
            });
            assertThat(targets).anySatisfy(t -> {
                assertThat(t.tankId()).isEqualTo(1L);
                assertThat(t.pico()).isTrue();
                assertThat(t.hasJetson()).isFalse();
            });
        }

        @Test
        @DisplayName("같은 어항에 둘 다 있으면 대상이 하나로 합쳐지고 last_seen_at 이 보존된다")
        void merges_same_tank_without_losing_last_seen() {
            LocalDateTime lastSeen = NOW.minusMinutes(1);
            when(repository.findJetsonTargets())
                    .thenReturn(List.of(new WatchTarget(TANK, false, lastSeen)));

            List<WatchTarget> targets = probe.targets();

            assertThat(targets).singleElement().satisfies(t -> {
                assertThat(t.tankId()).isEqualTo(TANK);
                assertThat(t.pico()).isTrue();
                // 병합에서 이 값을 잃으면 Jetson 이 조용히 감시 대상에서 빠진다
                assertThat(t.jetsonLastSeenAt()).isEqualTo(lastSeen);
            });
        }

        @Test
        @DisplayName("설정에 Pico 어항이 없으면 Jetson 만 감시한다")
        void jetson_only_when_no_pico_configured() {
            when(repository.findJetsonTargets())
                    .thenReturn(List.of(new WatchTarget(TANK, false, NOW)));
            probe = new DeviceLivenessProbe(repository, properties(List.of()));

            assertThat(probe.targets()).singleElement()
                    .satisfies(t -> assertThat(t.pico()).isFalse());
        }
    }
}
