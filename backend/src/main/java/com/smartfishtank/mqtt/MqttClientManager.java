package com.smartfishtank.mqtt;

import com.smartfishtank.actuator.mqtt.ActuatorTopics;
import com.smartfishtank.actuator.service.ActuatorStateService;
import com.smartfishtank.ai.service.HeartbeatService;
import com.smartfishtank.ai.service.VisionService;
import com.smartfishtank.control.service.FeederInboundService;
import com.smartfishtank.sensor.service.TelemetryService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * MQTT 브로커 상주 연결 관리.
 * 부팅 시 connect(ApplicationReadyEvent), 종료 시 disconnect(@PreDestroy).
 * mqtt.enabled=false 면 연결을 시도하지 않는다(브로커 없는 환경 보호).
 */
@Slf4j
@Component
public class MqttClientManager implements MqttCallbackExtended {

    private final MqttProperties properties;
    private final TelemetryService telemetryService;
    private final VisionService visionService;
    private final HeartbeatService heartbeatService;
    private final FeederInboundService feederInboundService;
    private final ActuatorStateService actuatorStateService;
    private MqttClient client;

    // 수신 방향은 단방향이다 — 여기 주입되는 핸들러 서비스들은 이 클래스를 쓰지 않는다.
    //
    // 발행은 S15P11E205-195 에서 생겼지만 순환이 되지 않았다.
    // FeederCommandService(발행) → MqttClientManager → FeederInboundService(수신) 로
    // 클래스가 나뉘어 고리가 닫히지 않는다. 한 클래스가 발행과 수신을 겸하게 되면
    // 그때는 이벤트로 끊어야 한다.
    public MqttClientManager(MqttProperties properties, TelemetryService telemetryService,
                             VisionService visionService, HeartbeatService heartbeatService,
                             FeederInboundService feederInboundService,
                             ActuatorStateService actuatorStateService) {
        this.properties = properties;
        this.telemetryService = telemetryService;
        this.visionService = visionService;
        this.heartbeatService = heartbeatService;
        this.feederInboundService = feederInboundService;
        this.actuatorStateService = actuatorStateService;
    }

    // 🔴 @PostConstruct 로 되돌리지 마라. 컨텍스트 refresh 중에 구독이 걸리면 이렇게 된다:
    //
    //   ① 구독하는 순간 브로커가 retain=true telemetry 를 즉시 배달한다
    //   ② Paho 콜백 스레드가 saveAll → SimpleJpaRepository 가 @Transactional 이라
    //      transactionManager 빈을 지연 초기화하려 한다
    //   ③ 그런데 그 싱글톤 락은 main 스레드가 컨텍스트를 refresh 하며 잡고 있다
    //
    // 실측(2026-07-30) — 앱을 끈 뒤 retained 를 먼저 심고 기동하면
    // "Obtaining singleton bean 'transactionManager' in thread MQTT Call:...
    //  while other thread holds singleton lock" 경고가 매번 5건 재현된다(로컬 2/2, 운영 1/1).
    //
    // ⚠️ 다만 이 경쟁이 실제 장애를 일으킨 적은 아직 없다. 운영 02:03 에도 경고 5건이 났지만
    //    콜백 스레드가 락을 따내 INSERT 3건을 정상 완료했다. 당시 telemetry 가 멈춘 진짜 원인은
    //    Pico 와이파이가 꺼져 발행이 없었던 것이고, 이 락 경쟁과는 무관한 별건이다.
    //    즉 이건 "터진 버그"가 아니라 잠재 결함이다 — 그래도 고쳐야 하는 이유는,
    //    Paho 콜백이 단일 스레드라서 한 번 지면 이후 모든 메시지가 영구히 처리되지 않기 때문이다.
    //
    // ApplicationReadyEvent 는 모든 싱글톤 초기화가 끝난 뒤에 발생하므로
    // 콜백이 지연 초기화를 유발할 일 자체가 없다. 경쟁이 사라지는 것이 요점이다.
    // (@PreDestroy 는 그대로 둔다 — 종료 시점은 문제가 없다.)
    @EventListener(ApplicationReadyEvent.class)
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
        //
        // ai · heartbeat 는 AI MR(!22)이 서비스만 넣고 구독 배선을 남겨둔 것이다
        // (같은 파일을 이 브랜치가 수정 중이라 충돌을 피해 후속으로 미뤘다).
        // 이 두 줄이 있어야 vision_result 에 실제로 데이터가 쌓이기 시작한다.
        //
        // device/cooler · device/air · device/water-pump 는 HW 자동제어 장치 상태다(S15P11E205-231).
        // 토픽 문자열은 ActuatorTopics 가 소유한다 — 여기에 리터럴을 늘어놓지 않는 이유는
        // 토픽↔장치 매핑이 한 곳에만 있어야 하기 때문이다(MqttTopicsTest 가 못 지키는 영역이라
        // ActuatorTopicsTest 가 완전 리터럴로 고정한다).
        //
        // ⚠️ retain=true 라 구독하는 순간 3건이 즉시 배달되고 그 콜백이 DB 를 쓴다.
        //    위 @PostConstruct 금지 사유가 이 토픽들에도 그대로 적용된다.
        //
        // ⚠️ EC2 aclfile 에는 backend_e205 의 device/* 읽기 권한이 아직 없다(HW팀 소유).
        //    그래서 운영에서는 구독 로그만 찍히고 메시지가 오지 않는다 — 코드 문제가 아니다.
        //    infra/mosquitto/acl 의 "[EC2 요청 필요]" 블록 참조.
        List<String> topics = new ArrayList<>(List.of(
                MqttTopics.commandResult(), MqttTopics.feederStatus(), MqttTopics.telemetry(),
                MqttTopics.ai(), MqttTopics.heartbeat()));
        topics.addAll(ActuatorTopics.deviceStateTopics());

        for (String topic : topics) {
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
        // 분기는 서로 배타적이라(토픽 하나당 하나) 이 try 하나가 모든 분기를 덮는다.
        // 분기마다 try 를 또 두면 중복이고, 어느 핸들러가 터졌는지는 아래 로그의 topic 으로 식별된다.
        try {
            if (MqttTopics.telemetry().equals(topic)) {
                telemetryService.handle(payload, message.isRetained());
            } else if (MqttTopics.ai().equals(topic)) {
                visionService.handle(payload);
            } else if (MqttTopics.heartbeat().equals(topic)) {
                heartbeatService.handle(payload);
            } else if (MqttTopics.commandResult().equals(topic)) {
                feederInboundService.handleResult(payload);
            } else if (MqttTopics.feederStatus().equals(topic)) {
                // retain=true 라 구독 직후와 앱 재시작 때마다 옛 메시지가 다시 들어온다.
                // 핸들러가 이벤트를 남기지 않고 상태만 맞추는 이유다.
                feederInboundService.handleStatus(payload);
            } else if (ActuatorTopics.isDeviceState(topic)) {
                // 토픽 3개를 else-if 3개로 펼치지 않는다 — 어느 장치인지는 핸들러가 판정한다.
                // feederStatus 와 같은 이유로 retain 재전송이 잦지만, 여기도 이벤트를 남기지 않고
                // 상태만 맞추므로 중복 수신이 문제가 되지 않는다(같은 값이면 UPDATE 도 생략한다).
                actuatorStateService.handle(topic, payload);
            }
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
