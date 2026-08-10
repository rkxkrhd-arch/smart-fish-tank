package com.smartfishtank.device.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.AlertType;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.service.AlertRecorder;
import com.smartfishtank.alert.service.AlertTitleResolver;
import com.smartfishtank.device.domain.MonitoredDevice;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.service.AlertNotifier;
import java.time.Instant;
import java.util.EnumSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("DeviceOfflineAlerts")
class DeviceOfflineAlertsTest {

    private static final long TANK = 1L;
    private static final Instant NOW = Instant.parse("2026-08-02T12:00:00.123456789Z");

    @Mock
    private AlertRecorder alertRecorder;
    @Mock
    private AlertNotifier notifier;

    @InjectMocks
    private DeviceOfflineAlerts alerts;

    private ArgumentCaptor<Alert> captureSavedAlert() {
        ArgumentCaptor<Alert> captor = ArgumentCaptor.forClass(Alert.class);
        verify(alertRecorder).record(captor.capture(), any());
        return captor;
    }

    private ArgumentCaptor<AlertNotification> captureNotification() {
        ArgumentCaptor<AlertNotification> captor =
                ArgumentCaptor.forClass(AlertNotification.class);
        verify(notifier).notifyDelivered(captor.capture());
        return captor;
    }

    private void stubSave() {
        when(alertRecorder.record(any(Alert.class), any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    @DisplayName("끊김 행은 alert_type=DEVICE 이고 센서·방향·측정값이 전부 비어 있다")
    void offline_row_shape() {
        stubSave();

        alerts.offline(TANK, EnumSet.of(MonitoredDevice.PICO), NOW);

        Alert saved = captureSavedAlert().getValue();
        assertThat(saved.getAlertType()).isEqualTo(AlertType.DEVICE);
        assertThat(saved.getSeverity()).isEqualTo(Severity.WARNING);
        assertThat(saved.getStage()).isEqualTo(Stage.CAUTION);
        // 빠뜨린 것이 아니라 이 사건에 없는 값이다. 아무거나 채우면 FE 가 엉뚱한 화면으로 간다.
        assertThat(saved.getSensorType()).isNull();
        assertThat(saved.getDirection()).isNull();
        assertThat(saved.getMeasuredValue()).isNull();
        assertThat(saved.getMeasuredAt()).isNull();
    }

    @Test
    @DisplayName("복구 행은 stage=NORMAL · severity=INFO 다 — NORMAL 이 FE 와의 회복 신호다")
    void recovered_row_shape() {
        stubSave();

        alerts.online(TANK, EnumSet.of(MonitoredDevice.PICO), NOW);

        Alert saved = captureSavedAlert().getValue();
        assertThat(saved.getAlertType()).isEqualTo(AlertType.DEVICE);
        assertThat(saved.getSeverity()).isEqualTo(Severity.INFO);
        assertThat(saved.getStage()).isEqualTo(Stage.NORMAL);
    }

    @Test
    @DisplayName("🔴 triggered_at 이 밀리초로 잘린다 — DATETIME(3) 과 payload 가 어긋나면 FE 가 맞춰볼 수 없다")
    void truncates_to_millis() {
        stubSave();

        alerts.offline(TANK, EnumSet.of(MonitoredDevice.PICO), NOW);

        assertThat(captureSavedAlert().getValue().getTriggeredAt().getNano())
                .isEqualTo(123_000_000);
        assertThat(captureNotification().getValue().triggeredAt())
                .isEqualTo(Instant.parse("2026-08-02T12:00:00.123Z"));
    }

    @Test
    @DisplayName("발송 payload 의 sensorType 은 null 이고 FE 축은 DEVICE_OFFLINE 으로 정해진다")
    void notification_axes() {
        stubSave();

        alerts.offline(TANK, EnumSet.of(MonitoredDevice.PICO), NOW);

        AlertNotification sent = captureNotification().getValue();
        assertThat(sent.type()).isEqualTo(NotificationType.DEVICE_OFFLINE);
        assertThat(sent.sensorType()).isNull();
        // sensorType 이 있으면 PushType.of 가 그쪽을 우선한다 — null 이어야 기기 축으로 간다
        assertThat(PushType.of(sent.type(), sent.sensorType())).isEqualTo(PushType.DEVICE_OFFLINE);
        assertThat(sent.extra()).containsEntry("stage", "CAUTION");
    }

    @Test
    @DisplayName("복구는 DEVICE_ONLINE 으로 나가지만 FE 축은 같은 DEVICE_OFFLINE 이다")
    void recovery_folds_to_same_push_type() {
        stubSave();

        alerts.online(TANK, EnumSet.of(MonitoredDevice.PICO), NOW);

        AlertNotification sent = captureNotification().getValue();
        assertThat(sent.type()).isEqualTo(NotificationType.DEVICE_ONLINE);
        // 타입을 나눈 것은 억제 창을 분리하기 위해서다. FE 계약값은 그대로여야 한다.
        assertThat(PushType.of(sent.type(), sent.sensorType())).isEqualTo(PushType.DEVICE_OFFLINE);
        assertThat(sent.extra()).containsEntry("stage", "NORMAL");
    }

    @Test
    @DisplayName("🔴 쿨타임을 우회하지 않는다 — 억제 창은 상태 유실 시의 2차 방어선이다")
    void never_bypasses_cooldown() {
        stubSave();

        alerts.offline(TANK, EnumSet.of(MonitoredDevice.PICO), NOW);

        // 우회 오버로드가 아니라 기본 오버로드를 부른다. 우회하면 Redis 가 날아갔을 때
        // 알림이 폭주하는 것을 막아줄 장치가 남지 않는다.
        verify(notifier).notifyDelivered(any(AlertNotification.class));
    }

    @Test
    @DisplayName("🔴 배달은 설정으로 끌 수 없는 종류로 기록된다 — CASE 에 넣으면 아무에게도 안 간다")
    void records_with_non_configurable_push_type() {
        stubSave();

        alerts.offline(TANK, EnumSet.of(MonitoredDevice.PICO), NOW);

        ArgumentCaptor<PushType> captor = ArgumentCaptor.forClass(PushType.class);
        verify(alertRecorder).record(any(Alert.class), captor.capture());

        // DEVICE_OFFLINE 이 설정 CASE 의 WHEN 목록에 없다. 설정 조인을 타면 NULL 로 떨어져
        // 배달 0명이 되고, 그건 "기기 문제는 끌 수 없다" 는 결정과 정반대다.
        // AlertRecorder 는 이 값이 userConfigurable()==false 인 것을 보고 전원 배달로 간다.
        assertThat(captor.getValue()).isEqualTo(PushType.DEVICE_OFFLINE);
        assertThat(captor.getValue().userConfigurable()).isFalse();
    }

    @Test
    @DisplayName("복구도 같은 종류로 배달된다 — 대상은 둘 다 기기다")
    void recovery_records_with_same_push_type() {
        stubSave();

        alerts.online(TANK, EnumSet.of(MonitoredDevice.PICO), NOW);

        ArgumentCaptor<PushType> captor = ArgumentCaptor.forClass(PushType.class);
        verify(alertRecorder).record(any(Alert.class), captor.capture());
        assertThat(captor.getValue()).isEqualTo(PushType.DEVICE_OFFLINE);
    }

    @Test
    @DisplayName("-189 목록 제목이 끊김과 복구를 다르게 보여준다")
    void list_titles_differ_by_stage() {
        // 이 티켓이 DEVICE 행의 생성 주체가 되면서 실제로 생기는 조합이다.
        // stage 를 보지 않으면 복구 행 제목이 "확인해 주세요" 가 되어 본문과 반대말을 한다.
        assertThat(AlertTitleResolver.resolve(AlertType.DEVICE, null, Stage.CAUTION, null))
                .isEqualTo("기기 연결을 확인해 주세요");
        assertThat(AlertTitleResolver.resolve(AlertType.DEVICE, null, Stage.NORMAL, null))
                .isEqualTo("기기 연결이 복구되었습니다");
    }
}
