package com.smartfishtank.actuator.mqtt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.actuator.repository.ActuatorStatusRepository;
import com.smartfishtank.actuator.service.ActuatorStateService;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.mqtt.MqttClientManager;
import com.smartfishtank.mqtt.MqttProperties;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 장치 상태 왕복 검증 — <b>구독 배선이 실제로 동작하는지 밟는 유일한 테스트다.</b>
 *
 * <h2>왜 이 테스트가 필요한가</h2>
 *
 * {@link ActuatorTopics} 주석에 적어 둔 대로, 브로커는 계약에 없는 토픽도 <b>구독을 허가한 뒤
 * 전달 시점에 조용히 거른다.</b> 토픽 문자열이 틀리거나 구독 목록에서 빠지거나
 * {@code messageArrived} 분기가 없어도 <b>컴파일·실행·브로커 어디에서도 신호가 없다.</b>
 *
 * <p>단위 테스트는 그 구멍을 못 막는다 —
 * {@code ActuatorTopicsTest} 는 문자열만, {@code ActuatorStateServiceTest} 는 핸들러만 덮고
 * <b>둘을 잇는 배선은 아무도 밟지 않는다.</b> 실제로 브로커를 한 번 왕복해야만 잡힌다.
 *
 * <h2>무엇이 깨지면 이 테스트가 실패하는가</h2>
 * <ul>
 *   <li>토픽 문자열 오타 ({@code water_pump} 같은 표기 실수 포함)</li>
 *   <li>{@code MqttClientManager} 구독 목록에서 {@code deviceStateTopics()} 누락</li>
 *   <li>{@code messageArrived} 의 {@code isDeviceState} 분기 누락</li>
 *   <li>ACL 에 {@code backend_e205} 의 {@code device/*} 읽기 권한 없음</li>
 * </ul>
 *
 * <h2>⚠️ 로컬 브로커 전용</h2>
 *
 * {@code localhost:1883} 의 {@code mqtt-local} 만 대상으로 한다. 실브로커에 붙이면 안 된다.
 * 다만 이 테스트가 만지는 토픽은 <b>상태 보고({@code device/*}, HW→BE)</b> 뿐이고
 * 명령 토픽({@code commands/**})은 건드리지 않는다 — 급여 명령을 발행할 경로 자체가 없다.
 *
 * <p><b>{@code retain=false} 로 발행한다.</b> 하드웨어는 이 토픽을 {@code retain=true} 로 쏘지만,
 * 여기서 retain 을 켜면 <b>테스트 값이 브로커에 영구히 남아</b> 이후 접속하는 모든 세션이
 * 가짜 상태를 진짜로 받는다. 검증에 retain 이 필요하지 않다 — 우리가 확인할 것은 배선이지
 * 브로커의 보관 기능이 아니다.
 *
 * <p>사전 조건: ACL 브로커 {@code mqtt-local} 기동. {@code MqttPublishTest} 와 같은 전제다.
 */
class DeviceStateRoundTripTest {

    private static final String BROKER_URI = "tcp://localhost:1883";
    private static final String LOCAL_PW = "localdev";

    /** 하드웨어가 쓰는 것과 같은 계정. ACL 정합성까지 함께 검증하려고 계정을 나눈다. */
    private static final String HW_ACCOUNT = "raspi_e205";

    /**
     * 🔴 완전 리터럴이다. {@code ActuatorTopics} 의 상수를 가져다 쓰면 프로덕션 코드와 같은 재료로
     * 검증하는 셈이라 오타를 그대로 복사할 뿐이다. 여기서만큼은 손으로 적은 문자열이어야 한다.
     */
    private static final String COOLER_TOPIC = "smartfishtank/e205/device/cooler";

    /**
     * 왕복 대기 상한.
     *
     * <p><b>정상 경로는 이 값에 영향받지 않는다</b> — 도착하는 순간 빠져나오므로 성공할 때는
     * 2초 안팎으로 끝난다. 이 숫자는 "느린 기계에서 얼마나 참아 줄 것인가" 만 정한다.
     *
     * <p>🔴 <b>줄이지 마라.</b> 처음엔 5초였는데 실측이 2.1초였다 — 예산의 절반을 정상 경로가
     * 써 버린 셈이다. 이 랩탑은 8세션이 동시에 돌고 MySQL 컨테이너가 여럿 떠 있어 가용 메모리가
     * 1GB 안팎까지 내려간다. Paho 의 {@code connect} 는 비동기고 구독은 {@code connectComplete}
     * 뒤에 끝나므로, 부하가 걸리면 5초를 넘기는 것이 이상하지 않다.
     *
     * <p>간헐적으로 실패하는 테스트는 없느니만 못하다 — 다음 사람이 빨간불을 보고도
     * "또 그거겠지" 하고 다시 돌려 넘기게 만들고, 그러면 진짜 회귀도 같이 묻힌다.
     */
    private static final long BUDGET_SECONDS = 30;

    @Test
    @DisplayName("HW 가 device/cooler 에 ON 을 발행하면 배선을 타고 냉각팬 행이 갱신된다")
    void 장치_상태_발행이_핸들러까지_도달한다() throws Exception {

        // 시드 직후 상태의 행. 저장까지 갔는지 보려고 save 호출을 래치로 잡는다.
        Actuator cooler = new Actuator(10L, 1L, ActuatorType.COOLING_FAN, "냉각팬",
                ActuatorState.UNKNOWN, null, LocalDateTime.now(), LocalDateTime.now());

        CountDownLatch saved = new CountDownLatch(1);
        ActuatorStatusRepository repository = mock(ActuatorStatusRepository.class);
        when(repository.findByTankIdAndType(1L, ActuatorType.COOLING_FAN)).thenReturn(Optional.of(cooler));
        doAnswer(invocation -> {
            saved.countDown();
            return invocation.getArgument(0);
        }).when(repository).save(any(Actuator.class));

        ActuatorStateService stateService = new ActuatorStateService(new ObjectMapper(), repository);

        // clientId 를 테스트 전용으로 둔다. 기본값(be-e205-dev)으로 붙으면 MQTT 규약상
        // 브로커가 같은 id 의 기존 연결을 끊어 다른 세션의 앱을 떨어뜨린다.
        MqttProperties properties =
                new MqttProperties("localhost", 1883, "backend_e205", LOCAL_PW, "be-e205-test-devstate", true);
        MqttClientManager manager =
                new MqttClientManager(properties, null, null, null, null, stateService);

        MqttClient fakeHardware = new MqttClient(BROKER_URI, MqttClient.generateClientId(), new MemoryPersistence());

        try {
            MqttConnectOptions options = new MqttConnectOptions();
            options.setCleanSession(true);
            options.setConnectionTimeout(3);
            options.setUserName(HW_ACCOUNT);
            options.setPassword(LOCAL_PW.toCharArray());
            fakeHardware.connect(options);

            manager.start();   // Spring 없음 → ApplicationReadyEvent 대신 직접 호출(여기서 구독까지 끝난다)

            // connect 가 비동기라 connectComplete(=구독)보다 발행이 먼저면 메시지가 유실된다.
            // 준비 상태를 따로 탐지할 방법이 없으므로 도착할 때까지 다시 쏜다 —
            // 상태 보고는 멱등이라(같은 값이면 저장도 생략된다) 여러 번 보내도 안전하다.
            long startedAt = System.nanoTime();
            boolean arrived = publishUntilHandled(fakeHardware, saved);
            long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;

            assertThat(arrived)
                    .as("""
                        device/cooler 메시지가 %d초 예산(실제 %dms) 안에 ActuatorStateService 까지 오지 않았다.

                        예산에 가깝게 걸렸다면 느린 기계 탓일 수 있다 — BUDGET_SECONDS 를 올려라.
                        예산을 다 쓰고 실패했다면 배선을 의심해라:
                          ① 구독 목록에 deviceStateTopics() 가 빠졌나
                          ② messageArrived 에 isDeviceState 분기가 있나
                          ③ 토픽 문자열이 정확한가
                          ④ 브로커 ACL 에 backend_e205 의 device/* read 가 있나
                             (컨테이너는 기동 시점의 acl 사본을 쓴다 — 호스트 파일만 고치면 반영되지 않는다.
                              docker exec 로 컨테이너 안 /mosquitto/config/acl 을 직접 확인할 것)"""
                            .formatted(BUDGET_SECONDS, elapsedMillis))
                    .isTrue();

            assertThat(cooler.getCurrentState())
                    .as("핸들러까지 도달했다면 상태가 ON 으로 바뀌어 있어야 한다")
                    .isEqualTo(ActuatorState.ON);
        } finally {
            manager.stop();
            if (fakeHardware.isConnected()) {
                fakeHardware.disconnect();   // 연결 중 close() 는 예외
            }
            fakeHardware.close();
        }
    }

    /**
     * 핸들러가 메시지를 처리할 때까지 재발행한다. 최대 약 5초.
     *
     * <p>실측 페이로드 그대로 쓴다 — {@code auto_control_runtime.py:135}.
     * {@code retain=false} 인 이유는 클래스 주석에 있다(공유 브로커 오염 방지).
     */
    private boolean publishUntilHandled(MqttClient hardware, CountDownLatch handled) throws Exception {
        MqttMessage message = new MqttMessage("{\"state\":\"ON\"}".getBytes(StandardCharsets.UTF_8));
        message.setQos(1);
        message.setRetained(false);

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BUDGET_SECONDS);
        while (System.nanoTime() < deadline) {
            hardware.publish(COOLER_TOPIC, message);
            if (handled.await(250, TimeUnit.MILLISECONDS)) {
                return true;
            }
        }
        return false;
    }
}
