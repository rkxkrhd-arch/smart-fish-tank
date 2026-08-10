package com.smartfishtank.alert.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.alert.domain.JudgeState;
import com.smartfishtank.sensor.entity.SensorType;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 판정 상태 보관. Redis 를 mock 으로 대체한다.
 *
 * <p>여기서 가장 중요한 단언은 <b>읽기 실패를 삼키지 않는다</b> 는 것이다.
 * 삼키면 매 샘플이 "최초 발생" 으로 보여 5초마다 알림이 나간다.
 */
class JudgeStateStoreTest {

    private static final long TANK_ID = 1L;
    private static final String KEY = "tank:1:judge";

    private HashOperations<String, Object, Object> hash;
    private StringRedisTemplate redis;
    private JudgeStateStore store;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        hash = mock(HashOperations.class);
        redis = mock(StringRedisTemplate.class);
        when(redis.opsForHash()).thenReturn((HashOperations) hash);
        store = new JudgeStateStore(redis, new ObjectMapper());
    }

    // ---------- 키 구조 ----------

    @Test
    @DisplayName("어항 하나에 Hash 하나 · 필드는 센서 이름이다")
    void keyAndField() {
        store.write(TANK_ID, SensorType.TEMPERATURE,
                new JudgeState(new BigDecimal("25.4"), "WARNING", "2026-08-01T05:00:00Z", 42L));

        // 센서마다 키를 따로 쓰면 TTL 이 따로 놀아 상태가 센서별로 어긋난다.
        verify(hash).put(eq(KEY), eq("TEMPERATURE"), anyString());
    }

    @Test
    @DisplayName("TTL 1시간을 갱신할 때마다 연장한다")
    void ttlIsRefreshedOnEveryWrite() {
        store.write(TANK_ID, SensorType.TEMPERATURE, new JudgeState(null, "NORMAL", "at", 1L));

        // 5초 주기라 정상 운영 중에는 만료되지 않는다. 억제 창(10분)보다 길어야
        // "상태는 비었는데 억제만 살아 있어 첫 경보가 막히는" 조합이 생기지 않는다.
        verify(redis).expire(KEY, Duration.ofHours(1));
    }

    // ---------- 직렬화 ----------

    @Test
    @DisplayName("v · sev · at · alertId 만 담는다 — 급변용 기준점(base)은 넣지 않는다")
    void serialisesExactlyTheAgreedFields() {
        store.write(TANK_ID, SensorType.TEMPERATURE,
                new JudgeState(new BigDecimal("25.4"), "WARNING", "2026-08-01T05:00:00Z", 42L));

        assertThat(저장된_값())
                .isEqualTo("{\"v\":25.4,\"sev\":\"WARNING\",\"at\":\"2026-08-01T05:00:00Z\",\"alertId\":42}");
    }

    @Test
    @DisplayName("암모니아는 값 칸이 아예 빠진다 — 서수(0~3)를 값으로 남기지 않는다")
    void ammoniaHasNoValueField() {
        store.write(TANK_ID, SensorType.AMMONIA, new JudgeState(null, "ALARM", "2026-08-01T05:00:00Z", 43L));

        assertThat(저장된_값()).isEqualTo("{\"sev\":\"ALARM\",\"at\":\"2026-08-01T05:00:00Z\",\"alertId\":43}");
    }

    @Test
    @DisplayName("쓴 값을 그대로 읽는다")
    void roundTrip() {
        when(hash.get(KEY, "TEMPERATURE"))
                .thenReturn("{\"v\":25.4,\"sev\":\"WARNING\",\"at\":\"2026-08-01T05:00:00Z\",\"alertId\":42}");

        JudgeState state = store.read(TANK_ID, SensorType.TEMPERATURE).orElseThrow();

        assertThat(state.v()).isEqualByComparingTo("25.4");
        assertThat(state.sev()).isEqualTo("WARNING");
        assertThat(state.at()).isEqualTo("2026-08-01T05:00:00Z");
        assertThat(state.alertId()).as("지속 알림이 이 id 를 재사용한다").isEqualTo(42L);
    }

    @Test
    @DisplayName("alertId 가 없는 옛 값도 읽힌다 — 배포 직후 Redis 에 남아 있는 형식이다")
    void readsStateWrittenBeforeAlertIdExisted() {
        when(hash.get(KEY, "TEMPERATURE"))
                .thenReturn("{\"v\":25.4,\"sev\":\"WARNING\",\"at\":\"2026-08-01T05:00:00Z\"}");

        JudgeState state = store.read(TANK_ID, SensorType.TEMPERATURE).orElseThrow();

        // 여기서 터지면 배포 직후 최대 한 시간(TTL) 동안 그 어항의 판정이 통째로 멈춘다.
        assertThat(state.sev()).isEqualTo("WARNING");
        assertThat(state.alertId()).isNull();
    }

    // ---------- 실패 경로 ----------

    @Test
    @DisplayName("상태가 없으면 빈 Optional — 최초이거나 TTL 이 지났다")
    void missingStateIsEmpty() {
        when(hash.get(KEY, "TEMPERATURE")).thenReturn(null);

        assertThat(store.read(TANK_ID, SensorType.TEMPERATURE)).isEqualTo(Optional.empty());
    }

    @Test
    @DisplayName("🔴 읽기 실패는 삼키지 않는다 — 삼키면 매 샘플이 '최초 발생' 이 되어 5초마다 알림이 나간다")
    void readFailurePropagates() {
        when(hash.get(KEY, "TEMPERATURE")).thenThrow(new QueryTimeoutException("redis down"));

        // NotificationDeduplicator 는 같은 상황에서 fail-open 으로 통과시킨다. 거기서는 맞다 —
        // 억제가 죽어도 경보는 나가야 한다. 여기서 같은 정책을 쓰면 정반대 결과가 난다.
        assertThatThrownBy(() -> store.read(TANK_ID, SensorType.TEMPERATURE))
                .isInstanceOf(QueryTimeoutException.class);
    }

    @Test
    @DisplayName("깨진 JSON 은 '없는 것' 으로 다룬다 — 던지면 그 어항의 판정이 영구히 멈춘다")
    void corruptValueIsTreatedAsMissing() {
        when(hash.get(KEY, "TEMPERATURE")).thenReturn("{이건 JSON 이 아니다");

        assertThat(store.read(TANK_ID, SensorType.TEMPERATURE)).isEmpty();
    }

    @Test
    @DisplayName("쓰기 실패는 삼킨다 — 이미 알림은 나갔고 여기서 터지면 성공한 발송이 실패로 보고된다")
    void writeFailureIsSwallowed() {
        doThrow(new QueryTimeoutException("redis down"))
                .when(hash).put(anyString(), any(), any());

        assertThatCode(() -> store.write(TANK_ID, SensorType.TEMPERATURE,
                new JudgeState(null, "CRITICAL", "at", 7L))).doesNotThrowAnyException();
    }

    // ---------- TTL 연장 (S15P11E205-189) ----------

    @Test
    @DisplayName("touch 는 TTL 만 민다 — 값도 등급도 건드리지 않는다")
    void touchExtendsTtlOnly() {
        store.touch(TANK_ID);

        verify(redis).expire(KEY, Duration.ofHours(1));

        // 🔴 이게 이 테스트의 핵심이다. write() 를 부르면 JudgeState.v 가 현재값으로 덮여
        //    "마지막 전이 시점의 스냅샷" 이라는 설계가 무너진다.
        verify(hash, never()).put(anyString(), any(), any());
    }

    @Test
    @DisplayName("touch 실패는 삼킨다 — 여기서 던지면 판정 흐름이 멈춘다")
    void touchFailureIsSwallowed() {
        when(redis.expire(anyString(), any(Duration.class)))
                .thenThrow(new QueryTimeoutException("redis down"));

        // 연장에 실패해도 최악의 결과가 "지금의 동작"(1시간 뒤 오판)일 뿐이다.
        assertThatCode(() -> store.touch(TANK_ID)).doesNotThrowAnyException();
    }

    // ⚠️ "없는 키를 되살리지 않는다" 는 Redis EXPIRE 의 계약이지 우리 코드의 분기가 아니다.
    //    (키가 없으면 false 를 돌려줄 뿐 만들지 않는다.) mock 으로는 증명할 수 없어
    //    단언하지 않는다 — 여기서 통과시켜도 실제 Redis 를 보증하지 못하기 때문이다.
    //    대신 우리가 책임지는 부분("expire 말고 아무것도 부르지 않는다")을 위에서 고정했다.

    // ---------- 헬퍼 ----------

    private String 저장된_값() {
        ArgumentCaptor<Object> value = ArgumentCaptor.forClass(Object.class);
        verify(hash).put(anyString(), any(), value.capture());
        return value.getValue().toString();
    }
}
