package com.smartfishtank.device.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.smartfishtank.device.domain.MonitoredDevice;
import com.smartfishtank.notification.dto.AlertMessage;
import java.util.EnumSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DeviceOfflineMessages")
class DeviceOfflineMessagesTest {

    /** {@code alert.message} 가 {@code VARCHAR(255)} 다. 넘치면 {@code Alert} 가 잘라낸다. */
    private static final int MESSAGE_MAX = 255;

    @Test
    @DisplayName("센서 모듈만 끊기면 그것만 말한다")
    void offline_pico_only() {
        AlertMessage message = DeviceOfflineMessages.offline(EnumSet.of(MonitoredDevice.PICO));

        assertThat(message.title()).isEqualTo("기기 연결 끊김");
        assertThat(message.body()).startsWith("센서 모듈이 응답하지 않습니다");
        assertThat(message.body()).doesNotContain("카메라");
    }

    @Test
    @DisplayName("카메라 모듈만 끊기면 그것만 말한다")
    void offline_jetson_only() {
        AlertMessage message = DeviceOfflineMessages.offline(EnumSet.of(MonitoredDevice.JETSON));

        assertThat(message.body()).startsWith("카메라 모듈이 응답하지 않습니다");
        assertThat(message.body()).doesNotContain("센서");
    }

    @Test
    @DisplayName("둘 다 끊기면 선언 순서대로 이어 붙인다")
    void offline_both_in_declaration_order() {
        AlertMessage message = DeviceOfflineMessages.offline(
                EnumSet.of(MonitoredDevice.JETSON, MonitoredDevice.PICO));

        // 인자 순서를 뒤집어 넣어도 EnumSet 이 선언 순서로 되돌린다.
        assertThat(message.body()).startsWith("센서 모듈·카메라 모듈이 응답하지 않습니다");
    }

    @Test
    @DisplayName("끊김 문구는 사용자가 할 행동으로 끝난다")
    void offline_body_tells_what_to_do() {
        AlertMessage message = DeviceOfflineMessages.offline(EnumSet.of(MonitoredDevice.PICO));

        // 원인이 네트워크·전원이라 앱에서 할 수 있는 일이 없다. 사실만 던지면
        // 사용자는 무엇을 해야 할지 모른 채 불안해한다.
        assertThat(message.body()).contains("확인해 주세요");
    }

    @Test
    @DisplayName("복구 문구는 끊김과 제목이 다르다 — 같으면 알림 목록에서 구분되지 않는다")
    void recovered_has_distinct_title() {
        AlertMessage offline = DeviceOfflineMessages.offline(EnumSet.of(MonitoredDevice.PICO));
        AlertMessage recovered = DeviceOfflineMessages.recovered(EnumSet.of(MonitoredDevice.PICO));

        assertThat(recovered.title()).isEqualTo("기기 연결 복구");
        assertThat(recovered.title()).isNotEqualTo(offline.title());
        assertThat(recovered.body()).isEqualTo("센서 모듈이 다시 연결되었습니다.");
    }

    @Test
    @DisplayName("가장 긴 조합도 VARCHAR(255) 안에 들어간다")
    void longest_message_fits_column() {
        AlertMessage message = DeviceOfflineMessages.offline(EnumSet.allOf(MonitoredDevice.class));

        assertThat(message.body().length()).isLessThanOrEqualTo(MESSAGE_MAX);
    }
}
