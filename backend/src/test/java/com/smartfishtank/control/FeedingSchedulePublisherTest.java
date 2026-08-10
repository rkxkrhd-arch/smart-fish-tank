package com.smartfishtank.control;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.control.dto.FeedingSettings;
import com.smartfishtank.control.repository.FeedingSettingRepository;
import com.smartfishtank.control.service.FeedingSchedulePublisher;
import com.smartfishtank.mqtt.MqttClientManager;
import com.smartfishtank.mqtt.MqttTopics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 급여 설정 발행. <b>이 클래스가 고정하는 것은 페이로드의 정확한 모양이다.</b>
 *
 * <h2>왜 모양이 가장 중요한가</h2>
 *
 * <p>브로커는 계약에 없는 토픽·권한 없는 발행을 <b>조용히 버리고</b>, 기기는 모르는 필드가 섞인
 * 메시지를 <b>조용히 거부한다</b>. 어느 쪽도 백엔드에 신호를 주지 않는다 —
 * 증상은 "발행 성공 로그는 찍히는데 급여가 안 나온다" 하나뿐이다.
 *
 * <p>게다가 지금 이 저장소에는 <b>서로 어긋난 두 정본</b>이 있다.
 * {@code FEEDER_MQTT_CONTRACT.md}(계약서)와 {@code smartFishTank_HW/scheduler.py}(펌웨어)가
 * {@code scheduleId} 필수 여부에서 정반대다. {@code S15P11E205-257} 은 <b>계약서</b>를 택했다.
 * 그 선택을 코드가 아니라 <b>테스트로 못박아</b> 둔다 — 나중에 누가 펌웨어를 보고
 * "필드가 빠졌네" 하며 되돌리는 것을 막는다.
 *
 * <p>순수 단위 테스트다 — 컨테이너도 스프링 컨텍스트도 없다.
 */
class FeedingSchedulePublisherTest {

    private static final long TANK_ID = 1L;

    private MqttClientManager mqtt;
    private FeedingSettingRepository repository;
    private FeedingSchedulePublisher publisher;

    /** 18:00 · 0.5g · 자동 급여 ON. */
    private static final FeedingSettings ACTIVE =
            new FeedingSettings(LocalTime.of(18, 0), new BigDecimal("0.50"), true);

    @BeforeEach
    void setUp() {
        mqtt = mock(MqttClientManager.class);
        repository = mock(FeedingSettingRepository.class);
        publisher = new FeedingSchedulePublisher(mqtt, new ObjectMapper(), repository);
        controlConfigEnabled(true);
    }

    /** {@code @Value} 는 스프링이 주입한다. 단위 테스트에서는 직접 심는다. */
    private void controlConfigEnabled(boolean value) {
        ReflectionTestUtils.setField(publisher, "controlConfigEnabled", value);
    }

    private void given(FeedingSettings settings) {
        when(repository.find(TANK_ID)).thenReturn(Optional.of(settings));
    }

    /** 특정 토픽으로 나간 payload 를 잡는다. */
    private String captured(String topic) throws Exception {
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(mqtt).publish(eq(topic), payload.capture(), anyBoolean());
        return payload.getValue();
    }

    // =====================================================================
    // 1. 예약 페이로드 모양 — 계약서 1장
    // =====================================================================

    @Test
    @DisplayName("예약은 time·targetPellets 두 필드만 보낸다 — 환산하지 않는다")
    void schedulePayloadCarriesPellets() throws Exception {
        given(ACTIVE);

        publisher.publishAll(TANK_ID);

        String json = captured(MqttTopics.feederSchedules());
        assertThat(json).contains("\"time\":\"18:00\"");
        assertThat(json).contains("\"targetPellets\":0.50");
        // 옛 키가 남아 있으면 펌웨어가 목록 전체를 거부한다(S15P11E205-282).
        assertThat(json).doesNotContain("targetGrams");

        // 🔴 환산은 기기 몫이다(계약서 56행). durationSec 이 남아 있으면
        //    백엔드가 다시 환산 책임을 가진다는 뜻이고, 그러면 양쪽이 모두 보정해
        //    사료가 몇 배로 나간다.
        assertThat(json).doesNotContain("durationSec");
        assertThat(json).doesNotContain("durationMs");
    }

    @Test
    @DisplayName("🔴 계약서가 쓰지 말라고 한 필드를 보내지 않는다 — scheduleId·daysOfWeek·type·issuedAt")
    void schedulePayloadOmitsForbiddenFields() throws Exception {
        given(ACTIVE);

        publisher.publishAll(TANK_ID);

        String json = captured(MqttTopics.feederSchedules());
        // 계약서 46-54행. ⚠️ 커밋된 펌웨어(scheduler.py:42-44)는 반대로 scheduleId 를 요구한다 —
        // 계약서를 정본으로 택한 결정(S15P11E205-257)을 여기서 고정한다.
        assertThat(json).doesNotContain("scheduleId");
        assertThat(json).doesNotContain("daysOfWeek");
        assertThat(json).doesNotContain("type");
        assertThat(json).doesNotContain("issuedAt");
    }

    @Test
    @DisplayName("예약은 retain=true 로 나간다 — 기기가 재부팅해도 복원돼야 한다")
    void schedulesAreRetained() throws Exception {
        given(ACTIVE);

        publisher.publishAll(TANK_ID);

        verify(mqtt).publish(eq(MqttTopics.feederSchedules()), anyString(), eq(true));
    }

    // =====================================================================
    // 2. 🔴 자동 급여 OFF 가 급여량을 지우지 않는다 — 이 절이 이 클래스의 존재 이유다
    // =====================================================================

    @Test
    @DisplayName("🔴 active=false 여도 예약을 발행한다 — 빈 배열을 보내면 수동 급여까지 죽는다")
    void inactiveStillPublishesSchedule() throws Exception {
        given(new FeedingSettings(LocalTime.of(9, 30), new BigDecimal("0.30"), false));

        publisher.publishAll(TANK_ID);

        String json = captured(MqttTopics.feederSchedules());
        // 계약서 99-100행 — schedules:[] 는 기기에 저장된 급여량까지 지운다.
        // 수동 급여 명령에는 급여량이 실리지 않으므로(계약서 129행) 그러면 수동 급여도 못 한다.
        assertThat(json).contains("\"targetPellets\":0.30");
        assertThat(json).doesNotContain("\"schedules\":[]");
    }

    @Test
    @DisplayName("자동 급여 ON/OFF 는 control/config 의 feeder 키로만 표현한다")
    void autoFeedGoesToControlConfig() throws Exception {
        given(new FeedingSettings(LocalTime.of(18, 0), new BigDecimal("0.50"), false));

        publisher.publishAll(TANK_ID);

        assertThat(captured(MqttTopics.controlConfig())).isEqualTo("{\"feeder\":false}");
    }

    @Test
    @DisplayName("켜면 feeder=true 가 retain=true 로 나간다")
    void autoFeedOnIsRetained() throws Exception {
        given(ACTIVE);

        publisher.publishAll(TANK_ID);

        verify(mqtt).publish(eq(MqttTopics.controlConfig()), eq("{\"feeder\":true}"), eq(true));
    }

    // =====================================================================
    // 3. 값이 없으면 발행하지 않는다
    // =====================================================================

    @Test
    @DisplayName("🔴 시각·급여량이 없으면 예약을 아예 발행하지 않는다 — 빈 배열 금지")
    void doesNotPublishSchedulesWhenUnset() throws Exception {
        when(repository.find(TANK_ID)).thenReturn(Optional.empty());

        publisher.publishAll(TANK_ID);

        verify(mqtt, never()).publish(eq(MqttTopics.feederSchedules()), anyString(), anyBoolean());
    }

    // =====================================================================
    // 4. control/config 게이트 — ACL 이 없는 동안 쏘지 않는다
    // =====================================================================

    @Test
    @DisplayName("🔴 게이트가 꺼져 있으면 control/config 를 건드리지 않는다 — 예약은 그대로 나간다")
    void gateBlocksOnlyControlConfig() throws Exception {
        controlConfigEnabled(false);
        given(ACTIVE);

        publisher.publishAll(TANK_ID);

        // ACL 에 control/config 가 없어 발행해도 조용히 버려진다. 그걸 성공으로 착각하면
        // "앱은 켜졌다는데 기기는 모르는" 상태가 된다.
        verify(mqtt, never()).publish(eq(MqttTopics.controlConfig()), anyString(), anyBoolean());
        // 예약 토픽은 ACL 에 있으므로 게이트와 무관하다.
        verify(mqtt).publish(eq(MqttTopics.feederSchedules()), anyString(), anyBoolean());
    }

    // =====================================================================
    // 5. configVersion — 기기가 STALE 로 거부하지 않게 하는 유일한 장치
    // =====================================================================

    @Test
    @DisplayName("🔴 configVersion 은 발행마다 커진다 — 같거나 작으면 기기가 STALE_CONFIG_VERSION 으로 거부한다")
    void configVersionStrictlyIncreases() throws Exception {
        given(ACTIVE);

        publisher.publishAll(TANK_ID);
        publisher.publishAll(TANK_ID);

        ArgumentCaptor<String> payloads = ArgumentCaptor.forClass(String.class);
        verify(mqtt, times(2))
                .publish(eq(MqttTopics.feederSchedules()), payloads.capture(), anyBoolean());

        long first = configVersionOf(payloads.getAllValues().get(0));
        long second = configVersionOf(payloads.getAllValues().get(1));

        // scheduler.py:98 — version <= self.version 이면 거부한다. 같아도 안 된다.
        assertThat(second).isGreaterThan(first);
    }

    @Test
    @DisplayName("🔴 configVersion 이 epoch 밀리초라 재시작해도 기기 저장값보다 크다")
    void configVersionIsEpochMillisBased() throws Exception {
        given(ACTIVE);
        long before = System.currentTimeMillis();

        publisher.publishAll(TANK_ID);

        long version = configVersionOf(captured(MqttTopics.feederSchedules()));

        // 프로세스 카운터(1부터 시작)였다면 기기 플래시에 남은 큰 값(관측: 1784877436)에
        // 영구히 밀려 모든 발행이 거부된다. 벽시계 기반이어야 재시작을 견딘다.
        assertThat(version).isGreaterThanOrEqualTo(before);
        assertThat(version).isGreaterThan(2_000_000_001L);   // 계약서 예시값보다 커야 한다
    }

    private long configVersionOf(String json) throws Exception {
        return new ObjectMapper().readTree(json).get("configVersion").asLong();
    }

    // =====================================================================
    // 6. 발행 실패를 삼킨다 — 저장은 이미 커밋됐다
    // =====================================================================

    @Test
    @DisplayName("발행이 터져도 예외를 던지지 않는다 — 저장을 되돌릴 이유가 아니다")
    void swallowsPublishFailure() throws Exception {
        given(ACTIVE);
        doThrow(new RuntimeException("broker down"))
                .when(mqtt).publish(anyString(), anyString(), anyBoolean());

        // 예외가 나가면 afterCommit 콜백에서 터진다. 사용자는 "저장 실패" 로 이해하는데
        // 실제로는 저장이 커밋된 상태다.
        assertThatCode(() -> publisher.publishAll(TANK_ID)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("예약 발행이 실패해도 자동 급여 토글은 시도한다 — 둘은 독립이다")
    void autoFeedIsTriedEvenIfScheduleFails() throws Exception {
        given(ACTIVE);
        doThrow(new RuntimeException("broker down"))
                .when(mqtt).publish(eq(MqttTopics.feederSchedules()), anyString(), anyBoolean());

        publisher.publishAll(TANK_ID);

        verify(mqtt).publish(eq(MqttTopics.controlConfig()), anyString(), anyBoolean());
    }
}
