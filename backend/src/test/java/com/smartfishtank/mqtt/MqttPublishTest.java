package com.smartfishtank.mqtt;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * publish() 검증. 가짜 급여기(raspi_e205)가 구독, MqttClientManager(backend_e205)가 발행 —
 * 두 계정을 나눠 쓰므로 ACL 정합성까지 함께 검증.
 * 사전 조건: ACL 브로커 mqtt-local 기동.
 */
class MqttPublishTest {

    private static final String BROKER_URI = "tcp://localhost:1883";
    private static final String LOCAL_PW = "localdev";

    @Test
    void 발행_메시지_브로커_전달() throws Exception {
        MqttClient fakeFeeder = new MqttClient(BROKER_URI, MqttClient.generateClientId(), new MemoryPersistence());

        // 콜백은 Paho 스레드 — 값 전달용 AtomicReference + 도착 신호용 Latch
        CountDownLatch received = new CountDownLatch(1);
        AtomicReference<String> payloadHolder = new AtomicReference<>();

        MqttProperties properties =
                new MqttProperties("localhost", 1883, "backend_e205", LOCAL_PW, "be-e205-test", true);
        // 핸들러 서비스는 전부 null — 이 테스트는 수신 분기를 타지 않으므로 쓰이지 않는다.
        // messageArrived 는 토픽이 일치하는 분기에서만 서비스를 호출하기 때문에 NPE 도 안 난다.
        MqttClientManager manager = new MqttClientManager(properties, null, null, null, null, null);

        try {
            MqttConnectOptions options = new MqttConnectOptions();
            options.setCleanSession(true);
            options.setConnectionTimeout(3);
            options.setUserName("raspi_e205");
            options.setPassword(LOCAL_PW.toCharArray());

            fakeFeeder.connect(options);

            // 구독이 발행보다 먼저 — 구독 전 메시지는 유실
            fakeFeeder.subscribe(MqttTopics.feederCommand(), (topic, message) -> {
                payloadHolder.set(new String(message.getPayload(), StandardCharsets.UTF_8));
                received.countDown();
            });

            manager.start();   // @PostConstruct 미동작(Spring 없음) → 직접 호출
            String payload = """
                    {"commandId":"test-0001","type":"FEED_NOW","amountG":5}""";
            manager.publish(MqttTopics.feederCommand(), payload, false);   // 명령은 retain 금지

            boolean arrived = received.await(3, TimeUnit.SECONDS);
            assertThat(arrived).isTrue();
            assertThat(payloadHolder.get()).isEqualTo(payload);
        } finally {
            manager.stop();
            if (fakeFeeder.isConnected()) {
                fakeFeeder.disconnect();   // 연결 중 close() 시 예외
            }
            fakeFeeder.close();
        }
    }

    /** 미연결 가드 검증. start() 미호출 → client null. 브로커 없이도 통과. */
    @Test
    void 미연결_상태_발행_실패() {
        MqttProperties properties = new MqttProperties("localhost", 1883, "", "", "be-e205-test-guard", false);
        // 핸들러 서비스는 전부 null — 이 테스트는 수신 분기를 타지 않으므로 쓰이지 않는다.
        // messageArrived 는 토픽이 일치하는 분기에서만 서비스를 호출하기 때문에 NPE 도 안 난다.
        MqttClientManager manager = new MqttClientManager(properties, null, null, null, null, null);

        assertThatThrownBy(() -> manager.publish(MqttTopics.feederCommand(), "{}", false))
                .isInstanceOf(MqttException.class)
                // 상수 short, getReasonCode() int — 캐스팅 없으면 equals false
                .hasFieldOrPropertyWithValue("reasonCode", (int) MqttException.REASON_CODE_CLIENT_NOT_CONNECTED);
    }
}
