package com.smartfishtank.mqtt;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * MQTT 설정값 바인딩 (prefix {@code mqtt}). 값은 application.yml → .env 로 주입된다.
 */
@ConfigurationProperties(prefix = "mqtt")
public record MqttProperties(
        String host,
        int port,
        String username,
        String password,
        String clientId,
        boolean enabled   // 브로커 없는 환경에서 연결을 끄는 게이트
) {

    public String brokerUrl() {
        return "tcp://" + host + ":" + port;
    }
}
