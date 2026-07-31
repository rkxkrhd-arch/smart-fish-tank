package com.smartfishtank.notification.service;

import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.infra.FcmProperties;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 같은 어항의 같은 종류 알림을 짧은 시간 안에 반복 발송하지 않도록 막는다.
 *
 * <p>기기 연결이 불안정하면 {@code OFFLINE → ONLINE} 이 몇 초 간격으로 반복된다(플래핑).
 * 그대로 내보내면 사용자는 1분에 수십 개의 알림을 받는다. 그 시점에 사용자가 하는 행동은
 * 대개 알림 끄기이고, 그러면 정작 중요한 수질 경보도 못 받게 된다.
 *
 * <p>인메모리 Map 이 아니라 Redis 를 쓰는 이유: 서버를 재시작하면 억제 상태가 날아가고,
 * 인스턴스를 늘리면 인스턴스마다 따로 세어 결국 N배로 나간다.
 */
@Slf4j
@Component
public class NotificationDeduplicator {

    private static final String KEY_PREFIX = "fcm:dedup:";

    private final StringRedisTemplate redis;
    private final Duration window;

    public NotificationDeduplicator(StringRedisTemplate redis, FcmProperties properties) {
        this.redis = redis;
        this.window = Duration.ofMinutes(properties.dedupWindowMinutes());
    }

    /**
     * 지금 보내도 되는지 묻는다. 통과시키면 창(window) 동안 같은 조합을 다시 통과시키지 않는다.
     *
     * <p>Redis 가 죽으면 <b>통과시킨다</b>(fail-open). 억제는 편의 기능이고 경보 전달이 본질이라,
     * 억제 장치 고장으로 경보를 잃는 쪽이 중복 알림보다 나쁘다고 판단했다.
     *
     * @return 발송해도 되면 true, 최근에 이미 보냈으면 false
     */
    public boolean shouldSend(Long tankId, NotificationType type) {
        String key = KEY_PREFIX + tankId + ":" + type.name();
        try {
            // SET key value NX EX <window> — 원자적이라 동시 요청에서도 하나만 통과한다.
            Boolean first = redis.opsForValue().setIfAbsent(key, "1", window);
            if (Boolean.FALSE.equals(first)) {
                log.debug("[FCM] 중복 억제: tankId={} type={}", tankId, type);
                return false;
            }
            return true;
        } catch (RuntimeException e) {
            log.warn("[FCM] 중복 억제 확인 실패 — 발송은 진행한다 (tankId={} type={})", tankId, type, e);
            return true;
        }
    }
}
