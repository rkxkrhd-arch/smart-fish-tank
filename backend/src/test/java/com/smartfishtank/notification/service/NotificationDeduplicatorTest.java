package com.smartfishtank.notification.service;

import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.infra.FcmProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 중복 억제 검증. Redis 를 mock 으로 대체한다.
 */
class NotificationDeduplicatorTest {

    private static final Long TANK_ID = 7L;
    private static final int WINDOW_MINUTES = 10;

    private ValueOperations<String, String> ops;
    private NotificationDeduplicator deduplicator;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ops = mock(ValueOperations.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(ops);
        deduplicator = new NotificationDeduplicator(
                redis, new FcmProperties("unused.json", true, WINDOW_MINUTES));
    }

    @Test
    void 처음_보는_조합이면_통과시킨다() {
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        assertThat(deduplicator.shouldSend(TANK_ID, NotificationType.DEVICE_OFFLINE)).isTrue();
    }

    @Test
    void 창_안에_이미_보냈으면_막는다() {
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        // 플래핑(OFFLINE↔ONLINE 반복)으로 알림 폭탄이 되는 것을 막는 지점이다.
        assertThat(deduplicator.shouldSend(TANK_ID, NotificationType.DEVICE_OFFLINE)).isFalse();
    }

    @Test
    void 어항과_종류가_키에_모두_들어간다() {
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        deduplicator.shouldSend(TANK_ID, NotificationType.WATER_QUALITY_CRITICAL);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(ops).setIfAbsent(key.capture(), anyString(), any(Duration.class));

        // 어항이 다르거나 종류가 다르면 서로 막지 않아야 한다.
        assertThat(key.getValue()).isEqualTo("fcm:dedup:7:WATER_QUALITY_CRITICAL");
    }

    @Test
    void 설정한_창_길이가_TTL_로_들어간다() {
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        deduplicator.shouldSend(TANK_ID, NotificationType.FEEDING_DONE);

        // TTL 이 안 붙으면 키가 영원히 남아 그 알림이 다시는 안 나간다.
        verify(ops).setIfAbsent(anyString(), anyString(), eq(Duration.ofMinutes(WINDOW_MINUTES)));
    }

    @Test
    void Redis_가_죽으면_통과시킨다() {
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new QueryTimeoutException("redis down"));

        // fail-open. 억제는 편의 기능이고 경보 전달이 본질이라,
        // 억제 장치 고장으로 경보를 잃는 쪽이 중복 알림보다 나쁘다.
        assertThat(deduplicator.shouldSend(TANK_ID, NotificationType.WATER_QUALITY_CRITICAL)).isTrue();
    }

    @Test
    void setIfAbsent_가_null_을_줘도_통과시킨다() {
        // 파이프라인/트랜잭션 모드에서는 null 이 올 수 있다.
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(null);

        assertThat(deduplicator.shouldSend(TANK_ID, NotificationType.FEEDING_FAILED)).isTrue();
    }
}
