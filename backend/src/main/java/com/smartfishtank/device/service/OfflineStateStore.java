package com.smartfishtank.device.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.device.domain.OfflineState;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 어항별 직전 오프라인 상태를 Redis 에 보관한다.
 *
 * <pre>
 * KEY  tank:{tankId}:liveness   String · TTL 7일
 * </pre>
 *
 * <p>{@code JudgeStateStore}({@code tank:{id}:judge})와 같은 네임스페이스를 쓰되 키가 다르다.
 * 저쪽은 센서 등급, 이쪽은 기기 생존이라 만료 주기도 성격도 다르다.
 *
 * <h2>왜 인메모리 Map 이 아닌가</h2>
 *
 * 배포가 잦다. 재시작마다 상태를 잃으면 <b>기기가 계속 죽어 있는데도 배포할 때마다
 * "기기 연결 끊김" {@code alert} 행이 하나씩 더 생긴다.</b> 사용자 목록에 같은 사건이
 * 여러 줄로 쌓이고, 그건 상황이 악화된 것처럼 읽힌다.
 *
 * <h2>🔴 읽기 실패를 삼키지 않는다</h2>
 *
 * {@code JudgeStateStore} 와 같은 판단이고, {@code NotificationDeduplicator} 와는 정반대다.
 *
 * <p>억제기는 Redis 가 죽으면 통과시킨다(fail-open) — 억제가 죽어도 경보는 나가야 하기 때문이다.
 * <b>여기서 같은 정책을 쓰면 정확히 반대 결과가 난다.</b> 직전 상태를 못 읽으면 매 틱이
 * "방금 끊겼다" 로 보여 <b>1분마다 {@code alert} 행이 쌓인다</b>(하루 1,440행).
 * 그래서 예외를 그대로 올려보내고 호출자가 그 어항의 그 틱을 건너뛴다.
 * 오프라인은 지속되는 조건이라 Redis 가 살아나면 다음 틱이 잡는다 — 잃는 것은 지연뿐이다.
 *
 * <p>반면 <b>쓰기</b> 실패는 삼킨다. 이미 알림은 나갔고, 상태가 안 남으면 다음 틱에서 같은
 * 전이가 한 번 더 잡혀 행이 하나 중복될 뿐이다. 여기서 터뜨리면 성공한 발송이 실패로 보고된다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OfflineStateStore {

    private static final String KEY_PREFIX = "tank:";
    private static final String KEY_SUFFIX = ":liveness";

    /**
     * 상태 보관 기간.
     *
     * <p>오프라인이 이어지는 동안 매 틱 갱신되므로 정상 운영 중에는 만료되지 않는다.
     * 7일은 "그 사이 아무도 손대지 않았다면 다시 알릴 만하다" 는 상한이다 —
     * {@code JudgeStateStore} 의 1시간보다 훨씬 긴 이유는, 센서 등급과 달리 <b>기기 오프라인은
     * 며칠씩 이어지는 것이 정상적인 사건</b>이기 때문이다(지금 운영 서버가 27시간째다).
     * 1시간을 쓰면 한 시간마다 "새 사건" 으로 읽혀 행이 계속 쌓인다.
     */
    private static final Duration TTL = Duration.ofDays(7);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    /**
     * @return 상태가 없으면 {@code Optional.empty()} — <b>온라인이라는 뜻이다</b>
     * @throws org.springframework.dao.DataAccessException Redis 장애. <b>일부러 삼키지 않는다</b>
     */
    public Optional<OfflineState> read(long tankId) {
        String raw = redis.opsForValue().get(key(tankId));
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(raw, OfflineState.class));
        } catch (JsonProcessingException e) {
            // 형식이 바뀌었거나 손상됐다. 못 읽는 값은 없는 것과 같게 다룬다 —
            // 여기서 던지면 그 어항의 감시가 TTL 이 지날 때까지(최대 7일) 영구히 멈춘다.
            // 대가는 알림 한 번의 중복이고, 그쪽이 훨씬 싸다.
            log.warn("[watchdog] 오프라인 상태를 읽을 수 없다 — 없는 것으로 다룬다 (tankId={}): {}",
                    tankId, raw);
            return Optional.empty();
        }
    }

    /** 오프라인 전이에서 저장한다. TTL 은 매번 연장된다. */
    public void write(long tankId, OfflineState state) {
        try {
            redis.opsForValue().set(key(tankId), objectMapper.writeValueAsString(state), TTL);
        } catch (JsonProcessingException e) {
            log.warn("[watchdog] 오프라인 상태 직렬화 실패 (tankId={})", tankId, e);
        } catch (RuntimeException e) {
            log.warn("[watchdog] 오프라인 상태 저장 실패 — 다음 틱에서 같은 전이가 한 번 더 잡힐 수 있다 (tankId={})",
                    tankId, e);
        }
    }

    /**
     * 오프라인이 이어지는 동안 TTL 만 연장한다.
     *
     * <p>값을 다시 쓰지 않고 {@code expire} 만 부르는 이유 — 값이 바뀌지 않았기 때문이다.
     * 키가 이미 사라졌으면 {@code expire} 는 아무 일도 하지 않고 {@code false} 를 돌려준다.
     * 그건 다음 틱이 "상태 없음 + 오프라인" 을 보고 새 사건으로 처리한다는 뜻이고,
     * 7일이 지났다면 그게 맞는 동작이다.
     */
    public void touch(long tankId) {
        try {
            redis.expire(key(tankId), TTL);
        } catch (RuntimeException e) {
            log.warn("[watchdog] 오프라인 상태 TTL 연장 실패 (tankId={})", tankId, e);
        }
    }

    /**
     * 복구됐으니 지운다.
     *
     * <p>빈 집합을 저장해 두지 않는다 — "상태 없음" 과 "온라인" 이 같은 뜻을 갖게 되면
     * 어느 쪽이 정본인지 코드가 매번 물어야 한다. <b>상태가 없다 = 온라인</b> 하나로 통일한다.
     */
    public void clear(long tankId) {
        try {
            redis.delete(key(tankId));
        } catch (RuntimeException e) {
            // 지우지 못하면 다음 틱이 "아직 오프라인" 으로 읽어 복구 알림이 한 번 더 막힌다.
            // 알림 한 건을 잃을 뿐이고, TTL 이 지나면 자연히 정리된다.
            log.warn("[watchdog] 오프라인 상태 삭제 실패 (tankId={})", tankId, e);
        }
    }

    private String key(long tankId) {
        return KEY_PREFIX + tankId + KEY_SUFFIX;
    }
}
