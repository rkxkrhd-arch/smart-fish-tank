package com.smartfishtank.control;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorEvent;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.control.entity.EventResult;
import com.smartfishtank.control.repository.ActuatorEventRepository;
import com.smartfishtank.control.repository.ActuatorRepository;
import com.smartfishtank.control.service.FeederInboundService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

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
 * MQTT 수신 핸들러. Mockito 만 쓰므로 DB·브로커가 필요 없다.
 *
 * <p>이 테스트의 핵심 목적은 <b>"어떤 입력에도 예외가 밖으로 나가지 않는다"</b> 를 고정하는 것이다.
 * 예외가 새면 Paho 콜백 스레드가 죽어 급여뿐 아니라 telemetry·ai·heartbeat 수신까지 전부 멈춘다.
 */
class FeederInboundServiceTest {

    private ActuatorRepository actuatorRepository;
    private ActuatorEventRepository actuatorEventRepository;
    private FeederInboundService service;

    @BeforeEach
    void setUp() {
        actuatorRepository = mock(ActuatorRepository.class);
        actuatorEventRepository = mock(ActuatorEventRepository.class);
        // 🔴 new ObjectMapper() 를 쓰면 안 된다. 순정 매퍼는 FAIL_ON_UNKNOWN_PROPERTIES 가 true 라
        //    모르는 필드에서 파싱이 깨진다 — 실제로 이 테스트를 처음 짤 때 그 함정에 걸렸다.
        //    Jackson2ObjectMapperBuilder 는 Boot 의 JacksonAutoConfiguration 이 쓰는 것과 같은 빌더라
        //    스프링 컨텍스트 없이도 "실제 주입되는 매퍼와 같은 설정" 이 된다
        //    (ai/JetsonPayloadParsingTest 가 같은 이유로 같은 방식을 쓴다).
        ObjectMapper bootMapper = Jackson2ObjectMapperBuilder.json().build();
        service = new FeederInboundService(bootMapper, actuatorRepository, actuatorEventRepository);
    }

    private Actuator feeder() {
        return new Actuator(7L, 1L, ActuatorType.FEEDER, "급여기", ActuatorState.UNKNOWN,
                null, LocalDateTime.now(), LocalDateTime.now());
    }

    private void givenFeederExists() {
        when(actuatorRepository.findByTankIdAndType(1L, ActuatorType.FEEDER))
                .thenReturn(Optional.of(feeder()));
    }

    @Test
    @DisplayName("깨진 JSON 이 와도 예외가 밖으로 나가지 않는다")
    void doesNotThrowOnMalformedJson() {
        // 이게 통과하지 않으면 운영에서 MQTT 수신이 통째로 멈춘다.
        assertThatCode(() -> service.handleResult("{not json"))
                .doesNotThrowAnyException();
        assertThatCode(() -> service.handleStatus("<<>>"))
                .doesNotThrowAnyException();

        verify(actuatorEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("모르는 필드가 섞여 있어도 파싱된다 — HW payload 가 미확정이라 필수 성질이다")
    void toleratesUnknownFields() {
        givenFeederExists();

        assertThatCode(() -> service.handleResult(
                "{\"commandId\":12,\"status\":\"SUCCESS\",\"somethingNew\":true}"))
                .doesNotThrowAnyException();

        verify(actuatorEventRepository).save(any(ActuatorEvent.class));
    }

    @Test
    @DisplayName("급여기 행이 없으면 저장하지 않고 조용히 끝난다")
    void skipsWhenFeederMissing() {
        when(actuatorRepository.findByTankIdAndType(1L, ActuatorType.FEEDER))
                .thenReturn(Optional.empty());

        assertThatCode(() -> service.handleResult("{\"commandId\":12,\"status\":\"SUCCESS\"}"))
                .doesNotThrowAnyException();

        verify(actuatorEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("QoS1 재전송으로 UNIQUE 위반이 나도 예외가 새지 않는다")
    void swallowsDuplicateKeyViolation() {
        givenFeederExists();
        when(actuatorEventRepository.save(any(ActuatorEvent.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for key 'uq_event_cause'"));

        // 재전송은 정상 상황이다. 여기서 예외가 새면 연결이 끊긴다.
        assertThatCode(() -> service.handleResult("{\"commandId\":12,\"status\":\"SUCCESS\"}"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("결과를 저장하면 급여기 상태가 OFF 로 바뀐다")
    void turnsFeederOffAfterResult() {
        givenFeederExists();

        service.handleResult("{\"commandId\":12,\"status\":\"SUCCESS\"}");

        ArgumentCaptor<Actuator> saved = ArgumentCaptor.forClass(Actuator.class);
        verify(actuatorRepository).save(saved.capture());
        assertThat(saved.getValue().getCurrentState()).isEqualTo(ActuatorState.OFF);
    }

    @Test
    @DisplayName("모르는 status 는 FAILED 로 저장된다")
    void storesUnknownStatusAsFailed() {
        givenFeederExists();

        service.handleResult("{\"commandId\":12,\"status\":\"TIMEOUT\"}");

        ArgumentCaptor<ActuatorEvent> saved = ArgumentCaptor.forClass(ActuatorEvent.class);
        verify(actuatorEventRepository).save(saved.capture());
        assertThat(saved.getValue().getResult()).isEqualTo(EventResult.FAILED);
    }

    @Test
    @DisplayName("status/feeder 는 이벤트를 남기지 않고 상태만 바꾼다")
    void statusUpdatesStateWithoutEvent() {
        givenFeederExists();

        service.handleStatus("{\"state\":\"ON\",\"feedLocked\":false}");

        // retain=true 라 재시작할 때마다 같은 메시지가 다시 온다.
        // 이벤트를 남기면 재시작 횟수만큼 급여 이력이 부풀려진다.
        verify(actuatorEventRepository, never()).save(any());

        ArgumentCaptor<Actuator> saved = ArgumentCaptor.forClass(Actuator.class);
        verify(actuatorRepository).save(saved.capture());
        assertThat(saved.getValue().getCurrentState()).isEqualTo(ActuatorState.ON);
    }

    @Test
    @DisplayName("모르는 상태 문자열은 UNKNOWN 으로 두고 예외를 던지지 않는다")
    void unknownStateStringBecomesUnknown() {
        givenFeederExists();

        // ActuatorState.valueOf 를 직접 부르면 여기서 IllegalArgumentException 이 난다.
        assertThatCode(() -> service.handleStatus("{\"state\":\"JAMMED\"}"))
                .doesNotThrowAnyException();

        // 초기값이 UNKNOWN 이라 값이 바뀌지 않아 save 도 일어나지 않는다.
        verify(actuatorRepository, never()).save(any());
    }
}
