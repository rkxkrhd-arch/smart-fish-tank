package com.smartfishtank.notification.service;

import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.infra.FcmSender;
import com.smartfishtank.notification.infra.SendResult;
import com.smartfishtank.notification.repository.PushTokenRepository;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 경보를 어항 구성원의 기기로 내보낸다. {@code -119} 의 본체.
 *
 * <p><b>Alert 엔티티에 의존하지 않는다.</b> 이상치 판단(Epic {@code -19})이 아직 없어
 * alert 도메인이 어떤 모습일지 확정되지 않았다. 원시 값만 받게 해두면 그쪽이 완성될 때
 * 호출 한 줄만 추가하면 되고, 지금 서로의 진행을 막지 않는다.
 * 두 영역의 경계는 {@code alert} 레코드다 — 그쪽이 만들고, 이쪽이 읽어서 보낸다.
 *
 * <p>이 클래스는 <b>예외를 밖으로 내보내지 않는다.</b> 호출자는 경보를 저장하는 흐름이고,
 * 알림은 거기 딸린 부가 작업이다. 알림 실패가 경보 저장을 되돌리면 안 된다.
 *
 * <h2>공통 payload 필드는 이 클래스가 보장한다</h2>
 *
 * {@code type} · {@code tankId} · {@code alertId} · {@code severity} · {@code sensorType} 는
 * 호출자가 아니라 <b>여기서</b> 채운다. 호출자에게 맡기면 키 이름을
 * 하나 잘못 쓴 순간 FE 의 분기가 조용히 실패하는데, 그건 발송 로그만 보고는 찾을 수 없다.
 * 센서별로 달라지는 필드({@code value} · {@code thresholdMin} · {@code grade} 등)만
 * {@link AlertNotification#extra()} 로 받는다.
 *
 * <p><b>{@code data.type} 은 {@link PushType} 이지 {@link NotificationType} 이 아니다.</b>
 * 변환은 {@link #payload} 한 곳에서만 한다.
 */
@Slf4j
@Service
public class AlertNotifier {

    /** {@code data.triggeredAt} 형식. UTC ISO-8601 로 고정하고 표시 변환은 FE 가 한다. */
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ISO_INSTANT;

    private final FcmSender sender;
    private final PushTokenRepository tokenRepository;
    private final PushTokenService tokenService;
    private final NotificationDeduplicator deduplicator;

    public AlertNotifier(FcmSender sender,
                         PushTokenRepository tokenRepository,
                         PushTokenService tokenService,
                         NotificationDeduplicator deduplicator) {
        this.sender = sender;
        this.tokenRepository = tokenRepository;
        this.tokenService = tokenService;
        this.deduplicator = deduplicator;
    }

    /**
     * 어항 구성원 전원에게 알림을 보낸다. 억제 창을 적용한다.
     *
     * <p>순서에 이유가 있다 — 억제 확인을 가장 먼저 해서, 플래핑 중이면 <b>DB 조회조차
     * 하지 않는다.</b> 5초 주기 센서가 만드는 부하가 여기 그대로 실린다.
     */
    public void notifyTankMembers(AlertNotification notification) {
        notifyTankMembers(notification, false);
    }

    /**
     * 억제 창을 건너뛸 수 있는 형태.
     *
     * <h2>왜 우회가 필요한가</h2>
     *
     * {@link NotificationDeduplicator} 의 키는 {@code (tankId, type, sensorType)} 이고
     * <b>{@code severity} 가 들어 있지 않다.</b> 그래서 그대로 두면 이렇게 된다.
     *
     * <pre>
     * 14:00  수온 26.5  WARNING   발송 → 수질 쿨타임 10분 시작
     * 14:05  수온 28.0  CRITICAL  억제됨 ❌   같은 키로 보여서 막힌다
     * </pre>
     *
     * <b>악화 전이가 억제된다.</b> 물고기가 죽을 수 있는 구간에서 알림이 막히는 결함이다.
     * 등급이 바뀐 것을 아는 쪽은 판정 엔진이므로, 우회 여부도 그쪽이 정한다.
     *
     * <p>키에 {@code severity} 를 넣는 방법은 쓰지 않는다 — {@code 위험 → 주의} 처럼
     * 등급이 <b>내려가는</b> 전이에서 옛 등급의 키가 아직 살아 있어 도로 막힌다.
     *
     * @param bypassCooldown {@code true} 면 억제 확인을 건너뛴다. <b>등급 전이가 확인된
     *                       경우에만 쓴다</b> — 무조건 켜면 억제 장치가 통째로 무의미해진다
     */
    public void notifyTankMembers(AlertNotification notification, boolean bypassCooldown) {
        send(notification, bypassCooldown, Audience.TANK_MEMBERS);
    }

    /**
     * <b>이 알림을 실제로 배달받은 사람</b>에게만 보낸다. {@code -253} 이 추가했다.
     *
     * <h2>🔴 왜 대상을 배달 행에서 뽑는가</h2>
     *
     * <b>배달된 사람 = 푸시 받는 사람이라 정의상 어긋날 수 없다.</b>
     * 설정 판단이 두 곳(배달 fan-out + {@code PushTokenRepository} 의 {@code CASE})이 되면
     * 매핑이 두 벌이 되고, 그 사이가 벌어지는 순간 <b>"푸시는 갔는데 목록에는 없는"</b>
     * 알림이 조용히 생긴다. 예외도 로그도 없이 사용자 신고로만 드러나는 종류다.
     *
     * <p>가입 전 알림이 새 구성원에게 가지 않는 것도 여기서 저절로 따라온다 —
     * 그 시점에 없던 사람에게는 배달 행이 만들어지지 않았다.
     *
     * <h2>🔴 배달이 커밋된 뒤에 불러야 한다</h2>
     *
     * 대상 조회가 이 클래스의 트랜잭션 밖이라, {@code AlertRecorder.record} 와 같은
     * 트랜잭션 안에서 부르면 <b>대상 0명</b>으로 조용히 끝난다. 호출자 둘 다
     * 기록이 끝난 뒤 발송한다(부작용의 순서 ① → ③).
     *
     * @param notification {@code alertId} 가 반드시 있어야 한다. 없으면 호출자 버그이므로
     *                     기존 경로로 떨어뜨리고 error 로그를 남긴다(fail-open)
     */
    public void notifyDelivered(AlertNotification notification) {
        notifyDelivered(notification, false);
    }

    /**
     * 억제 창을 건너뛸 수 있는 형태. 우회 판단의 근거는
     * {@link #notifyTankMembers(AlertNotification, boolean)} 에 적혀 있다.
     */
    public void notifyDelivered(AlertNotification notification, boolean bypassCooldown) {
        if (notification.alertId() == null) {
            // 배달 행을 찾을 열쇠가 없다. 여기서 삼키면 증상이 "아무 일도 안 일어남" 하나로
            // 줄어 원인을 찾을 수 없다 — 보내고 사실을 남긴다.
            log.error("[FCM] alertId 가 없어 배달 대상을 뽑을 수 없다 — 구성원 전원으로 보낸다 "
                    + "(tankId={} type={})", notification.tankId(), notification.type());
            send(notification, bypassCooldown, Audience.TANK_MEMBERS);
            return;
        }
        send(notification, bypassCooldown, Audience.DELIVERED);
    }

    /**
     * 발송 대상을 어디서 뽑는가.
     *
     * <pre>
     * TANK_MEMBERS  어항 구성원 + 설정 필터   alert 행이 없는 알림(지속·급여)
     * DELIVERED     alert_delivery 배달 행     alert 행이 있는 알림(전이·기기)
     * </pre>
     */
    private enum Audience {
        TANK_MEMBERS,
        DELIVERED
    }

    private void send(AlertNotification notification, boolean bypassCooldown, Audience audience) {
        Long tankId = notification.tankId();
        var type = notification.type();
        var sensorType = notification.sensorType();

        try {
            if (!bypassCooldown && !deduplicator.shouldSend(tankId, type, sensorType)) {
                return;
            }

            // 🔴 여기서 한 번 정해서 필터와 payload 가 같은 값을 쓴다.
            //    예전에는 payload() 안에서만 계산했는데, 필터에서 따로 계산하면 두 곳이
            //    어긋날 수 있다 — 그러면 "A 알림을 껐는데 B 로 걸러져서 나간다" 가 된다.
            PushType pushType = PushType.of(type, sensorType);

            List<String> tokens = findTargetTokens(tankId, notification.alertId(), pushType, audience);
            if (tokens.isEmpty()) {
                // 전원이 이 알림을 껐을 때도, 배달받은 사람이 아무도 토큰을 등록하지 않았을
                // 때도 여기로 온다. 둘 다 정상 경로다.
                log.debug("[FCM] 대상 토큰 없음 (tankId={} pushType={} 대상={})",
                        tankId, pushType, audience);
                return;
            }

            SendResult result = sender.sendAll(
                    tokens, notification.title(), notification.body(), payload(notification, pushType));

            // 발송 결과로 알아낸 만료 토큰을 정리한다. 안 하면 죽은 토큰이 쌓여 실패율만 올라간다.
            tokenService.removeDeadTokens(result.deadTokens());

            // 도달을 확인한 뒤에만 억제 창을 확정한다. 전부 실패했으면 30초 락만 남아
            // 다음 판정에서 다시 시도할 수 있다 — 상태 전이 알림은 1회뿐이라 이게 유일한 기회다.
            //
            // 우회로 들어온 경우에도 여기는 실행한다. 억제 창은 "최근에 보냈다" 는 사실의 기록이고,
            // 그걸 남겨야 우회하지 않는 다른 호출자(기기 오프라인 등)가 정확한 판단을 한다.
            if (result.anyDelivered()) {
                deduplicator.markDelivered(tankId, type, sensorType);
            }

            log.info("[FCM] 경보 알림 발송 (tankId={} type={} sensor={} 대상={}({}) 성공={} 실패={} 만료정리={})",
                    tankId, type, sensorType, tokens.size(), audience,
                    result.successCount(), result.failureCount(), result.deadTokens().size());

        } catch (RuntimeException e) {
            // 여기서 막지 않으면 알림 실패가 경보 처리 트랜잭션을 되돌린다.
            log.error("[FCM] 경보 알림 발송 실패 (tankId={} type={})", tankId, type, e);
        }
    }

    /**
     * 이 알림을 실제로 받을 기기 토큰. <b>사용자별 알림 설정을 여기서 건다</b>({@code -190}).
     *
     * <p>토글은 표시 필터가 아니라 발송 필터다 — FE 가 받아서 숨기면 이미 배너가 뜬 뒤다.
     * 그래서 대상을 고르는 이 자리가 거를 자리다.
     *
     * <pre>
     * 끌 수 있는 종류    설정을 건 쿼리          수온·염도·pH·암모니아·수위·급여·이상행동
     * 끌 수 없는 종류    기존 쿼리 그대로        SENSOR_FAULT · DEVICE_OFFLINE
     * 정할 수 없음       기존 쿼리 그대로        호출자 버그. payload() 가 error 로그를 남긴다
     * </pre>
     *
     * <p>{@code pushType} 이 {@code null} 일 때 막지 않는 이유는 <b>fail-open</b> 이다.
     * 이 상황은 이미 잘못된 상태이고, 거기서 알림까지 삼키면 증상이 "아무 일도 안 일어남"
     * 하나로 줄어 원인 추적이 더 어려워진다. 보내고 로그를 남기는 편이 낫다.
     *
     * <p>기기 문제를 설정과 무관하게 보내는 근거는 {@link PushType#userConfigurable()} 에 있다.
     * 예외 목록을 여기 적지 않는다 — enum 이 답을 들고 있어서 조건 한 줄로 끝난다.
     *
     * <h2>{@code DELIVERED} 는 설정을 다시 보지 않는다</h2>
     *
     * 배달 시점에 이미 봤기 때문이다({@code AlertDeliveryRepository}). 여기서 한 번 더 걸면
     * 판단이 두 곳이 되어 이 메서드가 막으려는 어긋남을 스스로 만든다.
     * {@code userConfigurable()} 분기도 배달 쪽이 같은 규칙으로 이미 끝냈다.
     */
    private List<String> findTargetTokens(Long tankId, Long alertId,
                                          PushType pushType, Audience audience) {
        if (audience == Audience.DELIVERED) {
            return tokenRepository.findFcmTokensByAlertId(alertId);
        }
        if (pushType == null || !pushType.userConfigurable()) {
            return tokenRepository.findFcmTokensByTankId(tankId);
        }
        return tokenRepository.findFcmTokensByTankIdAndPushType(tankId, pushType.name());
    }

    /**
     * FE 와 약속한 data payload.
     *
     * <p>FCM 의 data 는 값이 전부 문자열이어야 한다 — 숫자를 그대로 넣으면 직렬화에서 걸린다.
     * {@code null} 값도 넣을 수 없어 없는 필드는 <b>키 자체를 생략</b>한다.
     *
     * <h2>🔴 시각은 {@code triggeredAt}(서버) 하나다. {@code measuredAt}(기기)을 싣지 않는다</h2>
     *
     * Pico 가 <b>한국 시각을 재놓고 UTC 라벨을 붙여</b> 보낸다 — 2026-08-01 HW 담당자가 MQTT 에서
     * 직접 확인했고 우리 실측({@code clockSkewSeconds 32399})과 일치한다. 즉 기기가 신고한
     * 측정 시각은 +9시간 미래라 화면에 쓸 수 없다.
     *
     * <p>{@code V20260801_1} 마이그레이션 주석에 "measured_at 으로 시간 조건 조회를 하지 마라"고
     * 적어 놓고 payload 로는 아무 경고 없이 내보내는 것은 앞뒤가 맞지 않았다.
     *
     * <p>기기가 신고한 값 자체는 {@code alert.measured_at} 컬럼에 <b>그대로 저장한다.</b>
     * HW 가 시계를 고치면 그때 살아난다. 화면용 시각은 서버가 판정한 {@code triggeredAt} 이다.
     *
     * <p>키 이름을 {@code triggeredAt} 으로 맞춘 이유는 {@code -189} 목록 API 응답도 같은
     * 이름·같은 의미로 내려주기 때문이다. FE 가 한 개념을 두 이름으로 다루지 않게 한다.
     */
    private Map<String, String> payload(AlertNotification n, PushType pushType) {
        Map<String, String> data = new HashMap<>();

        data.put("tankId", String.valueOf(n.tankId()));

        // severity 는 FE 계약 목록에 없어 FE 가 읽지 않는다. 그래도 싣는 이유 —
        // 나중에 긴급도로 소리·진동을 나누고 싶을 때 정확히 그 축이고, alert.severity 는
        // NOT NULL 이라 어차피 저장된다. 읽지 않는 키가 하나 있는 것은 해가 없다.
        data.put("severity", n.severity().name());

        // 🔴 FE 축으로 변환해서 넣는다. NotificationType(사건명)을 그대로 내보내면 안 된다 —
        //    FE 는 이 자리에 센서명을 기대한다(아이콘·필터탭·상세진입 세 곳에 쓴다).
        //    값은 notifyTankMembers 가 계산해서 넘겨준다 — 발송 대상을 고를 때 쓴 것과
        //    반드시 같은 값이어야 해서 여기서 다시 계산하지 않는다.
        if (pushType != null) {
            data.put("type", pushType.name());
        } else {
            // 센서 경보인데 sensorType 이 없다 = 호출자 버그. 아무 값이나 고르면 FE 가
            // 엉뚱한 화면으로 보내고, 그건 발송 로그만 봐서는 찾을 수 없다. 키를 비운다.
            log.error("[FCM] data.type 을 정할 수 없다 — sensorType 이 비었다 (tankId={} type={})",
                    n.tankId(), n.type());
        }

        if (n.alertId() != null) {
            data.put("alertId", String.valueOf(n.alertId()));
        }
        // 계약상 type 과 겹치지만 남긴다. 무해하고 진단에 쓸모가 있다 —
        // FRESHWATER_LEVEL 이 WATER_LEVEL 로 접힌 뒤에도 원래 센서가 무엇이었는지 알 수 있다.
        if (n.sensorType() != null) {
            data.put("sensorType", n.sensorType().name());
        }

        // 호출자가 안 채웠으면 지금으로 메운다. 이 키는 FE 가 목록 정렬·표시에 쓰므로
        // "가끔 없는 키" 가 되면 안 된다 — 없는 쪽을 FE 가 또 분기해야 한다.
        Instant triggeredAt = n.triggeredAt() == null ? Instant.now() : n.triggeredAt();
        data.put("triggeredAt", TIMESTAMP.format(triggeredAt));

        // 센서별 선택 필드. 공통 필드를 덮어쓰지 못하게 먼저 넣지 않고 나중에 채운다 —
        // putIfAbsent 라 extra 에 "type" 이 들어 있어도 FE 계약이 흔들리지 않는다.
        if (n.extra() != null) {
            n.extra().forEach((k, v) -> {
                if (v != null) {
                    data.putIfAbsent(k, v);
                }
            });
        }

        return data;
    }
}
