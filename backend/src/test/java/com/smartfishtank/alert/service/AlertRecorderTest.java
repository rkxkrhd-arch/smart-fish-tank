package com.smartfishtank.alert.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.repository.AlertDeliveryRepository;
import com.smartfishtank.alert.repository.AlertRepository;
import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 저장과 배달의 분기 — <b>어느 fan-out 으로 가는가</b>.
 *
 * <p>SQL 자체는 {@code AlertDeliveryApiTest} 가 실제 DB 로 본다. 여기는 분기만 본다.
 * 두 함정이 분기 하나에 걸려 있다.
 *
 * <pre>
 * 끌 수 없는 종류를 설정 조인에 넣으면    CASE 가 NULL 로 떨어져 아무에게도 안 간다
 * 설정 조인을 건너뛰어야 할 것을 빠뜨리면  꺼 둔 사람에게도 전부 간다
 * </pre>
 */
@DisplayName("AlertRecorder")
class AlertRecorderTest {

    private static final long TANK_ID = 3L;

    private AlertRepository alertRepository;
    private AlertDeliveryRepository deliveryRepository;
    private AlertRecorder recorder;

    @BeforeEach
    void setUp() {
        alertRepository = mock(AlertRepository.class);
        deliveryRepository = mock(AlertDeliveryRepository.class);
        recorder = new AlertRecorder(alertRepository, deliveryRepository);

        // alertId 는 DB 가 채우는 값이라 setter 가 없다. 배달이 그 id 를 받아야 하므로
        // null 로 두면 이 테스트가 아무것도 증명하지 못한다.
        when(alertRepository.save(any(Alert.class))).thenAnswer(call -> {
            Alert alert = call.getArgument(0);
            ReflectionTestUtils.setField(alert, "alertId", 99L);
            return alert;
        });
    }

    @Test
    @DisplayName("끌 수 있는 종류는 설정을 건 fan-out 으로 간다")
    void configurableUsesSettingAwareFanOut() {
        recorder.record(수온경보(), PushType.TEMPERATURE);

        verify(deliveryRepository).fanOut(99L, TANK_ID, PushType.TEMPERATURE);
        verify(deliveryRepository, never()).fanOutToAllMembers(anyLong(), anyLong());
    }

    @Test
    @DisplayName("🔴 끌 수 없는 종류는 설정을 보지 않고 전원에게 간다 — CASE 에 넣으면 0명이 된다")
    void nonConfigurableGoesToAllMembers() {
        recorder.record(기기경보(), PushType.DEVICE_OFFLINE);

        verify(deliveryRepository).fanOutToAllMembers(99L, TANK_ID);
        verify(deliveryRepository, never()).fanOut(anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("PushType 을 정할 수 없어도 배달을 삼키지 않는다 — fail-open")
    void unknownPushTypeStillDelivers() {
        recorder.record(수온경보(), null);

        verify(deliveryRepository).fanOutToAllMembers(99L, TANK_ID);
    }

    @Test
    @DisplayName("저장이 먼저다 — 배달은 그 행의 id 를 받는다")
    void returnsSavedRowWithId() {
        Alert saved = recorder.record(수온경보(), PushType.TEMPERATURE);

        assertThat(saved.getAlertId()).isEqualTo(99L);
        verify(deliveryRepository).fanOut(eq(99L), anyLong(), any());
    }

    private static Alert 수온경보() {
        return Alert.waterQuality(TANK_ID, SensorType.TEMPERATURE, Severity.CRITICAL,
                Stage.DANGER, null, "28.0℃", LocalDateTime.now(), null, null);
    }

    private static Alert 기기경보() {
        return Alert.device(TANK_ID, Severity.WARNING, Stage.CAUTION,
                "기기 연결을 확인해 주세요", LocalDateTime.now());
    }
}
