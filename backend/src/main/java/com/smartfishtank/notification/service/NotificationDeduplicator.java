package com.smartfishtank.notification.service;

import com.smartfishtank.notification.entity.DedupProfile;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.infra.FcmProperties;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 같은 어항의 같은 알림을 짧은 시간 안에 반복 발송하지 않도록 막는다.
 *
 * <p>기기 연결이 불안정하면 {@code OFFLINE → ONLINE} 이 몇 초 간격으로 반복된다(플래핑).
 * 그대로 내보내면 사용자는 1분에 수십 개의 알림을 받는다. 그 시점에 사용자가 하는 행동은
 * 대개 알림 끄기이고, 그러면 정작 중요한 수질 경보도 못 받게 된다.
 *
 * <p>인메모리 Map 이 아니라 Redis 를 쓰는 이유: 서버를 재시작하면 억제 상태가 날아가고,
 * 인스턴스를 늘리면 인스턴스마다 따로 세어 결국 N배로 나간다.
 *
 * <h2>키에 sensorType 이 들어가는 이유</h2>
 *
 * 예전 키는 {@code (tankId, type)} 이었다. 그러면 수온과 pH 가 <b>동시에</b> 이상일 때
 * 둘 다 {@code SENSOR_ABNORMAL} 이라서 <b>먼저 온 하나가 다른 하나를 막는다.</b>
 * 사용자는 수온 경보만 받고 pH 는 조용히 사라진다 — 억제가 아니라 유실이다.
 * 센서를 키에 넣어 센서별로 독립 억제한다.
 *
 * <h2>억제 창은 알림 종류마다 다르다</h2>
 *
 * 단일 창으로는 어느 값을 골라도 한쪽이 망가진다. 실측된 Pico 의 끊김 사이클이
 * 11~12분이라 <b>10분 창은 거의 매 사이클을 통과한다</b>(하루 130건). 그렇다고 60분으로
 * 통일하면 암모니아 {@code TOXIC} 경보가 한 시간에 한 번밖에 못 나간다.
 * 그래서 {@link DedupProfile} 로 규모를 나누고 분 값은 설정에서 읽는다.
 *
 * <pre>
 * SENSOR       기본 3분    수질·환경 센서값 경보   ← 발표 시연용. 발표 후 올린다
 * CONNECTIVITY 기본 60분   기기·센서 연결 문제 (플래핑이 심하다)
 * EVENT        기본 10분   급여 등 단발 사건
 * </pre>
 *
 * <p>{@code SENSOR} 창은 단순한 중복 억제가 아니라 <b>지속 알림의 주기</b>다 —
 * 등급이 유지되는 동안 이 주기마다 한 번씩 다시 알린다. 그래서 시연에서는 짧아야 하고
 * 운영에서는 다시 올려야 한다. {@code DedupProfile.SENSOR} 에 근거를 적어 뒀다.
 *
 * <h2>2단 억제 — 짧은 락으로 잡고, 도달을 확인한 뒤 늘린다</h2>
 *
 * <pre>
 * shouldSend()    → 30초 락만 걸고 통과      (동시 요청 차단이 목적)
 * markDelivered() → 전체 창으로 TTL 연장      (진짜 억제는 여기서)
 * </pre>
 *
 * <p>발송 <b>전에</b> 전체 창을 걸면 안 된다. 알림은 상태 전이당 1회만 나가고 이상이
 * 유지되는 동안에는 다시 보내지 않으므로, 그 1회가 네트워크 순단으로 실패하면
 * <b>재시도 기회가 아예 없다.</b> 암모니아 {@code TOXIC} 경보가 10분간 억제된 채
 * 영구히 사라질 수 있다.
 *
 * <p>그렇다고 발송 <b>후에만</b> 걸면 동시 요청이 창을 함께 빠져나가 중복이 나간다.
 * 30초 락은 그 사이를 메운다 — 동시성은 락이 막고, 실패는 30초 뒤 자연히 재시도 가능해진다.
 */
@Slf4j
@Component
public class NotificationDeduplicator {

    private static final String KEY_PREFIX = "fcm:dedup:";

    /** 센서와 무관한 알림의 키 자리표. 비워두면 {@code "7::"} 처럼 구분자가 붙어 읽기 어렵다. */
    private static final String NO_SENSOR = "-";

    /**
     * 발송이 끝나기를 기다리는 락의 길이.
     *
     * <p>발송 한 번보다 넉넉히 길고(청크 여러 번 + 재시도), 실패 후 재시도를 오래 막지 않을
     * 만큼 짧아야 한다. 30초면 5초 주기 센서에서 다음 판정 몇 번 안에 다시 열린다.
     */
    private static final Duration SEND_LOCK = Duration.ofSeconds(30);

    private final StringRedisTemplate redis;

    /**
     * 프로파일별 억제 창. {@link EnumMap} 이라 조회가 배열 인덱싱이고,
     * <b>부팅 시 모든 프로파일이 채워졌는지 검증</b>할 수 있다.
     */
    private final Map<DedupProfile, Duration> windows;

    public NotificationDeduplicator(StringRedisTemplate redis, FcmProperties properties) {
        this.redis = redis;

        FcmProperties.Dedup dedup = properties.dedup();
        this.windows = new EnumMap<>(DedupProfile.class);
        windows.put(DedupProfile.SENSOR, Duration.ofMinutes(dedup.sensorWindowMinutes()));
        windows.put(DedupProfile.CONNECTIVITY, Duration.ofMinutes(dedup.connectivityWindowMinutes()));
        windows.put(DedupProfile.EVENT, Duration.ofMinutes(dedup.eventWindowMinutes()));

        // 프로파일을 새로 만들고 여기 등록을 잊으면 windowFor() 가 null 을 돌려주고,
        // 그 알림은 TTL 없이 억제되어 다시는 나가지 않는다. 부팅 시점에 잡는다.
        for (DedupProfile profile : DedupProfile.values()) {
            if (windows.get(profile) == null) {
                throw new IllegalStateException("[FCM] 억제 창이 설정되지 않은 프로파일: " + profile);
            }
        }
    }

    /**
     * 지금 보내도 되는지 묻는다. 통과시키면 {@link #SEND_LOCK} 동안 같은 조합을 막는다.
     *
     * <p>통과 뒤 <b>도달을 확인했으면 반드시 {@link #markDelivered} 를 불러야 한다.</b>
     * 안 부르면 락이 30초 뒤 풀려 같은 알림이 다시 나갈 수 있다.
     *
     * <p>Redis 가 죽으면 <b>통과시킨다</b>(fail-open). 억제는 편의 기능이고 경보 전달이
     * 본질이라, 억제 장치 고장으로 경보를 잃는 쪽이 중복 알림보다 나쁘다고 판단했다.
     *
     * @param sensorType 센서와 무관한 알림(급여·기기 오프라인)은 {@code null}
     * @return 발송해도 되면 true, 최근에 이미 보냈으면 false
     */
    public boolean shouldSend(Long tankId, NotificationType type, SensorType sensorType) {
        String key = key(tankId, type, sensorType);
        try {
            // SET key value NX EX 30 — 원자적이라 동시 요청에서도 하나만 통과한다.
            Boolean first = redis.opsForValue().setIfAbsent(key, "1", SEND_LOCK);
            if (Boolean.FALSE.equals(first)) {
                log.debug("[FCM] 중복 억제: {}", key);
                return false;
            }
            return true;
        } catch (RuntimeException e) {
            log.warn("[FCM] 중복 억제 확인 실패 — 발송은 진행한다 ({})", key, e);
            return true;
        }
    }

    /**
     * 실제로 도달한 것을 확인했으니 억제를 전체 창으로 확정한다.
     *
     * <p>{@code expire()} 로 TTL 만 늘리지 않고 {@code set()} 으로 다시 쓰는 이유 —
     * 발송이 30초를 넘겨 락이 이미 만료됐으면 {@code expire()} 는 없는 키에 대해
     * 아무 일도 하지 않고 조용히 실패한다. 그러면 억제가 걸리지 않는다.
     * {@code set()} 은 키가 있든 없든 전체 창을 보장한다.
     *
     * <p>실패해도 예외를 밖으로 내보내지 않는다. 이미 알림은 나갔고, 여기서 터지면
     * 성공한 발송이 실패로 보고된다.
     */
    public void markDelivered(Long tankId, NotificationType type, SensorType sensorType) {
        String key = key(tankId, type, sensorType);
        try {
            redis.opsForValue().set(key, "1", windowFor(type));
        } catch (RuntimeException e) {
            log.warn("[FCM] 억제 창 확정 실패 — 30초 뒤 재발송될 수 있다 ({})", key, e);
        }
    }

    /** 이 알림 종류에 맞는 억제 창. 생성자가 전 프로파일을 검증하므로 null 이 아니다. */
    private Duration windowFor(NotificationType type) {
        return windows.get(type.dedupProfile());
    }

    private String key(Long tankId, NotificationType type, SensorType sensorType) {
        return KEY_PREFIX + tankId + ":" + type.name() + ":"
                + (sensorType == null ? NO_SENSOR : sensorType.name());
    }
}
