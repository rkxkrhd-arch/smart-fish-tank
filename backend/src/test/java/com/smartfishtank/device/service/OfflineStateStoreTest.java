package com.smartfishtank.device.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.device.domain.MonitoredDevice;
import com.smartfishtank.device.domain.OfflineState;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * Redis 실물 없이 검증한다 — 이 클래스의 계약은 <b>실패를 어떻게 다루는가</b>이고
 * 그건 목으로 정확히 재현된다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("OfflineStateStore")
class OfflineStateStoreTest {

    private static final long TANK = 1L;
    private static final String KEY = "tank:1:liveness";

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOps;

    private OfflineStateStore store;

    @BeforeEach
    void setUp() {
        store = new OfflineStateStore(redis, new ObjectMapper());
    }

    private OfflineState state() {
        return new OfflineState(
                EnumSet.of(MonitoredDevice.PICO), "2026-08-02T09:12:00Z", 812L);
    }

    @Test
    @DisplayName("저장한 상태를 그대로 되읽는다")
    void round_trip() throws Exception {
        String json = new ObjectMapper().writeValueAsString(state());
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(KEY)).thenReturn(json);

        assertThat(store.read(TANK)).contains(state());
    }

    @Test
    @DisplayName("상태가 없으면 비어 있다 — 그게 온라인이라는 뜻이다")
    void absent_means_online() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(KEY)).thenReturn(null);

        assertThat(store.read(TANK)).isEmpty();
    }

    @Test
    @DisplayName("🔴 읽기 실패는 삼키지 않고 던진다 — 삼키면 1분마다 alert 행이 쌓인다")
    void read_failure_propagates() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(KEY)).thenThrow(new QueryTimeoutException("redis down"));

        // 억제기(NotificationDeduplicator)는 같은 상황에서 fail-open 이다. 여기서 그렇게 하면
        // 매 틱이 "방금 끊겼다" 로 보여 하루 1,440행이 생긴다. 정반대 정책이 맞다.
        assertThatThrownBy(() -> store.read(TANK))
                .isInstanceOf(QueryTimeoutException.class);
    }

    @Test
    @DisplayName("값이 깨져 있으면 없는 것으로 다룬다 — 던지면 그 어항 감시가 최대 7일 멈춘다")
    void corrupt_value_is_treated_as_absent() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(KEY)).thenReturn("{ 이건 JSON 이 아니다");

        assertThat(store.read(TANK)).isEmpty();
    }

    @Test
    @DisplayName("TTL 7일로 저장한다")
    void writes_with_ttl() {
        when(redis.opsForValue()).thenReturn(valueOps);

        store.write(TANK, state());

        verify(valueOps).set(eq(KEY), anyString(), eq(Duration.ofDays(7)));
    }

    @Test
    @DisplayName("쓰기 실패는 삼킨다 — 이미 알림은 나갔고 여기서 터지면 성공이 실패로 보고된다")
    void write_failure_is_swallowed() {
        when(redis.opsForValue()).thenReturn(valueOps);
        doThrow(new QueryTimeoutException("redis down"))
                .when(valueOps).set(anyString(), anyString(), any(Duration.class));

        assertThatCode(() -> store.write(TANK, state())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("복구되면 키를 지운다 — 빈 집합을 남기지 않는다")
    void clear_deletes_key() {
        store.clear(TANK);

        verify(redis).delete(KEY);
    }

    @Test
    @DisplayName("이어지는 동안에는 TTL 만 연장한다")
    void touch_extends_ttl_only() {
        store.touch(TANK);

        verify(redis).expire(KEY, Duration.ofDays(7));
    }
}
