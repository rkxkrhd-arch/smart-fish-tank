package com.smartfishtank.device.service;

import com.smartfishtank.device.DeviceWatchdogProperties;
import com.smartfishtank.device.domain.MonitoredDevice;
import com.smartfishtank.device.domain.WatchTarget;
import com.smartfishtank.device.repository.DeviceLivenessRepository;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 누구를 감시할지 정하고, 각 기기가 살아 있는지 판정한다. <b>여기까지가 사실 판단이다</b> —
 * 알림을 보낼지 말지는 {@code DeviceWatchdogScheduler} 의 상태 기계가 정한다.
 *
 * <p>기준 시각을 인자로 받는다({@code now}). 필드에 {@code Clock} 을 두지 않은 이유는
 * 테스트에서 시각을 직접 넘기는 편이 읽기 쉽고, 한 틱 안의 모든 판정이 <b>같은 시각</b>을
 * 쓰는 것이 보장되기 때문이다. 판정 중에 시각이 넘어가면 같은 틱에서 어떤 기기는
 * 14분 59초, 어떤 기기는 15분 00초가 되어 재현이 안 되는 경계 사건이 생긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeviceLivenessProbe {

    private final DeviceLivenessRepository repository;
    private final DeviceWatchdogProperties properties;

    /**
     * 감시 대상 어항 목록. 두 출처의 <b>합집합</b>이다.
     *
     * <pre>
     * JETSON  device 테이블 (ACTIVE · last_seen_at 있음)
     * PICO    설정 watchdog.pico.tanks
     * </pre>
     *
     * <p>한쪽에만 있는 어항은 그 기기 하나만 판정한다. 예를 들어 tank 1 은 둘 다 있고,
     * 나중에 Pico 만 붙은 어항이 생기면 그 어항은 {@code jetsonLastSeenAt} 이 {@code null} 이라
     * Jetson 을 판정하지 않는다 — <b>없는 기기가 죽었다고 말하지 않는다.</b>
     */
    public List<WatchTarget> targets() {
        // 어항 하나에 대상이 두 번 만들어지지 않게 tankId 로 합친다.
        // LinkedHashMap 이라 Jetson 조회 순서가 유지된다 — 로그를 볼 때 순서가 흔들리지 않는다.
        Map<Long, WatchTarget> merged = new LinkedHashMap<>();

        for (WatchTarget jetson : repository.findJetsonTargets()) {
            merged.put(jetson.tankId(), jetson);
        }

        for (Long tankId : properties.pico().tanks()) {
            if (tankId == null) {
                continue;
            }
            merged.merge(tankId,
                    new WatchTarget(tankId, true, null),
                    // 이미 Jetson 으로 들어와 있으면 last_seen_at 을 잃지 않게 pico 플래그만 켠다
                    (existing, incoming) -> new WatchTarget(
                            existing.tankId(), true, existing.jetsonLastSeenAt()));
        }

        return new ArrayList<>(merged.values());
    }

    /**
     * 이 어항에서 지금 오프라인인 기기들.
     *
     * @return 비어 있으면 전부 정상. {@link EnumSet} 이라 순회 순서가 enum 선언 순서
     *         ({@code PICO} → {@code JETSON})로 고정된다 — 문구가 실행마다 뒤바뀌지 않는다
     */
    public Set<MonitoredDevice> offlineDevices(WatchTarget target, LocalDateTime now) {
        Set<MonitoredDevice> offline = EnumSet.noneOf(MonitoredDevice.class);

        if (target.pico()) {
            Optional<LocalDateTime> lastReceived = repository.findLastSensorReceivedAt(target.tankId());
            if (isOffline(lastReceived.orElse(null), now, properties.pico().threshold())) {
                offline.add(MonitoredDevice.PICO);
            }
        }

        if (target.hasJetson()
                && isOffline(target.jetsonLastSeenAt(), now, properties.jetson().threshold())) {
            offline.add(MonitoredDevice.JETSON);
        }

        return offline;
    }

    /**
     * 나이가 임계 이상인가.
     *
     * <p>{@code lastSeen} 이 {@code null} 이면 오프라인이다. 대상 선정에서 "원래 없는 기기" 는
     * 이미 걸러졌으므로({@link WatchTarget}), 여기까지 온 {@code null} 은 <b>있어야 할 값이
     * 없다</b>는 뜻이다. 이번 27시간 사건도 27일 사건도 똑같이 잡힌다 —
     * 조회에 기간 상한을 두지 않아 오래된 값도 그대로 나이로 환산된다.
     *
     * <p>🔴 <b>미래 시각은 오프라인이 아니다.</b> {@link Duration#between} 이 음수를 돌려주고
     * 음수는 어떤 양수 임계보다 작으므로 자연히 "온라인" 이 된다. 의도한 동작이다 —
     * 시계가 앞선 기기는 <b>방금 신호를 보낸 것</b>이지 죽은 것이 아니다.
     * (Pico 의 {@code measured_at} 이 +9시간이라 그 컬럼을 썼다면 이 성질 때문에 영원히
     * 온라인으로 나왔을 것이다. 우리는 서버가 찍는 {@code received_at} 을 쓰므로 해당이 없고,
     * Jetson 시계가 미래로 밀리는 경우에만 이 경로가 의미를 갖는다.)
     */
    private boolean isOffline(LocalDateTime lastSeen, LocalDateTime now, Duration threshold) {
        if (lastSeen == null) {
            return true;
        }
        return Duration.between(lastSeen, now).compareTo(threshold) >= 0;
    }
}
