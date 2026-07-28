package com.smartfishtank.mqtt;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 토픽 오타 검출용. MQTT 는 토픽이 틀려도 예외가 없어 이 테스트가 유일한 방어선.
 * 기대값은 BASE 조합이 아닌 완전한 리터럴 — 같은 재료를 쓰면 검증 불가.
 */
class MqttTopicsTest {

    @Test
    void 토픽_계약_문자열_고정() {
        assertThat(MqttTopics.commandResult())
                .isEqualTo("smartfishtank/e205/commands/result");

        assertThat(MqttTopics.feederStatus())
                .isEqualTo("smartfishtank/e205/status/feeder");

        assertThat(MqttTopics.feederCommand())
                .isEqualTo("smartfishtank/e205/commands/feeder");

        assertThat(MqttTopics.feederSchedules())
                .isEqualTo("smartfishtank/e205/config/feeder/schedules");
    }
}
