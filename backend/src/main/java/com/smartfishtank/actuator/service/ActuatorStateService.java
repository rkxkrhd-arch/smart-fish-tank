package com.smartfishtank.actuator.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.actuator.dto.DeviceStatePayload;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.actuator.mqtt.ActuatorTopics;
import com.smartfishtank.actuator.repository.ActuatorStatusRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * 하드웨어 자동제어 장치 상태 한 건을 받아 {@code actuator} 행에 반영한다.
 *
 * <h2>🔴 배선 지점 — 이 클래스는 아직 아무에게도 호출되지 않는다</h2>
 *
 * {@code MqttClientManager} 는 S15P11E205-195(급여) 소유라 이 티켓이 고치지 않는다.
 * -195 가 머지된 뒤 통합 담당이 아래 두 곳만 붙이면 된다.
 *
 * <pre>
 * ① 구독 목록 (MqttClientManager.connectComplete 의 for 문 토픽 목록)
 *      ActuatorTopics.deviceStateTopics() 의 3개를 추가한다. 구독 QoS 는 1.
 *        smartfishtank/e205/device/cooler
 *        smartfishtank/e205/device/air
 *        smartfishtank/e205/device/water-pump
 *
 * ② 분기 (MqttClientManager.messageArrived 의 else-if 사슬 끝)
 *      }} else if (ActuatorTopics.isDeviceState(topic)) {{
 *          actuatorStateService.handle(topic, payload);
 *      }}
 *      + 필드/생성자 주입 한 줄씩.
 * </pre>
 *
 * 토픽 3개를 {@code else if} 3개로 펼치지 말 것 — 재적용할 텍스트가 커져 충돌 해소가 어려워진다.
 *
 * <p><b>구독 시점을 {@code @PostConstruct} 로 옮기지 마라.</b> 이 토픽들은 {@code retain=true} 라
 * <b>구독하는 순간 3건이 즉시 배달되고 그 콜백이 DB 를 쓴다.</b> 컨텍스트 refresh 중이면
 * {@code transactionManager} 싱글톤 락을 두고 main 스레드와 경쟁한다
 * ({@code MqttClientManager} 상단 주석의 실측 참조). 현재의 {@code ApplicationReadyEvent} 가 그 방어다.
 *
 * <p><b>EC2 브로커에서는 아직 이 메시지가 오지 않는다.</b> aclfile 에 {@code backend_e205} 의
 * {@code device/*} 읽기 권한이 없기 때문이다. aclfile 은 HW 팀 소유라 우리가 못 고친다 —
 * 요청은 별도로 진행 중이고, 그때까지 검증은 로컬 {@code mqtt-local} 왕복으로 한다
 * ({@code infra/mosquitto/acl} 주석 참조).
 *
 * <h2>이 클래스는 예외를 밖으로 내보내지 않는다</h2>
 *
 * 호출자가 Paho 수신 스레드이기 때문이다. 거기서 예외가 escape 하면 클라이언트가 연결을 끊고
 * 재연결·재구독·재실패를 반복하며, 증상이 "조용히 멈춤" 이라 원인 추적이 매우 어렵다.
 * {@code TelemetryService} 와 같은 규율이다 — <b>예상되는 실패는 스스로 삼키고 원문을 로그에 남긴다.</b>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ActuatorStateService {

    /**
     * 데모 어항. {@code device/*} 토픽에는 어항 식별자가 없고 payload 에도 없다
     * ({@code {"state":"ON"}} 이 전부). 토픽 네임스페이스가 {@code e205} 하나로 고정이라 상수화한다.
     *
     * <p>{@code TelemetryService.DEMO_TANK_ID} 와 같은 근거·같은 값이다. 어항이 여러 개가 되면
     * 두 곳을 함께 고쳐야 한다 — 그때는 토픽이나 payload 에 어항 식별자가 생겨야 한다.
     */
    private static final long DEMO_TANK_ID = 1L;

    private final ObjectMapper objectMapper;
    private final ActuatorStatusRepository actuatorRepository;

    /**
     * 장치 상태 메시지 한 건을 처리한다.
     *
     * <p>흐름: 토픽 → 장치 종류 → JSON 파싱 → 상태 해석 → 행 갱신. 어느 단계든 실패하면
     * <b>기존 상태를 그대로 두고</b> 로그만 남긴다. 쓰레기 한 건 때문에 멀쩡한 마지막 상태를
     * {@code UNKNOWN} 으로 덮는 것이 더 나쁘기 때문이다.
     *
     * <p><b>{@code retained} 를 인자로 받지 않는다.</b> {@code TelemetryService} 는 retained 를
     * 알림 판정에서 제외하지만, 여기서는 retained 가 <b>바로 우리가 원하는 값</b>이다 —
     * 구독하는 순간 브로커가 보관한 마지막 상태를 즉시 주는 것이 이 기능의 핵심이다.
     *
     * @param topic   수신 토픽. {@link ActuatorTopics} 가 아는 것이어야 한다
     * @param payload UTF-8 로 디코딩된 원문
     */
    // 🔴 @Transactional 을 붙이지 마라.
    //
    //   여기서 DataIntegrityViolationException 을 잡아도, 메서드가 반환될 때 트랜잭션
    //   매니저가 이미 rollback-only 로 표시된 트랜잭션을 커밋하려다
    //   UnexpectedRollbackException 을 던진다. 잡았는데도 예외가 밖으로 나가는 종류다
    //   (TelemetryService 주석의 2026-07-30 재현 기록 참조).
    //
    //   붙이지 않아도 원자성은 지켜진다 — SimpleJpaRepository.save 자체가 @Transactional 이라
    //   한 행 UPDATE 가 한 트랜잭션으로 들어가고, 바깥 트랜잭션이 없으니 rollback-only 가
    //   전파될 곳도 없다. 이 메서드는 행 하나만 건드리므로 더 넓은 원자성이 필요하지 않다.
    public void handle(String topic, String payload) {

        ActuatorType type = ActuatorTopics.resolve(topic);
        if (type == null) {
            // 배선이 계약에 없는 토픽을 흘려보냈다는 뜻이다. 조용히 넘기면 영영 모른다.
            log.warn("[actuator] 알 수 없는 토픽 — 무시: {}", topic);
            return;
        }

        Optional<ActuatorState> parsed = parseState(payload);
        if (parsed.isEmpty()) {
            return;   // parseState 가 이미 원문을 로그에 남겼다
        }
        ActuatorState newState = parsed.get();

        Optional<Actuator> found = actuatorRepository.findByTankIdAndType(DEMO_TANK_ID, type);
        if (found.isEmpty()) {
            // 시드가 있어야 정상이다(V20260802_231). 행을 만들지 않는 이유는
            // 오타 난 토픽 하나가 유령 장치를 만들어 내는 것을 막기 위해서다.
            log.warn("[actuator] 대상 행이 없다 — 시드 확인 필요: tankId={} type={}", DEMO_TANK_ID, type);
            return;
        }

        Actuator actuator = found.get();

        // 시각 기준은 UTC 다. 컬럼이 DATETIME(3) 이라 타임존을 담지 못하므로 코드로 강제한다.
        // sensor_reading.received_at 과 같은 기준이어야 두 테이블을 나란히 볼 수 있다.
        //
        // 💡 기기 시계를 쓰지 않는 것이 중요하다 — Pico 는 약 9시간 미래를 가리킨다.
        //    payload 에 시각이 없는 것이 여기서는 오히려 다행이다.
        if (!actuator.changeState(newState, LocalDateTime.now(ZoneOffset.UTC))) {
            // retain 재전송·QoS 1 중복으로 같은 값이 자주 온다. 5초 주기가 아니어도
            // 재연결마다 3건씩 들어오므로 INFO 로 두면 로그가 지저분해진다.
            log.debug("[actuator] 상태 동일 — 갱신 생략: type={} state={}", type, newState);
            return;
        }

        actuatorRepository.save(actuator);
        log.info("[actuator] 상태 갱신: type={} state={}", type, newState);
    }

    /**
     * payload 에서 상태를 꺼낸다. <b>실패를 삼키고 {@link Optional#empty()} 를 돌려준다.</b>
     *
     * <p>던지면 Paho 콜백까지 올라가 연결이 끊긴다. 삼키는 대신 원문을 로그에 남겨
     * 진단 가능성을 확보한다 — {@code TelemetryService.parse} 와 같은 방식이다.
     */
    private Optional<ActuatorState> parseState(String payload) {
        DeviceStatePayload parsed;
        try {
            parsed = objectMapper.readValue(payload, DeviceStatePayload.class);
        } catch (JsonProcessingException e) {
            // SLF4J 규약 — 예외는 플레이스홀더 없이 마지막 인자로 넘겨야 스택트레이스가 찍힌다.
            log.warn("[actuator] 파싱 실패 — 메시지 폐기: {}", payload, e);
            return Optional.empty();
        }

        Optional<ActuatorState> state = parsed.toState();
        if (state.isEmpty()) {
            // JSON 은 멀쩡한데 state 값이 계약 밖이다. HW 가 계약을 바꿨을 수 있으니 원문을 남긴다.
            log.warn("[actuator] 알 수 없는 state 값 — 기존 상태 유지: {}", payload);
        }
        return state;
    }
}
