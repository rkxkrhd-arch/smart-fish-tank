package com.smartfishtank.notification.service;

import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.infra.FcmSender;
import com.smartfishtank.notification.infra.SendResult;
import com.smartfishtank.notification.repository.PushTokenRepository;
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
 * {@code type} · {@code tankId} · {@code alertId} · {@code severity} · {@code sensorType} ·
 * {@code measuredAt} 는 호출자가 아니라 <b>여기서</b> 채운다. 호출자에게 맡기면 키 이름을
 * 하나 잘못 쓴 순간 FE 의 분기가 조용히 실패하는데, 그건 발송 로그만 보고는 찾을 수 없다.
 * 센서별로 달라지는 필드({@code value} · {@code thresholdMin} · {@code grade} 등)만
 * {@link AlertNotification#extra()} 로 받는다.
 */
@Slf4j
@Service
public class AlertNotifier {

    /** {@code data.measuredAt} 형식. UTC ISO-8601 로 고정하고 표시 변환은 FE 가 한다. */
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
     * 어항 구성원 전원에게 알림을 보낸다.
     *
     * <p>순서에 이유가 있다 — 억제 확인을 가장 먼저 해서, 플래핑 중이면 <b>DB 조회조차
     * 하지 않는다.</b> 5초 주기 센서가 만드는 부하가 여기 그대로 실린다.
     */
    public void notifyTankMembers(AlertNotification notification) {
        Long tankId = notification.tankId();
        var type = notification.type();
        var sensorType = notification.sensorType();

        try {
            if (!deduplicator.shouldSend(tankId, type, sensorType)) {
                return;
            }

            List<String> tokens = tokenRepository.findFcmTokensByTankId(tankId);
            if (tokens.isEmpty()) {
                log.debug("[FCM] 대상 토큰 없음 (tankId={})", tankId);
                return;
            }

            SendResult result = sender.sendAll(
                    tokens, notification.title(), notification.body(), payload(notification));

            // 발송 결과로 알아낸 만료 토큰을 정리한다. 안 하면 죽은 토큰이 쌓여 실패율만 올라간다.
            tokenService.removeDeadTokens(result.deadTokens());

            // 도달을 확인한 뒤에만 억제 창을 확정한다. 전부 실패했으면 30초 락만 남아
            // 다음 판정에서 다시 시도할 수 있다 — 상태 전이 알림은 1회뿐이라 이게 유일한 기회다.
            if (result.anyDelivered()) {
                deduplicator.markDelivered(tankId, type, sensorType);
            }

            log.info("[FCM] 경보 알림 발송 (tankId={} type={} sensor={} 대상={} 성공={} 실패={} 만료정리={})",
                    tankId, type, sensorType, tokens.size(),
                    result.successCount(), result.failureCount(), result.deadTokens().size());

        } catch (RuntimeException e) {
            // 여기서 막지 않으면 알림 실패가 경보 처리 트랜잭션을 되돌린다.
            log.error("[FCM] 경보 알림 발송 실패 (tankId={} type={})", tankId, type, e);
        }
    }

    /**
     * FE 와 약속한 data payload.
     *
     * <p>FCM 의 data 는 값이 전부 문자열이어야 한다 — 숫자를 그대로 넣으면 직렬화에서 걸린다.
     * {@code null} 값도 넣을 수 없어 없는 필드는 <b>키 자체를 생략</b>한다.
     */
    private Map<String, String> payload(AlertNotification n) {
        Map<String, String> data = new HashMap<>();

        data.put("type", n.type().name());
        data.put("tankId", String.valueOf(n.tankId()));
        data.put("severity", n.severity().name());

        if (n.alertId() != null) {
            data.put("alertId", String.valueOf(n.alertId()));
        }
        if (n.sensorType() != null) {
            data.put("sensorType", n.sensorType().name());
        }
        if (n.measuredAt() != null) {
            data.put("measuredAt", TIMESTAMP.format(n.measuredAt()));
        }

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
