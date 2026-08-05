package com.smartfishtank.tanksetting;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.mqtt.MqttClientManager;
import com.smartfishtank.mqtt.MqttTopics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 자동제어 설정을 하드웨어로 내려보낸다. {@code smartfishtank/e205/control/config} 에 retained 발행.
 *
 * <h2>🔴 기본값이 꺼짐이다 — 켜기 전에 셋을 확인해야 한다</h2>
 *
 * {@code mqtt.control-config.enabled} 가 {@code false} 면 아무것도 하지 않고 로그만 남긴다.
 * 코드를 미리 완성해 두되 <b>받을 준비가 되기 전에는 쏘지 않는다.</b>
 *
 * <pre>
 * ① 브로커 ACL     raspi_e205   topic read  smartfishtank/e205/control/config
 *                  backend_e205 topic write smartfishtank/e205/control/config
 *                  추가 후 docker kill -s HUP smart-fish-mosquitto
 *
 * ② 펌웨어 구독     main.py 가 topics.CONTROL_CONFIG 를 subscribe 하고
 *                  control_config.apply() 를 부른다 (S15P11E205-199)
 *
 * ③ 이 플래그      MQTT_CONTROL_CONFIG_ENABLED=true
 * </pre>
 *
 * <h2>왜 플래그를 두는가 — ACL 위반은 아무 신호가 없다</h2>
 *
 * 브로커는 권한 없는 발행을 <b>조용히 버린다.</b> 예외도 오류 코드도 오지 않는다.
 * 그래서 ①②가 없는 상태로 발행을 켜 두면 <b>동작하는 것처럼 보이는데 아무 일도
 * 안 일어나는</b> 상태가 된다 — 앱은 저장 성공을 표시하고, 로그에도 발행 성공이 찍히고,
 * 기기만 모른다. 그걸 사용자가 "자동제어가 켜져 있다" 로 믿으면 어항을 방치하게 된다.
 *
 * <p>2026-08-03 실측: 브로커 retained DB 에 이 토픽의 발행 이력이 <b>0건</b>이고,
 * 펌웨어 {@code main.py} 에 {@code control_config} import 가 <b>0건</b>이다.
 * 열려 있는 하드웨어 브랜치 네 개도 전부 0건이다.
 *
 * <h2>retain=true 인 이유</h2>
 *
 * Pico 가 재부팅하면 브로커에 남은 마지막 값으로 복원한다. {@code false} 로 보내면
 * 재부팅할 때마다 펌웨어 기본값으로 돌아가 사용자의 저장값이 조용히 사라진다.
 *
 * <p>⚠️ 그 기본값이 2026-08-05 에 <b>전부 켜짐</b>으로 바뀌었다
 * ({@code control_config.py:47} {@code DEFAULT_AUTO_CONTROL} — 전에는 넷 다 {@code False}
 * "Safe first boot" 였다. S15P11E205-245 가 DB 기본값을 같은 방향으로 맞췄다).
 * 그래서 어긋나는 방향도 뒤집혔다 — 사용자가 <b>일부러 끈</b> 축이 재부팅 후 다시 켜지고,
 * 화면은 꺼져 있다고 표시한다. 값이 사라지는 것은 그대로라 {@code retain=true} 의 근거도 그대로다.
 *
 * <h2>🔴 반드시 트랜잭션 바깥에서 부른다</h2>
 *
 * {@link TankSettingService} 가 {@code afterCommit} 에서 부른다. 트랜잭션 안에 두면
 * 롤백돼도 <b>이미 나간 상태</b>가 되는데, retained 라 잘못된 값이 브로커에 영구히 남고
 * 다음 재부팅에서 Pico 가 그 값을 복원한다.
 *
 * <h2>실패를 삼킨다</h2>
 *
 * 발행이 실패해도 예외를 밖으로 내보내지 않는다. 설정 저장은 이미 커밋됐고, 여기서 던지면
 * 사용자에게 500 이 나가 <b>저장은 됐는데 실패했다고 보이는</b> 상태가 된다.
 * 대신 {@code ERROR} 로 남긴다 — retained 발행이라 다음 저장 때 자동으로 만회된다.
 *
 * <p>⚠️ 남은 설계 부채는 {@link MqttTopics#controlConfig()} 주석 참조 — 토픽에 어항
 * 식별자가 없어 어항이 2대가 되면 마지막 저장이 전체를 덮어쓴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TankSettingPublisher {

    private final MqttClientManager mqttClientManager;
    private final ObjectMapper objectMapper;

    /** ACL 과 펌웨어가 준비되기 전까지 꺼 둔다. 클래스 javadoc 의 ①②를 먼저 확인할 것. */
    @Value("${mqtt.control-config.enabled:false}")
    private boolean enabled;

    public void publishAutoControl(Long tankId, AutoControlSettings settings) {
        if (!enabled) {
            log.debug("[MQTT] 자동제어 설정 발행 생략 — mqtt.control-config.enabled=false "
                    + "(ACL·펌웨어 구독 대기): tankId={}", tankId);
            return;
        }

        try {
            // 🔴 조회 응답(TankSettingResponse)을 쓰지 않는다 — S15P11E205-249 에서 갈라졌다.
            //
            //    DB·API 는 phAmmonia 한 축이고 펌웨어는 ph·ammonia 두 키를 요구한다.
            //    ControlConfigMessage 가 그 펼치기를 담당한다. 여기서 다시 조립하지 말 것 —
            //    control_config.py:129 는 모르는 키 하나에 메시지 전체를 버린다.
            String payload = objectMapper.writeValueAsString(ControlConfigMessage.of(settings));

            mqttClientManager.publish(MqttTopics.controlConfig(), payload, true);

            log.info("[MQTT] 자동제어 설정 발행 (tankId={} payload={})", tankId, payload);
        } catch (Exception e) {
            log.error("[MQTT] 자동제어 설정 발행 실패 — 저장은 유지된다 (tankId={})", tankId, e);
        }
    }
}
