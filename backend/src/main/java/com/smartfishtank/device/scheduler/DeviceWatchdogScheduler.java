package com.smartfishtank.device.scheduler;

import com.smartfishtank.device.DeviceWatchdogProperties;
import com.smartfishtank.device.domain.MonitoredDevice;
import com.smartfishtank.device.domain.OfflineState;
import com.smartfishtank.device.domain.WatchTarget;
import com.smartfishtank.device.service.DeviceLivenessProbe;
import com.smartfishtank.device.service.DeviceOfflineAlerts;
import com.smartfishtank.device.service.OfflineStateStore;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 기기 생존을 주기적으로 확인해 {@code DEVICE_OFFLINE} 알림을 내보낸다.
 *
 * <h2>왜 폴링인가 — 하드웨어가 죽었다고 알려주지 않는다</h2>
 *
 * 계약에 Pico 의 LWT 토픽({@code status/connection})이 있지만 <b>구독 배선이 없고</b>
 * ({@code MqttClientManager.connectComplete}), HW 쪽도 LWT 배선만 들어왔을 뿐
 * {@code will_topic} 을 설정하지 않았다(2026-08-02 {@code hw-fix/-217} 확인).
 * Jetson 의 heartbeat 는 끊기면 <b>메시지가 그냥 안 온다</b> — OFFLINE 통보가 없다.
 * <b>안 오는 것은 세는 수밖에 없다.</b>
 *
 * <h2>상태 기계 — 사건당 알림 1회, 행 최대 2개</h2>
 *
 * <pre>
 * ∅ → ∅                  아무것도 하지 않는다
 * ∅ → 비어있지 않음        ① alert INSERT + 발송  ② 상태 저장
 * 비어있지 않음 → 비어있지 않음  TTL 만 연장 (집합이 커져도 새 사건으로 치지 않는다)
 * 비어있지 않음 → ∅        복구 알림 + 상태 삭제
 * </pre>
 *
 * <p><b>상태를 기억하지 않으면 60초마다 {@code alert} 행이 하나씩 쌓인다</b>(하루 1,440행).
 * 억제 창은 푸시만 막고 행 생성은 막지 못한다. 그래서 상태 기계가 본체이고 억제 창은
 * 2차 방어선이다 — 그 역할 분담 때문에 발송에서 쿨타임을 우회하지 않는다.
 *
 * <p>집합이 커지는 전이({@code {PICO} → {PICO, JETSON}})를 새 사건으로 치지 않는 것은
 * 의도된 단순화다. 그렇게 하면 두 집합 사이의 떨림이 그대로 행 증식이 된다.
 * 대가는 "Pico 가 이미 끊긴 상태에서 Jetson 이 추가로 죽으면 문구가 갱신되지 않는다" 이고,
 * 사용자가 할 행동(기기를 살펴본다)이 같아서 감수할 만하다.
 *
 * <h2>⚠️ 인스턴스 1대 전제</h2>
 *
 * 2대로 늘리면 같은 알림이 2배로 나간다. {@code SchedulingConfig} 주석 참고.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeviceWatchdogScheduler {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ISO_INSTANT;

    private final DeviceLivenessProbe probe;
    private final OfflineStateStore stateStore;
    private final DeviceOfflineAlerts alerts;
    private final DeviceWatchdogProperties properties;

    /**
     * 점검 한 바퀴.
     *
     * <p><b>{@code fixedDelay} 다.</b> {@code fixedRate} 로 두면 한 틱이 늦어졌을 때 밀린 실행을
     * 몰아서 돌린다 — 조회가 느려진 상황에서 부하를 더 얹는 정확히 반대 동작이다.
     *
     * <p><b>{@code warmup} 기본 2분.</b> 부팅 직후에는 MQTT 연결·구독이 아직이라 어떤 기기도
     * 신호를 보내지 못했다. 그 상태로 판정하면 배포할 때마다 오탐이 나간다.
     *
     * <p>주기 60초는 임계(Pico 15분) 대비 감지 지연이 최대 1분(6.7%)이고 하루 1,440회의
     * 가벼운 조회다. 값을 {@link DeviceWatchdogProperties} 가 아니라 문자열 플레이스홀더로
     * 두는 이유는 애너테이션 인자가 컴파일 상수여야 하기 때문이다.
     */
    @Scheduled(fixedDelayString = "${watchdog.interval:60s}",
            initialDelayString = "${watchdog.warmup:2m}")
    public void check() {
        if (!properties.enabled()) {
            return;
        }

        Instant now = Instant.now();
        // 한 틱의 모든 판정이 같은 시각을 쓴다. 판정 중에 시각이 넘어가면 같은 틱에서
        // 어떤 기기는 14분 59초, 어떤 기기는 15분 00초가 되어 재현이 안 되는 경계 사건이 생긴다.
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        for (WatchTarget target : probe.targets()) {
            // 어항 하나가 터져도 나머지는 판정해야 한다.
            // 1번 어항의 Redis 오류가 7번 어항의 경보를 삼키면 안 된다.
            try {
                checkOne(target, now, nowUtc);
            } catch (RuntimeException e) {
                log.warn("[watchdog] 어항 판정 실패 — 이번 틱만 건너뛴다 (tankId={})",
                        target.tankId(), e);
            }
        }
    }

    /**
     * 어항 하나의 상태 전이.
     *
     * <p>{@code package-private} 이다. 스케줄러 배선 없이 전이표를 그대로 검증하기 위해서다 —
     * {@code @Scheduled} 를 테스트에서 기다리게 만들면 느리고 불안정해진다.
     */
    void checkOne(WatchTarget target, Instant now, LocalDateTime nowUtc) {
        long tankId = target.tankId();
        Set<MonitoredDevice> offline = probe.offlineDevices(target, nowUtc);

        // 🔴 읽기 실패는 던진다(OfflineStateStore 참고). 여기서 잡지 않고 위로 올려
        //    이 어항의 이번 틱을 통째로 버린다. 못 읽은 것을 "없음" 으로 다루면
        //    매 틱이 "방금 끊겼다" 로 보여 1분마다 행이 쌓인다.
        Optional<OfflineState> previous = stateStore.read(tankId);

        if (offline.isEmpty()) {
            previous.ifPresent(state -> recovered(tankId, state, now));
            return;
        }

        if (previous.isPresent()) {
            stateStore.touch(tankId);   // 이어지는 중. 새 사건이 아니다
            return;
        }

        // ∅ → 비어있지 않음. 알림이 먼저, 상태가 나중이다 —
        // 저장할 값에 alertId 가 들어가야 해서 순서가 그렇게 된다.
        // alerts.offline() 이 던지면 상태를 쓰지 않으므로 다음 틱이 다시 시도한다.
        Long alertId = alerts.offline(tankId, offline, now);
        stateStore.write(tankId, new OfflineState(offline, TIMESTAMP.format(now), alertId));
    }

    /**
     * 복구 처리.
     *
     * <p>알리는 대상은 <b>직전에 오프라인이던 기기들</b>이다. 지금 오프라인인 것은 없으므로
     * 상태에 남아 있는 집합이 유일한 답이다("센서 모듈이 다시 연결되었습니다").
     *
     * <p>{@code watchdog.recovery=false} 면 알리지 않지만 <b>상태는 반드시 지운다.</b>
     * 안 지우면 다음 outage 가 "이어지는 중" 으로 읽혀 끊김 알림이 영영 안 나간다.
     */
    private void recovered(long tankId, OfflineState state, Instant now) {
        if (properties.recovery()) {
            alerts.online(tankId, state.offline(), now);
        } else {
            log.info("[watchdog] 기기 복구 — 알림은 끔(watchdog.recovery=false) (tankId={} 기기={})",
                    tankId, state.offline());
        }
        stateStore.clear(tankId);
    }
}
