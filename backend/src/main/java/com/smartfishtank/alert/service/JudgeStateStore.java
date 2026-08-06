package com.smartfishtank.alert.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.alert.domain.JudgeState;
import com.smartfishtank.sensor.entity.SensorType;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 센서별 직전 판정 상태를 Redis 에 보관한다.
 *
 * <pre>
 * KEY    tank:{tankId}:judge     Hash · TTL 1시간
 * FIELD  sensor_type
 * VALUE  {"v":25.4,"sev":"WARNING","at":"…"}
 * </pre>
 *
 * <h2>왜 Hash 인가</h2>
 *
 * 센서마다 키를 따로 쓰면 어항 하나에 키가 5개 생기고 TTL 도 따로 논다.
 * Hash 로 묶으면 <b>어항 단위로 한 번에 만료</b>되어 상태가 센서별로 어긋나지 않는다.
 *
 * <h2>왜 인메모리 Map 이 아닌가</h2>
 *
 * 재시작하면 직전 등급을 잃고, 그러면 이상이 <b>이어지는 중</b>인데도 "최초 발생" 으로
 * 읽혀 알림이 다시 나간다. 인스턴스를 늘리면 인스턴스마다 따로 세어 N배가 된다.
 *
 * <h2>🔴 읽기 실패를 삼키지 않는다</h2>
 *
 * {@code NotificationDeduplicator} 는 Redis 가 죽으면 fail-open 으로 통과시킨다.
 * 거기서는 맞는 판단이다 — 억제가 죽어도 경보는 나가야 한다.
 *
 * <p><b>여기서 같은 정책을 쓰면 정반대 결과가 난다.</b> 직전 등급을 못 읽으면 매 샘플이
 * "직전 없음 + 이상" 이 되어 5초마다 알림이 나간다. 그래서 예외를 그대로 올려보내고,
 * 호출자({@code AlertPipeline})가 <b>"상태를 못 읽었다"</b> 는 사실을 알고 대응한다 —
 * 그 경우에만 쿨타임 우회를 포기해 억제기를 2차 방어선으로 남긴다.
 *
 * <p>반면 <b>쓰기</b> 실패는 삼킨다. 이미 알림은 나갔고, 여기서 터지면 성공한 발송이
 * 실패로 보고된다. 상태가 안 남으면 다음 샘플에서 같은 전이가 한 번 더 잡히는데,
 * Redis 가 죽었다면 읽기도 함께 실패해 위 규칙이 걸린다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JudgeStateStore {

    private static final String KEY_PREFIX = "tank:";
    private static final String KEY_SUFFIX = ":judge";

    /**
     * AI 행동 판정의 FIELD 이름({@code S15P11E205-259}).
     *
     * <p>행동은 센서가 아니라 {@link SensorType} 값이 없다. 그렇다고 키를 따로 파면
     * <b>TTL 이 따로 놀아</b> 어항 하나의 상태가 센서와 행동으로 갈라져 만료된다 —
     * 이 클래스가 Hash 를 쓰는 이유(어항 단위로 한 번에 만료)를 정면으로 깨는 일이다.
     * 그래서 <b>같은 Hash 의 FIELD 하나</b>로 넣는다. {@link #touch} 가 그대로 둘 다 연장한다.
     *
     * <p>🔴 {@link SensorType} 에 같은 이름의 값을 추가하지 마라. 이 FIELD 와 충돌해
     * 행동 상태와 센서 상태가 서로를 덮어쓴다. 지금은 {@code TEMPERATURE}·{@code PH}·
     * {@code AMMONIA}·{@code SALINITY}·{@code WATER_LEVEL}·{@code FRESHWATER_LEVEL} 이라 안전하다.
     */
    private static final String BEHAVIOR_FIELD = "BEHAVIOR";

    /**
     * 상태 보관 기간. 5초 주기라 정상 운영 중에는 절대 만료되지 않는다.
     *
     * <p>기기가 한 시간 넘게 멈춰 있었다면 그 사이 어항에 무슨 일이 있었는지 알 수 없으므로
     * 직전 등급을 믿지 않는 편이 낫다. 그때는 "직전 없음" 으로 다시 시작한다.
     *
     * <p>억제 창(수질 3분)보다 훨씬 길다. 그래서 판정 상태가 만료됐다면 억제 창은 이미 지난 뒤라,
     * "상태는 비었는데 억제만 살아 있어 첫 경보가 막히는" 조합이 생기지 않는다.
     */
    private static final Duration TTL = Duration.ofHours(1);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    /**
     * @return 상태가 없으면 {@code Optional.empty()} — 최초이거나 TTL 이 지났다
     * @throws org.springframework.dao.DataAccessException Redis 장애. <b>일부러 삼키지 않는다</b>
     */
    public Optional<JudgeState> read(long tankId, SensorType sensorType) {
        return read(tankId, sensorType.name());
    }

    /**
     * AI 행동 판정의 직전 상태({@code S15P11E205-259}).
     *
     * <p>센서판과 <b>실패 정책이 같다</b> — Redis 장애를 삼키지 않고 그대로 올려보낸다.
     * 삼키면 매 샘플이 "직전 없음 + 이상" 으로 읽혀 5초마다 알림이 나간다.
     *
     * @throws org.springframework.dao.DataAccessException Redis 장애. <b>일부러 삼키지 않는다</b>
     */
    public Optional<JudgeState> readBehavior(long tankId) {
        return read(tankId, BEHAVIOR_FIELD);
    }

    /** 전이가 일어날 때마다 조건 없이 갱신한다. TTL 은 매번 연장된다. */
    public void write(long tankId, SensorType sensorType, JudgeState state) {
        write(tankId, sensorType.name(), state);
    }

    /** AI 행동 판정 상태를 갱신한다. 전이할 때만 부른다 — 지속 중에는 {@link #touch} 다. */
    public void writeBehavior(long tankId, JudgeState state) {
        write(tankId, BEHAVIOR_FIELD, state);
    }

    private Optional<JudgeState> read(long tankId, String field) {
        Object raw = redis.opsForHash().get(key(tankId), field);
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(raw.toString(), JudgeState.class));
        } catch (JsonProcessingException e) {
            // 형식이 바뀌었거나 손상됐다. 못 읽는 값은 없는 것과 같게 다룬다 —
            // 여기서 던지면 그 어항의 판정이 영구히 멈춘다.
            log.warn("[alert] 판정 상태를 읽을 수 없다 — 없는 것으로 다룬다 (tankId={} field={}): {}",
                    tankId, field, raw);
            return Optional.empty();
        }
    }

    private void write(long tankId, String field, JudgeState state) {
        String key = key(tankId, field);
        try {
            redis.opsForHash().put(key(tankId), field, objectMapper.writeValueAsString(state));
            redis.expire(key(tankId), TTL);
        } catch (JsonProcessingException e) {
            log.warn("[alert] 판정 상태 직렬화 실패 ({})", key, e);
        } catch (RuntimeException e) {
            log.warn("[alert] 판정 상태 저장 실패 — 다음 판정에서 같은 전이가 한 번 더 잡힐 수 있다 ({})", key, e);
        }
    }

    /**
     * 값과 등급은 그대로 두고 <b>만료만 미룬다.</b>
     *
     * <h4>왜 필요한가 (S15P11E205-189, 2026-08-01 실증)</h4>
     *
     * {@link #write} 는 <b>전이할 때만</b> 불리고 TTL 도 그때만 연장된다. {@link #read} 로는
     * 연장되지 않는다. 그래서 등급 변화 없이 이상이 1시간 넘게 이어지면 키가 만료되고,
     * 다음 샘플이 <b>"직전 없음"</b> 으로 읽혀 최초 발생으로 오판된다.
     *
     * <pre>
     * 14:00 전이   write() · TTL 시작 · alert 행 생성(id=128)
     * 14:03~ 지속  발송만 한다 → TTL 연장 없음
     * 15:00 만료   등급은 그대로 "주의" 인데 상태만 사라진다
     * 15:00+       최초 발생으로 오판 → alert 행이 하나 더(id=129) · 쿨타임 우회로 즉시 재발송
     * </pre>
     *
     * 같은 사건이 목록에 1시간마다 한 줄씩 쌓이고 {@code alertId} 도 바뀐다 —
     * "행은 전이마다 하나, 목록은 한 줄" 이라는 설계가 1시간을 넘기는 순간 거짓이 된다.
     *
     * <h4>🔴 이 자리에서 {@link #write} 를 부르면 안 된다</h4>
     *
     * {@code JudgeState.v} 는 <b>마지막 전이 시점의 스냅샷</b>이다. 지속마다 {@code write} 하면
     * {@code v}·{@code at} 이 현재값으로 덮여 "직전 전이 때 값이 얼마였나" 를 되찾을 수 없다.
     * 여기서는 만료 시각만 민다.
     *
     * <p>TTL 은 Hash <b>키 단위</b>라 어항 전체가 함께 연장된다. 그게 원래 설계이며
     * ({@code write} 도 똑같이 동작한다) 그래서 인자에 센서를 받지 않는다.
     *
     * <p>없는 키에는 아무 일도 일어나지 않는다 — Redis {@code EXPIRE} 는 키가 없으면
     * {@code false} 를 돌려줄 뿐 키를 만들지 않는다. 만료된 상태가 되살아나지 않는다.
     *
     * <p>실패는 삼킨다. {@code write} 와 같은 정책이다 — 연장에 실패해도 최악의 결과가
     * 지금의 동작(1시간 뒤 오판)일 뿐이고, 여기서 던지면 판정 흐름을 멈춘다.
     */
    public void touch(long tankId) {
        try {
            redis.expire(key(tankId), TTL);
        } catch (RuntimeException e) {
            log.warn("[alert] 판정 상태 TTL 연장 실패 — 지속 이상이 최초 발생으로 오판될 수 있다 (tankId={})",
                    tankId, e);
        }
    }

    private String key(long tankId) {
        return KEY_PREFIX + tankId + KEY_SUFFIX;
    }

    private String key(long tankId, String field) {
        return key(tankId) + "#" + field;   // 로그용 표기
    }
}
