package com.smartfishtank.mqtt;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * MQTT 브로커 상주 연결 관리.
 * 부팅 시 connect(@PostConstruct), 종료 시 disconnect(@PreDestroy).
 * mqtt.enabled=false 면 연결을 시도하지 않는다(브로커 없는 환경 보호).
 */
@Slf4j
@Component
public class MqttClientManager implements MqttCallbackExtended {

    private final MqttProperties properties;
    private MqttClient client;

    public MqttClientManager(MqttProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    public void start() {
        if (!properties.enabled()) {
            log.info("MQTT disabled");
            return;
        }

        try {
            client = new MqttClient(properties.brokerUrl(), properties.clientId(), new MemoryPersistence());
            // Paho 기본값 -1 = 무한 대기. 없으면 publish 가 호출 스레드를 영원히 잡는다.
            client.setTimeToWait(3000);
            client.setCallback(this);
            client.connect(buildOptions());
            log.info("[MQTT] connecting to {}", properties.brokerUrl());
        } catch (MqttException e) {
            log.error("[MQTT] connect failed", e);   // 연결 실패해도 앱은 죽이지 않는다
        }
    }

    private MqttConnectOptions buildOptions() {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setAutomaticReconnect(true);
        options.setCleanSession(true);
        options.setConnectionTimeout(3);
        // 로컬은 익명 → username 이 있을 때만 자격증명 설정
        if (!properties.username().isBlank()) {
            options.setUserName(properties.username());
            options.setPassword(properties.password().toCharArray());
        }
        return options;
    }

    // automaticReconnect 는 연결만 복구하고 구독은 복구하지 않는다 → 재연결마다 여기서 재구독.
    @Override
    public void connectComplete(boolean reconnect, String serverURI) {
        log.info("[MQTT] connected (reconnect={})", reconnect);

        // 하나씩 구독할 것. Paho 는 단건일 때만 SUBACK 0x80(ACL 거부)을 예외로 던진다.
        // ACL 누락은 토픽 단위로 발생하고 그때 연결은 멀쩡하므로, 한 토픽이 거부돼도 나머지는 계속 시도한다.
        for (String topic : List.of(MqttTopics.commandResult(), MqttTopics.feederStatus())) {
            try {
                client.subscribe(topic, 1);
                log.info("[MQTT] subscribed: {}", topic);
            } catch (MqttException e) {
                log.error("[MQTT] subscribe failed: {}", topic, e);   // 호출자가 Paho 라 던질 곳이 없다
            }
        }
    }

    /**
     * 브로커에 메시지를 발행한다. QoS 는 1 고정.
     *
     * @param topic    MqttTopics 가 만든 완전한 토픽
     * @param payload  UTF-8 로 보낼 문자열(보통 JSON)
     * @param retained 명령=false(유령 급여 방지) / 상태·설정=true
     */
    public void publish(String topic, String payload, boolean retained) throws MqttException {
        // 조용히 return 하면 호출자가 성공으로 착각한다. 반드시 던진다.
        if (client == null || !client.isConnected()) {
            log.warn("[MQTT] publish rejected (not connected): {}", topic);
            throw new MqttException(MqttException.REASON_CODE_CLIENT_NOT_CONNECTED);
        }

        MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
        message.setQos(1);
        message.setRetained(retained);

        client.publish(topic, message);   // 블로킹 — PUBACK 까지 대기(setTimeToWait 로 상한)
        log.info("[MQTT] -> {} (retained={}) : {}", topic, retained, payload);
    }

    @Override
    public void connectionLost(Throwable cause) {
        log.warn("[MQTT] connection lost", cause);
    }

    // 콜백 스레드에서 실행 — 무거운 작업 금지. 예외가 밖으로 나가면 Paho 가 연결을 종료한다.
    @Override
    public void messageArrived(String topic, MqttMessage message) throws Exception {
        log.info("[MQTT] <- {} : {}", topic, new String(message.getPayload(), StandardCharsets.UTF_8));
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
    }

    @PreDestroy
    public void stop() {
        try {
            if (client != null && client.isConnected()) {
                client.disconnect();
            }
        } catch (MqttException e) {
            log.warn("[MQTT] disconnect error", e);
        }
    }
}
