package com.smartfishtank.control;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.control.repository.ActuatorRepository;
import com.smartfishtank.control.service.FeederInboundService;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.service.AlertNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MQTT 수신 핸들러. Mockito 만 쓰므로 DB·브로커가 필요 없다.
 *
 * <p>이 테스트의 핵심 목적은 <b>"어떤 입력에도 예외가 밖으로 나가지 않는다"</b> 를 고정하는 것이다.
 * 예외가 새면 Paho 콜백 스레드가 죽어 급여뿐 아니라 telemetry·ai·heartbeat 수신까지 전부 멈춘다.
 *
 * <p>🔴 <b>이력 적재는 더 이상 검증하지 않는다</b>({@code S15P11E205-249}).
 * {@code actuator_event} 저장과 {@code FeederResultMapper} 를 제거했고, 대신
 * <b>급여 결과를 푸시로 알린다.</b> 그래서 옛 테스트의 "저장했나" 검증이
 * "알림을 보냈나" 로 바뀌었다.
 */
class FeederInboundServiceTest {

    private ActuatorRepository actuatorRepository;
    private AlertNotifier alertNotifier;
    private FeederInboundService service;

    @BeforeEach
    void setUp() {
        actuatorRepository = mock(ActuatorRepository.class);
        alertNotifier = mock(AlertNotifier.class);
        // 🔴 new ObjectMapper() 를 쓰면 안 된다. 순정 매퍼는 FAIL_ON_UNKNOWN_PROPERTIES 가 true 라
        //    모르는 필드에서 파싱이 깨진다 — 실제로 이 테스트를 처음 짤 때 그 함정에 걸렸다.
        //    Jackson2ObjectMapperBuilder 는 Boot 의 JacksonAutoConfiguration 이 쓰는 것과 같은 빌더라
        //    스프링 컨텍스트 없이도 "실제 주입되는 매퍼와 같은 설정" 이 된다
        //    (ai/JetsonPayloadParsingTest 가 같은 이유로 같은 방식을 쓴다).
        ObjectMapper bootMapper = Jackson2ObjectMapperBuilder.json().build();
        service = new FeederInboundService(bootMapper, actuatorRepository, alertNotifier);
    }

    private Actuator feeder() {
        return new Actuator(7L, 1L, ActuatorType.FEEDER, "급여기", ActuatorState.UNKNOWN,
                null, LocalDateTime.now(), LocalDateTime.now());
    }

    private void givenFeederExists() {
        when(actuatorRepository.findByTankIdAndType(1L, ActuatorType.FEEDER))
                .thenReturn(Optional.of(feeder()));
    }

    private AlertNotification captureNotification() {
        ArgumentCaptor<AlertNotification> sent = ArgumentCaptor.forClass(AlertNotification.class);
        verify(alertNotifier).notifyTankMembers(sent.capture());
        return sent.getValue();
    }

    // =====================================================================
    // 1. 예외 격리 — 이 절이 이 클래스의 존재 이유다
    // =====================================================================

    @Test
    @DisplayName("깨진 JSON 이 와도 예외가 밖으로 나가지 않는다")
    void doesNotThrowOnMalformedJson() {
        // 이게 통과하지 않으면 운영에서 MQTT 수신이 통째로 멈춘다.
        assertThatCode(() -> service.handleResult("{not json"))
                .doesNotThrowAnyException();
        assertThatCode(() -> service.handleStatus("<<>>"))
                .doesNotThrowAnyException();

        verify(alertNotifier, never()).notifyTankMembers(any());
    }

    @Test
    @DisplayName("🔴 알림 발송이 터져도 예외가 밖으로 나가지 않는다 — 수신 스레드를 잃을 수 없다")
    void doesNotThrowWhenNotifierFails() {
        givenFeederExists();
        doThrow(new RuntimeException("FCM down"))
                .when(alertNotifier).notifyTankMembers(any());

        assertThatCode(() -> service.handleResult("{\"commandId\":12,\"status\":\"SUCCESS\"}"))
                .doesNotThrowAnyException();

        // 알림이 실패해도 상태 갱신은 계속돼야 한다.
        verify(actuatorRepository).save(any(Actuator.class));
    }

    @Test
    @DisplayName("모르는 필드가 섞여 있어도 파싱된다 — HW payload 가 미확정이라 필수 성질이다")
    void toleratesUnknownFields() {
        givenFeederExists();

        assertThatCode(() -> service.handleResult(
                "{\"commandId\":12,\"status\":\"SUCCESS\",\"somethingNew\":true}"))
                .doesNotThrowAnyException();

        assertThat(captureNotification().type()).isEqualTo(NotificationType.FEEDING_DONE);
    }

    @Test
    @DisplayName("모르는 상태 문자열은 UNKNOWN 으로 두고 예외를 던지지 않는다")
    void unknownStateStringBecomesUnknown() {
        givenFeederExists();

        // ActuatorState.valueOf 를 직접 부르면 여기서 IllegalArgumentException 이 난다.
        assertThatCode(() -> service.handleStatus("{\"state\":\"JAMMED\"}"))
                .doesNotThrowAnyException();
    }

    // =====================================================================
    // 2. 급여 결과 → 푸시 (S15P11E205-249)
    // =====================================================================

    @Test
    @DisplayName("SUCCESS 면 FEEDING_DONE 을 발송한다")
    void successSendsFeedingDone() {
        givenFeederExists();

        service.handleResult("{\"commandId\":12,\"status\":\"SUCCESS\"}");

        AlertNotification sent = captureNotification();
        assertThat(sent.type()).isEqualTo(NotificationType.FEEDING_DONE);
        assertThat(sent.title()).isEqualTo("급여 완료");
        assertThat(sent.body()).contains("급여가 완료됐어요");
        assertThat(sent.tankId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("🔴 SUCCESS 가 아니면 전부 FEEDING_FAILED 다 — 모르는 값을 성공으로 오인하지 않는다")
    void unknownStatusSendsFeedingFailed() {
        givenFeederExists();

        service.handleResult("{\"commandId\":12,\"status\":\"TIMEOUT\"}");

        AlertNotification sent = captureNotification();
        assertThat(sent.type()).isEqualTo(NotificationType.FEEDING_FAILED);
        assertThat(sent.title()).isEqualTo("급여 실패");
    }

    @Test
    @DisplayName("알림에 alertId 가 없다 — 급여는 alert 행을 만들지 않는다")
    void notificationHasNoAlertId() {
        givenFeederExists();

        service.handleResult("{\"commandId\":12,\"status\":\"SUCCESS\"}");

        // FE 가 알림을 탭했을 때 상세로 갈 대상이 없다. 알림함으로 보내야 한다.
        assertThat(captureNotification().alertId()).isNull();
    }

    // =====================================================================
    // 3. 장치 상태
    // =====================================================================

    @Test
    @DisplayName("결과를 받으면 급여기 상태가 OFF 로 바뀐다")
    void turnsFeederOffAfterResult() {
        givenFeederExists();

        service.handleResult("{\"commandId\":12,\"status\":\"SUCCESS\"}");

        ArgumentCaptor<Actuator> saved = ArgumentCaptor.forClass(Actuator.class);
        verify(actuatorRepository).save(saved.capture());
        assertThat(saved.getValue().getCurrentState()).isEqualTo(ActuatorState.OFF);
    }

    @Test
    @DisplayName("급여기 행이 없어도 알림은 나가고 예외는 안 난다")
    void notifiesEvenWhenFeederRowMissing() {
        when(actuatorRepository.findByTankIdAndType(1L, ActuatorType.FEEDER))
                .thenReturn(Optional.empty());

        assertThatCode(() -> service.handleResult("{\"commandId\":12,\"status\":\"SUCCESS\"}"))
                .doesNotThrowAnyException();

        // 급여는 실제로 일어났다. actuator 행이 없는 것은 우리 시드 문제이고
        // 그것 때문에 사용자에게 알리지 않을 이유가 없다.
        assertThat(captureNotification().type()).isEqualTo(NotificationType.FEEDING_DONE);
        verify(actuatorRepository, never()).save(any());
    }

    @Test
    @DisplayName("status/feeder 는 알림을 보내지 않고 상태만 바꾼다")
    void statusUpdatesStateWithoutNotification() {
        givenFeederExists();

        service.handleStatus("{\"state\":\"ON\",\"feedLocked\":false}");

        // retain=true 라 재시작할 때마다 같은 메시지가 다시 온다.
        // 여기서 알림을 보내면 앱을 재시작할 때마다 "급여 완료" 가 다시 나간다.
        verify(alertNotifier, never()).notifyTankMembers(any());

        ArgumentCaptor<Actuator> saved = ArgumentCaptor.forClass(Actuator.class);
        verify(actuatorRepository).save(saved.capture());
        assertThat(saved.getValue().getCurrentState()).isEqualTo(ActuatorState.ON);
    }
}
