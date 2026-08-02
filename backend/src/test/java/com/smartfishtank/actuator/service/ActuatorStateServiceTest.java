package com.smartfishtank.actuator.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.actuator.repository.ActuatorStatusRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MQTT 로 들어온 장치 상태의 저장 규칙.
 *
 * <p>여기서 지키려는 것은 두 가지다 — <b>쓰레기 입력이 멀쩡한 상태를 덮지 않을 것</b>,
 * 그리고 <b>어떤 입력에도 예외를 밖으로 내보내지 않을 것</b>. 후자는 호출자가 Paho
 * 수신 스레드이기 때문이다. 거기서 예외가 escape 하면 연결이 끊기고 그 뒤로 아무 메시지도 오지 않는다.
 */
class ActuatorStateServiceTest {

    private static final String COOLER = "smartfishtank/e205/device/cooler";
    private static final long TANK_ID = 1L;

    private ActuatorStatusRepository repository;
    private ActuatorStateService service;

    @BeforeEach
    void setUp() {
        repository = mock(ActuatorStatusRepository.class);
        service = new ActuatorStateService(new ObjectMapper(), repository);
    }

    /** 시드된 직후의 행. 아직 아무 상태도 받지 못한 상태다. */
    private Actuator seeded(ActuatorType type, ActuatorState state) {
        return new Actuator(10L, TANK_ID, type, "테스트장치", state, null,
                LocalDateTime.of(2026, 8, 1, 0, 0), LocalDateTime.of(2026, 8, 1, 0, 0));
    }

    @Test
    @DisplayName("ON 을 받으면 해당 장치 행이 ON 으로 갱신된다")
    void 상태를_갱신한다() {
        Actuator cooler = seeded(ActuatorType.COOLING_FAN, ActuatorState.UNKNOWN);
        when(repository.findByTankIdAndType(TANK_ID, ActuatorType.COOLING_FAN))
                .thenReturn(Optional.of(cooler));

        service.handle(COOLER, "{\"state\":\"ON\"}");

        assertThat(cooler.getCurrentState()).isEqualTo(ActuatorState.ON);
        verify(repository).save(cooler);
    }

    @Test
    @DisplayName("같은 상태가 다시 오면 저장하지 않는다 — retain 재전송·QoS1 중복으로 실제로 자주 온다")
    void 같은_상태는_저장하지_않는다() {
        Actuator cooler = seeded(ActuatorType.COOLING_FAN, ActuatorState.ON);
        when(repository.findByTankIdAndType(TANK_ID, ActuatorType.COOLING_FAN))
                .thenReturn(Optional.of(cooler));

        service.handle(COOLER, "{\"state\":\"ON\"}");

        // updated_at 을 새로 찍으면 죽은 장치가 계속 살아 있는 것처럼 보인다.
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("깨진 JSON 은 기존 상태를 덮지 않는다")
    void 깨진_JSON_은_무시한다() {
        Actuator cooler = seeded(ActuatorType.COOLING_FAN, ActuatorState.ON);
        when(repository.findByTankIdAndType(TANK_ID, ActuatorType.COOLING_FAN))
                .thenReturn(Optional.of(cooler));

        service.handle(COOLER, "{\"state\":");

        assertThat(cooler.getCurrentState()).isEqualTo(ActuatorState.ON);
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("계약 밖의 state 값은 기존 상태를 덮지 않는다 — UNKNOWN 으로 지우지 않는다")
    void 모르는_state_는_무시한다() {
        Actuator cooler = seeded(ActuatorType.COOLING_FAN, ActuatorState.ON);
        when(repository.findByTankIdAndType(TANK_ID, ActuatorType.COOLING_FAN))
                .thenReturn(Optional.of(cooler));

        service.handle(COOLER, "{\"state\":\"BROKEN\"}");
        service.handle(COOLER, "{\"state\":null}");
        // HW 는 UNKNOWN 을 발행하지 않는다. 오면 계약 위반이고, 통과시키면 멀쩡한 값이 지워진다.
        service.handle(COOLER, "{\"state\":\"UNKNOWN\"}");

        assertThat(cooler.getCurrentState()).isEqualTo(ActuatorState.ON);
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("대소문자와 앞뒤 공백은 허용한다 — 의미가 같은데 거절하면 조용한 미갱신이 된다")
    void 대소문자와_공백을_허용한다() {
        Actuator cooler = seeded(ActuatorType.COOLING_FAN, ActuatorState.ON);
        when(repository.findByTankIdAndType(TANK_ID, ActuatorType.COOLING_FAN))
                .thenReturn(Optional.of(cooler));

        service.handle(COOLER, "{\"state\":\" off \"}");

        assertThat(cooler.getCurrentState()).isEqualTo(ActuatorState.OFF);
    }

    @Test
    @DisplayName("계약에 없는 토픽·null 토픽은 조용히 무시하고 예외를 던지지 않는다")
    void 알_수_없는_토픽은_예외를_던지지_않는다() {
        // Map.of 의 get(null) 은 NPE 다. 그것이 Paho 콜백 밖으로 나가면 연결이 끊긴다.
        assertThatCode(() -> service.handle(null, "{\"state\":\"ON\"}")).doesNotThrowAnyException();
        assertThatCode(() -> service.handle("smartfishtank/e205/telemetry", "{\"state\":\"ON\"}"))
                .doesNotThrowAnyException();

        verify(repository, never()).findByTankIdAndType(any(), any());
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("대상 행이 없으면 새로 만들지 않는다 — 오타 난 토픽이 유령 장치를 만들지 못하게")
    void 행이_없으면_만들지_않는다() {
        when(repository.findByTankIdAndType(TANK_ID, ActuatorType.COOLING_FAN))
                .thenReturn(Optional.empty());

        assertThatCode(() -> service.handle(COOLER, "{\"state\":\"ON\"}")).doesNotThrowAnyException();

        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("갱신 시각은 UTC 로 찍는다 — 기기 시계(약 9시간 미래)를 쓰지 않는다")
    void 갱신_시각은_UTC_다() {
        Actuator cooler = seeded(ActuatorType.COOLING_FAN, ActuatorState.UNKNOWN);
        when(repository.findByTankIdAndType(TANK_ID, ActuatorType.COOLING_FAN))
                .thenReturn(Optional.of(cooler));

        LocalDateTime before = LocalDateTime.now(java.time.ZoneOffset.UTC);
        service.handle(COOLER, "{\"state\":\"ON\"}");
        LocalDateTime after = LocalDateTime.now(java.time.ZoneOffset.UTC);

        // KST 로 찍혔다면 9시간 뒤라 이 구간을 벗어난다.
        assertThat(cooler.getUpdatedAt()).isBetween(before, after);
    }
}
