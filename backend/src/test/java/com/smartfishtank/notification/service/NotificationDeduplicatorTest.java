package com.smartfishtank.notification.service;

import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.infra.FcmProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 중복 억제 검증. Redis 를 mock 으로 대체한다.
 */
class NotificationDeduplicatorTest {

    private static final Long TANK_ID = 7L;

    // 프로파일마다 다른 값을 줘서 "어느 창이 쓰였는지"를 테스트가 구분할 수 있게 한다.
    private static final int SENSOR_MINUTES = 10;
    private static final int CONNECTIVITY_MINUTES = 60;
    private static final int EVENT_MINUTES = 15;

    private static final Duration SENSOR_WINDOW = Duration.ofMinutes(SENSOR_MINUTES);
    private static final Duration CONNECTIVITY_WINDOW = Duration.ofMinutes(CONNECTIVITY_MINUTES);
    private static final Duration EVENT_WINDOW = Duration.ofMinutes(EVENT_MINUTES);
    private static final Duration SEND_LOCK = Duration.ofSeconds(30);

    private ValueOperations<String, String> ops;
    private StringRedisTemplate redis;
    private NotificationDeduplicator deduplicator;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ops = mock(ValueOperations.class);
        redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(ops);
        deduplicator = new NotificationDeduplicator(redis, 설정());
    }

    private static FcmProperties 설정() {
        return new FcmProperties("unused.json", true, new FcmProperties.Dedup(
                SENSOR_MINUTES, CONNECTIVITY_MINUTES, EVENT_MINUTES));
    }

    // ---------- shouldSend ----------

    @Test
    void 처음_보는_조합이면_통과시킨다() {
        통과();

        assertThat(deduplicator.shouldSend(TANK_ID, NotificationType.DEVICE_OFFLINE, null)).isTrue();
    }

    @Test
    void 창_안에_이미_보냈으면_막는다() {
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        // 플래핑(OFFLINE↔ONLINE 반복)으로 알림 폭탄이 되는 것을 막는 지점이다.
        assertThat(deduplicator.shouldSend(TANK_ID, NotificationType.DEVICE_OFFLINE, null)).isFalse();
    }

    @Test
    void 키에_어항과_종류와_센서가_모두_들어간다() {
        통과();

        deduplicator.shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.TEMPERATURE);

        assertThat(잡힌_키()).isEqualTo("fcm:dedup:7:SENSOR_ABNORMAL:TEMPERATURE");
    }

    @Test
    void 센서가_다르면_서로_막지_않는다() {
        통과();

        deduplicator.shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.TEMPERATURE);
        deduplicator.shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.PH);

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(ops, org.mockito.Mockito.times(2))
                .setIfAbsent(keys.capture(), anyString(), any(Duration.class));

        // 수온과 pH 가 동시에 이상일 때 둘 다 와야 한다. 키가 같으면 하나가 유실된다.
        assertThat(keys.getAllValues()).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("🔴 수위와 염도가 서로를 삼키지 않는다 — 한 사건에 둘이 함께 나간다(S15P11E205-258)")
    void 수위와_염도는_서로_막지_않는다() {
        통과();

        // 염도는 수위에서 역산한 값이라 두 알림이 <b>같은 순간</b>에 발생한다.
        // 다른 센서 쌍(수온·pH)과 달리 이쪽은 동시 발생이 예외가 아니라 규칙이다 —
        // 키가 같으면 매번 하나가 조용히 사라진다.
        deduplicator.shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.WATER_LEVEL);
        deduplicator.shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.SALINITY);

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(ops, org.mockito.Mockito.times(2))
                .setIfAbsent(keys.capture(), anyString(), any(Duration.class));

        assertThat(keys.getAllValues()).doesNotHaveDuplicates();
        assertThat(keys.getAllValues().get(0)).endsWith(":WATER_LEVEL");
        assertThat(keys.getAllValues().get(1)).endsWith(":SALINITY");
    }

    @Test
    @DisplayName("🔴 보충통은 수위와 키를 공유하지 않는다 — PushType 은 접지만 억제 키는 센서 축이다")
    void 보충통은_어항수위와_키가_다르다() {
        통과();

        // PushType.of 는 FRESHWATER_LEVEL 을 WATER_LEVEL 로 접는다(FE 목록에 없어서).
        // 억제 키는 그 접힌 값이 아니라 SensorType 을 쓰므로 둘이 서로를 막지 않는다.
        deduplicator.shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.WATER_LEVEL);
        deduplicator.shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.FRESHWATER_LEVEL);

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(ops, org.mockito.Mockito.times(2))
                .setIfAbsent(keys.capture(), anyString(), any(Duration.class));

        assertThat(keys.getAllValues()).doesNotHaveDuplicates();
    }

    @Test
    void 센서가_없는_알림은_자리표를_쓴다() {
        통과();

        deduplicator.shouldSend(TANK_ID, NotificationType.FEEDING_DONE, null);

        // null 을 그대로 이으면 "fcm:dedup:7:FEEDING_DONE:null" 이 된다.
        assertThat(잡힌_키()).isEqualTo("fcm:dedup:7:FEEDING_DONE:-");
    }

    @Test
    void 통과시킬_때는_짧은_락만_건다() {
        통과();

        deduplicator.shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.AMMONIA);

        // 여기서 전체 창을 걸면 발송이 실패했을 때 그 경보가 창이 끝날 때까지 사라진다.
        // 상태 전이 알림은 1회뿐이라 재시도 기회가 없다.
        verify(ops).setIfAbsent(anyString(), anyString(), eq(SEND_LOCK));
    }

    @Test
    void Redis_가_죽으면_통과시킨다() {
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new QueryTimeoutException("redis down"));

        // fail-open. 억제는 편의 기능이고 경보 전달이 본질이라,
        // 억제 장치 고장으로 경보를 잃는 쪽이 중복 알림보다 나쁘다.
        assertThat(deduplicator.shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.PH)).isTrue();
    }

    @Test
    void setIfAbsent_가_null_을_줘도_통과시킨다() {
        // 파이프라인/트랜잭션 모드에서는 null 이 올 수 있다.
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(null);

        assertThat(deduplicator.shouldSend(TANK_ID, NotificationType.FEEDING_FAILED, null)).isTrue();
    }

    // ---------- markDelivered ----------

    @Test
    void 도달_확정은_전체_창을_쓴다() {
        deduplicator.markDelivered(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.TEMPERATURE);

        verify(ops).set("fcm:dedup:7:SENSOR_ABNORMAL:TEMPERATURE", "1", SENSOR_WINDOW);
    }

    @Test
    void 도달_확정은_expire_가_아니라_set_이다() {
        deduplicator.markDelivered(TANK_ID, NotificationType.SENSOR_RECOVERED, SensorType.PH);

        // expire() 로 TTL 만 늘리면 발송이 30초를 넘겨 락이 이미 만료된 경우
        // 없는 키에 대해 조용히 실패해 억제가 걸리지 않는다. set 은 키가 없어도 보장된다.
        verify(ops).set(anyString(), anyString(), eq(SENSOR_WINDOW));
    }

    @Test
    void 도달_확정이_실패해도_예외가_나가지_않는다() {
        doThrow(new QueryTimeoutException("redis down"))
                .when(ops).set(anyString(), anyString(), any(Duration.class));

        // 이미 알림은 나갔다. 여기서 터지면 성공한 발송이 실패로 보고된다.
        assertThatCode(() -> deduplicator.markDelivered(
                TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.AMMONIA))
                .doesNotThrowAnyException();
    }

    // ---------- 타입별 억제 창 ----------

    @Test
    void 기기_연결_알림은_센서보다_훨씬_긴_창을_쓴다() {
        deduplicator.markDelivered(TANK_ID, NotificationType.DEVICE_OFFLINE, null);

        // 실측: Pico 끊김 사이클이 11~12분이라 10분 창은 거의 매 사이클을 통과한다
        // → 시간당 5~6건, 하루 130건. 그래서 기기 알림은 기본 60분이다.
        verify(ops).set(anyString(), anyString(), eq(CONNECTIVITY_WINDOW));
    }

    @Test
    void 센서_경보는_짧은_창을_쓴다() {
        deduplicator.markDelivered(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.AMMONIA);

        // 기기에 맞춰 60분으로 통일하면 암모니아 TOXIC 경보가 한 시간에 한 번뿐이다.
        verify(ops).set(anyString(), anyString(), eq(SENSOR_WINDOW));
    }

    @Test
    void 급여_알림은_사건_창을_쓴다() {
        deduplicator.markDelivered(TANK_ID, NotificationType.FEEDING_DONE, null);

        verify(ops).set(anyString(), anyString(), eq(EVENT_WINDOW));
    }

    @Test
    void 센서_고장은_센서가_아니라_연결_창을_쓴다() {
        deduplicator.markDelivered(TANK_ID, NotificationType.SENSOR_FAULT, SensorType.PH);

        // 값이 범위를 벗어난 게 아니라 '값이 오지 않는' 상황이고, 원인은 네트워크·전원이다.
        // 기기 플래핑과 성질이 같아서 짧은 창을 쓰면 같은 폭탄이 된다.
        verify(ops).set(anyString(), anyString(), eq(CONNECTIVITY_WINDOW));
    }

    @Test
    void 회복_알림은_이상_알림과_같은_창을_쓴다() {
        deduplicator.markDelivered(TANK_ID, NotificationType.SENSOR_RECOVERED, SensorType.TEMPERATURE);

        verify(ops).set(anyString(), anyString(), eq(SENSOR_WINDOW));
    }

    @ParameterizedTest
    @EnumSource(NotificationType.class)
    void 모든_알림_종류가_창을_갖는다(NotificationType type) {
        // 프로파일 등록을 잊으면 TTL 없이 억제되어 그 알림이 다시는 나가지 않는다.
        assertThat(type.dedupProfile()).isNotNull();

        assertThatCode(() -> deduplicator.markDelivered(TANK_ID, type, null))
                .doesNotThrowAnyException();
        verify(ops).set(anyString(), anyString(), any(Duration.class));
    }

    // ---------- 헬퍼 ----------

    private void 통과() {
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
    }

    private String 잡힌_키() {
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(ops).setIfAbsent(key.capture(), anyString(), any(Duration.class));
        return key.getValue();
    }
}
