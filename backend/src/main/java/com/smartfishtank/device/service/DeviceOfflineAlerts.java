package com.smartfishtank.device.service;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.service.AlertRecorder;
import com.smartfishtank.device.domain.MonitoredDevice;
import com.smartfishtank.notification.dto.AlertMessage;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.service.AlertNotifier;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 기기 연결 사건 하나를 기록하고 내보낸다. {@code alert} 행 생성과 발송이 여기 모여 있다.
 *
 * <h2>부작용의 순서 — {@code AlertPipeline} 과 같다</h2>
 *
 * <pre>
 * ① alert INSERT   기록이 먼저다. 이게 남으면 -189 목록에서 사라지지 않는다
 *   + 배달         alert_delivery fan-out. ① 과 <b>한 트랜잭션</b>이다(AlertRecorder)
 * ② 발송           최선 노력. AlertNotifier 가 자기 예외를 삼킨다.
 *                  대상은 ①이 만든 배달 행에서 뽑는다
 * </pre>
 *
 * 상태 저장(③)은 호출자({@code DeviceWatchdogScheduler})가 한다 — 저장할 값에
 * 여기서 만든 {@code alertId} 가 들어가야 해서 순서가 그렇게 된다.
 *
 * <p>①이 실패하면 발송도 하지 않는다. 행 없이 보내면 사용자가 푸시를 눌러도 상세로 갈 수 없고,
 * 무엇보다 <b>호출자가 "알림을 보냈다" 는 상태를 저장하게 되어 다시는 시도하지 않는다.</b>
 * 예외를 그대로 올려 그 어항의 이번 틱을 통째로 버리는 편이 낫다 — 오프라인은 지속되는
 * 조건이라 다음 틱이 다시 잡는다.
 *
 * <h2>🔴 {@code @Transactional} 을 붙이지 마라</h2>
 *
 * {@code AlertPipeline} 이 같은 규칙을 실측 사고와 함께 적어 뒀다. 호출자가 다르긴 하지만
 * (여기는 스케줄러 스레드라 Paho 함정이 없다) 이유가 하나 더 있다 —
 * 바깥 트랜잭션을 열면 {@code alertRepository.save()} 의 커밋이 발송 <b>뒤로</b> 밀린다.
 * 그러면 푸시가 먼저 나가고 행은 나중에 생기는 순간이 존재하게 되어, 사용자가 그 찰나에
 * 알림을 누르면 {@code -189} 상세가 404 를 준다. {@code save()} 자체 트랜잭션으로 충분하다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceOfflineAlerts {

    private final AlertRecorder alertRecorder;
    private final AlertNotifier notifier;

    /**
     * 끊김 사건. {@code ∅ → 비어있지 않음} 전이에서만 불린다.
     *
     * @return 만든 {@code alert} 행의 id. 복구 알림이 같은 사건임을 가리키는 데 쓴다
     */
    public Long offline(long tankId, Set<MonitoredDevice> devices, Instant now) {
        return record(tankId, devices, now,
                NotificationType.DEVICE_OFFLINE,
                // WARNING 이다. CRITICAL 이 아닌 이유 — 물고기가 지금 죽고 있는 상태는 아니다.
                // INFO 도 아니다 — 센서 모듈이 죽으면 수질 감시 전체가 함께 죽는다.
                Severity.WARNING,
                Stage.CAUTION,
                DeviceOfflineMessages.offline(devices));
    }

    /**
     * 복구 사건. <b>끊김 알림이 실제로 나간 사건에만</b> 불린다 — 그래서 "무슨 소리지" 가 되지 않는다.
     *
     * <p>{@code stage=NORMAL} 이 FE 와의 회복 신호다({@code PushType} javadoc).
     * {@code -189} 목록도 이 값을 보고 제목을 "기기 연결이 복구되었습니다" 로 바꾼다.
     */
    public Long online(long tankId, Set<MonitoredDevice> devices, Instant now) {
        return record(tankId, devices, now,
                NotificationType.DEVICE_ONLINE,
                Severity.INFO,
                Stage.NORMAL,
                DeviceOfflineMessages.recovered(devices));
    }

    private Long record(long tankId, Set<MonitoredDevice> devices, Instant now,
                        NotificationType type, Severity severity, Stage stage,
                        AlertMessage message) {

        // 🔴 밀리초로 자른다. alert.triggered_at 이 DATETIME(3) 이라 DB 는 밀리초까지만 담는데,
        //    자르지 않으면 payload 에는 나노초가 그대로 나가 두 값이 어긋난다(MySQL 이 반올림까지 한다).
        //    -189 목록 API 가 같은 이름·같은 의미로 이 값을 내려주므로, FE 가 푸시와 목록을
        //    맞춰 볼 때 같은 문자열이어야 한다. AlertPipeline 이 같은 이유로 같은 처리를 한다.
        Instant triggeredAt = now.truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime triggeredAtUtc = LocalDateTime.ofInstant(triggeredAt, ZoneOffset.UTC);

        // ① 기록 + 배달. 실패하면 던진다 — 위 클래스 주석 참고.
        //
        // 🔴 PushType.DEVICE_OFFLINE 은 userConfigurable() 이 false 라 설정 조인 없이
        //    구성원 전원에게 배달된다(AlertRecorder 가 분기한다). 여기에 설정을 걸면
        //    CASE 가 NULL 로 떨어져 아무에게도 안 가는데, 그건 "기기 문제는 끌 수 없다" 는
        //    결정과 정반대다(PushType.userConfigurable javadoc).
        //    복구(DEVICE_ONLINE)도 PushType.of 가 DEVICE_OFFLINE 으로 접는다 — FE 축은
        //    "어느 대상에 대한 것인가" 이고 대상은 둘 다 기기다.
        Alert saved = alertRecorder.record(
                Alert.device(tankId, severity, stage, message.body(), triggeredAtUtc),
                PushType.of(type, null));

        // ② 발송. 쿨타임을 우회하지 않는다.
        //    상태 기계가 이미 사건당 1회를 보장하므로 억제 창은 2차 방어선이다 —
        //    Redis 상태가 날아갔을 때 알림이 폭주하지 않게 막아주는 것이 그 역할이고,
        //    여기서 우회하면 그 방어선이 통째로 무의미해진다.
        //    🔴 대상을 배달 행에서 뽑는다. ① 이 커밋된 뒤라 배달 행이 보인다 —
        //    같은 트랜잭션 안에서 부르면 0명이 된다(AlertRecorder javadoc).
        notifier.notifyDelivered(AlertNotification.builder()
                .tankId(tankId)
                .alertId(saved.getAlertId())
                .type(type)
                // 🔴 null 이다. 특정 센서의 문제가 아니라 기기 전체의 문제다.
                //    PushType.of 가 sensorType 이 있으면 그쪽을 우선하므로, 아무 값이나 넣으면
                //    FE 가 수온 화면으로 보낸다.
                .sensorType(null)
                .severity(severity)
                .triggeredAt(triggeredAt)
                .title(message.title())
                .body(message.body())
                .extra(java.util.Map.of("stage", stage.name()))
                .build());

        log.info("[watchdog] 기기 알림 발송 (tankId={} type={} 기기={} alertId={})",
                tankId, type, devices, saved.getAlertId());

        return saved.getAlertId();
    }
}
