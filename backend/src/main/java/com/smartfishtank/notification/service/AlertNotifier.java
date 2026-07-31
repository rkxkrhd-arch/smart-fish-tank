package com.smartfishtank.notification.service;

import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.infra.FcmSender;
import com.smartfishtank.notification.repository.PushTokenRepository;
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
 *
 * <p>이 클래스는 <b>예외를 밖으로 내보내지 않는다.</b> 호출자는 경보를 저장하는 흐름이고,
 * 알림은 거기 딸린 부가 작업이다. 알림 실패가 경보 저장을 되돌리면 안 된다.
 */
@Slf4j
@Service
public class AlertNotifier {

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
     * @param tankId  대상 어항
     * @param alertId 경보 식별자. FE 가 탭했을 때 상세로 이동하는 데 쓴다 (없으면 null)
     * @param type    FE 와의 계약값 — 앱의 화면 분기 기준
     */
    public void notifyTankMembers(Long tankId, Long alertId, NotificationType type, String title, String body) {
        try {
            if (!deduplicator.shouldSend(tankId, type)) {
                return;
            }

            List<String> tokens = tokenRepository.findFcmTokensByTankId(tankId);
            if (tokens.isEmpty()) {
                log.debug("[FCM] 대상 토큰 없음 (tankId={})", tankId);
                return;
            }

            List<String> dead = sender.sendAll(tokens, title, body, payload(tankId, alertId, type));

            // 발송 결과로 알아낸 만료 토큰을 정리한다. 안 하면 죽은 토큰이 쌓여 실패율만 올라간다.
            tokenService.removeDeadTokens(dead);

            log.info("[FCM] 경보 알림 발송 (tankId={} type={} 대상={} 만료정리={})",
                    tankId, type, tokens.size(), dead.size());

        } catch (RuntimeException e) {
            // 여기서 막지 않으면 알림 실패가 경보 처리 트랜잭션을 되돌린다.
            log.error("[FCM] 경보 알림 발송 실패 (tankId={} type={})", tankId, type, e);
        }
    }

    /**
     * FE 와 약속한 data payload.
     *
     * <p>FCM 의 data 는 값이 전부 문자열이어야 한다 — 숫자를 그대로 넣으면 직렬화에서 걸린다.
     */
    private Map<String, String> payload(Long tankId, Long alertId, NotificationType type) {
        Map<String, String> data = new HashMap<>();
        data.put("type", type.name());
        data.put("tankId", String.valueOf(tankId));
        if (alertId != null) {
            data.put("alertId", String.valueOf(alertId));
        }
        return data;
    }
}
