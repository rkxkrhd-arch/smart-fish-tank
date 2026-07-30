package com.smartfishtank.mqtt;

import com.smartfishtank.sensor.service.TelemetryService;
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
    private final TelemetryService telemetryService;
    private MqttClient client;

    // 의존 방향은 단방향이다 — TelemetryService 는 이 클래스를 쓰지 않는다.
    // 나중에 서비스가 publish 를 하게 되면 순환이 생기니, 그때는 이벤트로 끊어야 한다.
    public MqttClientManager(MqttProperties properties, TelemetryService telemetryService) {
        this.properties = properties;
        this.telemetryService = telemetryService;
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

        // ⚠️ 여기서 ACL 거부는 감지되지 않는다. 실측(mosquitto 2.1.2) 결과 브로커는 계약에 없는
        //    토픽도 SUBACK 0(허가)으로 응답하고 전달 시점에 조용히 거른다. 던져질 예외 자체가 없으니
        //    아래 catch 로 ACL 문제를 잡을 수 있다고 기대하지 말 것.
        //    증상은 "subscribed 로그는 찍히는데 messageArrived 가 안 불림" 하나뿐이다.
        //    방어선은 MqttTopicsTest(문자열 고정)와 로컬 mqtt-local 왕복 테스트뿐이다.
        //
        // 그래도 하나씩 구독한다 — 어느 토픽까지 처리됐는지 로그로 남고,
        // 한 건이 실패해도(연결 끊김 등) 나머지는 계속 시도하기 때문이다.
        // 구독 QoS 는 1 이다. 내리지 마라 — 실제 전달은 min(발행 QoS, 구독 QoS) 이므로
        // HW 가 0 으로 발행하면 어차피 0 으로 전달된다. 반대로 여기를 0 으로 내리면
        // 나중에 어떤 토픽이 QoS 1 로 확정돼도 우리가 강제로 깎아버린다.
        // 구독은 "받아들일 수 있는 최대치" 다.
        //
        // state · status/connection · ack 는 핸들러가 생긴 뒤에 추가한다.
        // 지금 넣으면 5초마다 로그만 쌓인다.
        for (String topic : List.of(MqttTopics.commandResult(), MqttTopics.feederStatus(), MqttTopics.telemetry())) {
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
        String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
        log.info("[MQTT] <- {} : {}", topic, payload);

        // 예외를 밖으로 내보내지 않는다. 이 메서드가 throws Exception 이라 던져도 컴파일은 되지만,
        // Paho 콜백에서 escape 하면 클라이언트가 연결을 끊고 재연결·재구독·재실패가 반복된다.
        // 증상이 "조용히 멈춤" 이라 원인 추적이 매우 어렵다. RuntimeException 이 아니라 Exception 을 잡는다.
        try {
            if (MqttTopics.telemetry().equals(topic)) {
                telemetryService.handle(payload, message.isRetained());
            }
            // commandResult · feederStatus 는 아직 핸들러가 없다. 위 로그만으로 둔다.
        } catch (Exception e) {
            log.error("[MQTT] 처리 실패 topic={} payload={}", topic, payload, e);
        }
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
