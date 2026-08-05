package com.smartfishtank.control;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.AlertType;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.service.AlertRecorder;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.control.entity.ExecutionResult;
import com.smartfishtank.control.repository.ActuatorRepository;
import com.smartfishtank.control.repository.DeviceCommandRepository;
import com.smartfishtank.control.service.FeederInboundService;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.service.AlertNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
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
 *
 * <h2>🔴 payload 를 아무거나 쓰면 안 된다 (S15P11E205-271)</h2>
 *
 * <p>{@code commandId} 가 <b>수동/예약을 가른다.</b> 그래서 테스트가 무엇을 검증하느냐에 따라
 * 써야 할 payload 가 정해져 있다 — 아무거나 쓰면 검증하려던 경로를 타지 않는다.
 *
 * <pre>
 * {@link #MANUAL}      "feed-12"    수동 — 결과를 device_command 에 적고 <b>푸시는 안 보낸다</b>
 * {@link #SCHEDULED}   "sched-0930" 예약 — 적을 명령 행이 없고 <b>푸시를 보낸다</b>
 * </pre>
 *
 * <p>즉 <b>{@code notifyDelivered} 를 검증하는 테스트는 {@code SCHEDULED} 를 써야 한다.</b>
 * 수동으로 두면 푸시가 애초에 나가지 않아 "발송을 검증하는 테스트가 발송이 없어서 실패" 한다.
 */
class FeederInboundServiceTest {

    /**
     * 수동 급여 결과. 백엔드가 보낸 {@code "feed-{command_id}"} 가 그대로 돌아온 모양이다.
     * 뒤의 {@code 12} 가 {@code device_command.command_id} 이고, 서비스는 그 행에 결과를 적는다.
     */
    private static final String MANUAL = "feed-12";
    private static final long MANUAL_COMMAND_ID = 12L;

    /**
     * 예약 급여 결과. 기기가 스스로 만든 {@code commandId} 라 {@code feed-} 로 시작하지 않는다.
     * 뒤 형식은 자유다 — 서비스는 접두사만 본다.
     */
    private static final String SCHEDULED = "sched-0930";

    private ActuatorRepository actuatorRepository;
    private DeviceCommandRepository deviceCommandRepository;
    private AlertNotifier alertNotifier;

    /**
     * {@code alert} 행을 만드는 협력자({@code S15P11E205-271}).
     *
     * <p>여기서 저장한 행이 알림함·배지·필터탭의 원천이다. 예전에는 이 단계가 없어서
     * <b>배너는 뜨는데 알림함이 비어 있었다.</b>
     */
    private AlertRecorder alertRecorder;
    private FeederInboundService service;

    @BeforeEach
    void setUp() {
        actuatorRepository = mock(ActuatorRepository.class);
        deviceCommandRepository = mock(DeviceCommandRepository.class);
        alertNotifier = mock(AlertNotifier.class);
        alertRecorder = mock(AlertRecorder.class);

        // 🔴 1 을 돌려주도록 명시한다. int 의 Mockito 기본값은 0 이고, 0 은 "이미 기록된
        //    결과(중복 배달)" 라는 뜻이라 서비스가 조기 반환한다 — 스텁을 빠뜨리면
        //    수동 경로의 모든 테스트가 "알림이 안 만들어졌다" 로 실패한다.
        when(deviceCommandRepository.updateExecutionResult(anyLong(), any(), any(), any()))
                .thenReturn(1);

        // record 는 저장된 행을 돌려준다 — alertId 가 채워져 있어야 발송이 대상을 뽑는다.
        when(alertRecorder.record(any(Alert.class), any())).thenAnswer(call -> {
            Alert alert = call.getArgument(0);
            ReflectionTestUtils.setField(alert, "alertId", 42L);
            return alert;
        });
        // 🔴 new ObjectMapper() 를 쓰면 안 된다. 순정 매퍼는 FAIL_ON_UNKNOWN_PROPERTIES 가 true 라
        //    모르는 필드에서 파싱이 깨진다 — 실제로 이 테스트를 처음 짤 때 그 함정에 걸렸다.
        //    Jackson2ObjectMapperBuilder 는 Boot 의 JacksonAutoConfiguration 이 쓰는 것과 같은 빌더라
        //    스프링 컨텍스트 없이도 "실제 주입되는 매퍼와 같은 설정" 이 된다
        //    (ai/JetsonPayloadParsingTest 가 같은 이유로 같은 방식을 쓴다).
        ObjectMapper bootMapper = Jackson2ObjectMapperBuilder.json().build();
        service = new FeederInboundService(bootMapper, actuatorRepository,
                deviceCommandRepository, alertNotifier, alertRecorder);
    }

    /** {@code {"commandId":"…","success":…}} 한 줄. 테스트마다 JSON 을 손으로 쓰면 오타가 난다. */
    private static String result(String commandId, boolean success) {
        return "{\"commandId\":\"" + commandId + "\",\"success\":" + success + "}";
    }

    private Actuator feeder() {
        return new Actuator(7L, 1L, ActuatorType.FEEDER, "급여기", ActuatorState.UNKNOWN,
                null, LocalDateTime.now(), LocalDateTime.now());
    }

    private void givenFeederExists() {
        when(actuatorRepository.findByTankIdAndType(1L, ActuatorType.FEEDER))
                .thenReturn(Optional.of(feeder()));
    }

    /**
     * 나간 푸시 한 건.
     *
     * <p>🔴 {@code notifyDelivered} 다({@code S15P11E205-271}). 예전에는
     * {@code notifyTankMembers} 였는데, 그러면 <b>목록에 보이는 사람과 푸시를 받는 사람이
     * 갈린다</b> — 배달 행에서 대상을 뽑아야 둘이 같아진다.
     */
    private AlertNotification captureNotification() {
        ArgumentCaptor<AlertNotification> sent = ArgumentCaptor.forClass(AlertNotification.class);
        verify(alertNotifier).notifyDelivered(sent.capture());
        return sent.getValue();
    }

    /** 저장된 {@code alert} 행 한 건. 알림함에 남는 것이 이것이다. */
    private Alert captureAlert() {
        ArgumentCaptor<Alert> saved = ArgumentCaptor.forClass(Alert.class);
        verify(alertRecorder).record(saved.capture(), any());
        return saved.getValue();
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

        verify(alertNotifier, never()).notifyDelivered(any());
        verify(alertRecorder, never()).record(any(), any());
    }

    @Test
    @DisplayName("🔴 알림 발송이 터져도 예외가 밖으로 나가지 않는다 — 수신 스레드를 잃을 수 없다")
    void doesNotThrowWhenNotifierFails() {
        givenFeederExists();
        doThrow(new RuntimeException("FCM down"))
                .when(alertNotifier).notifyDelivered(any());

        assertThatCode(() -> service.handleResult(result(SCHEDULED, true)))
                .doesNotThrowAnyException();

        // 알림이 실패해도 상태 갱신은 계속돼야 한다.
        verify(actuatorRepository).save(any(Actuator.class));
    }

    @Test
    @DisplayName("모르는 필드가 섞여 있어도 파싱된다 — HW payload 가 미확정이라 필수 성질이다")
    void toleratesUnknownFields() {
        givenFeederExists();

        assertThatCode(() -> service.handleResult(
                "{\"commandId\":\"" + SCHEDULED + "\",\"success\":true,\"somethingNew\":true}"))
                .doesNotThrowAnyException();

        assertThat(captureNotification().type()).isEqualTo(NotificationType.FEEDING_DONE);
    }

    // =====================================================================
    // 2. 급여 결과 → 푸시 (S15P11E205-249)
    //
    //   🔴 예약 급여만 푸시한다(S15P11E205-271). 수동은 3절을 보라.
    // =====================================================================

    @Test
    @DisplayName("success=true 면 FEEDING_DONE 을 발송한다")
    void successSendsFeedingDone() {
        givenFeederExists();

        service.handleResult(result(SCHEDULED, true));

        AlertNotification sent = captureNotification();
        assertThat(sent.type()).isEqualTo(NotificationType.FEEDING_DONE);
        assertThat(sent.title()).isEqualTo("급여 완료");
        assertThat(sent.body()).contains("급여가 완료됐어요");
        assertThat(sent.tankId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("🔴 success=false 면 FEEDING_FAILED 다 — reason 이 와도 성공으로 오인하지 않는다")
    void failureSendsFeedingFailed() {
        givenFeederExists();

        service.handleResult("{\"commandId\":\"" + SCHEDULED
                + "\",\"success\":false,\"reason\":\"SCHEDULE_NOT_CONFIGURED\"}");

        AlertNotification sent = captureNotification();
        assertThat(sent.type()).isEqualTo(NotificationType.FEEDING_FAILED);
        assertThat(sent.title()).isEqualTo("급여 실패");
    }

    @Test
    @DisplayName("🔴 success 필드가 아예 없으면 실패로 본다 — 커밋된 펌웨어는 아직 status 를 보낸다")
    void missingSuccessFieldIsFailure() {
        givenFeederExists();

        // 계약서 5장은 success 를 필수로 규정하지만 커밋된 펌웨어는 status 문자열을 보낸다
        // (main.py:479-491). 모르는 모양을 성공으로 오인하면 "급여 완료" 알림이 헛나가고
        // 사용자는 사료가 나왔다고 믿는다.
        service.handleResult("{\"commandId\":\"" + SCHEDULED + "\",\"status\":\"SUCCESS\"}");

        assertThat(captureNotification().type()).isEqualTo(NotificationType.FEEDING_FAILED);
    }

    // =====================================================================
    // 2-2. 급여 결과 → 알림함 (S15P11E205-271)
    //
    //   여태 푸시만 보내고 alert 행을 만들지 않았다. 그래서 배너는 뜨는데
    //   알림함의 급여 탭이 늘 비어 있었고, 배너를 탭하면 빈 목록으로 갔다.
    // =====================================================================

    /**
     * 🔴 이 테스트가 "배너는 오는데 목록엔 없다" 의 방어선이다.
     * 목록·배지·필터탭이 전부 {@code alert} 테이블에서 온다.
     */
    @Test
    @DisplayName("🔴 급여 결과가 alert 행으로 남는다 — 알림함에 보이려면 필수다")
    void feedResultIsRecorded() {
        givenFeederExists();

        service.handleResult(result(MANUAL, true));

        Alert saved = captureAlert();
        assertThat(saved.getAlertType()).isEqualTo(AlertType.FEEDING);
        assertThat(saved.getTankId()).isEqualTo(1L);
        assertThat(saved.getSeverity()).isEqualTo(Severity.INFO);
        assertThat(saved.getStage()).isEqualTo(Stage.NORMAL);
        assertThat(saved.getMessage()).contains("급여가 완료됐어요");
    }

    @Test
    @DisplayName("실패도 알림함에 남는다 — 등급만 다르다")
    void failureIsRecordedToo() {
        givenFeederExists();

        service.handleResult(result(MANUAL, false));

        Alert saved = captureAlert();
        assertThat(saved.getAlertType()).isEqualTo(AlertType.FEEDING);
        assertThat(saved.getSeverity()).isEqualTo(Severity.WARNING);
        assertThat(saved.getStage()).isEqualTo(Stage.CAUTION);
    }

    /**
     * 센서·방향·측정값은 이 사건에 없는 값이다. 특히 {@code measuredValue} 에 급여량을 넣고
     * 싶어지지만, 그 칸은 그래프·집계가 읽는 자리라 <b>"평균 측정값" 에 그램이 섞인다.</b>
     */
    @Test
    @DisplayName("급여 alert 는 센서·방향·측정값이 비어 있다 — 급여량을 measuredValue 에 넣지 마라")
    void feedingAlertHasNoSensorAxis() {
        givenFeederExists();

        service.handleResult(result(MANUAL, true));

        Alert saved = captureAlert();
        assertThat(saved.getSensorType()).isNull();
        assertThat(saved.getDirection()).isNull();
        assertThat(saved.getMeasuredValue()).isNull();
    }

    /**
     * 🔴 {@code PushType.FEEDING} 으로 배달해야 {@code user_notification_setting.feeding} 이
     * 적용된다. {@code null} 로 넘기면 <b>설정을 끈 사람에게도 배달된다</b>(fail-open).
     */
    @Test
    @DisplayName("PushType.FEEDING 으로 배달한다 — 급여 알림 토글이 적용되는 유일한 경로다")
    void deliversWithFeedingPushType() {
        givenFeederExists();

        service.handleResult(result(MANUAL, true));

        verify(alertRecorder).record(any(Alert.class), eq(PushType.FEEDING));
    }

    /**
     * 🔴 저장이 먼저다. 발송이 대상을 <b>배달 행에서</b> 뽑기 때문에 순서가 뒤바뀌면
     * 커밋 전 조회가 되어 <b>0명</b>이 된다({@code AlertRecorder} javadoc "부작용의 순서").
     */
    @Test
    @DisplayName("🔴 기록이 발송보다 먼저다 — 뒤집으면 받는 사람이 0명이 된다")
    void recordsBeforeSending() {
        givenFeederExists();

        service.handleResult(result(SCHEDULED, true));

        InOrder order = inOrder(alertRecorder, alertNotifier);
        order.verify(alertRecorder).record(any(Alert.class), any());
        order.verify(alertNotifier).notifyDelivered(any());
    }

    @Test
    @DisplayName("알림에 alertId 가 실린다 — 탭했을 때 그 건으로 갈 수 있어야 한다")
    void notificationCarriesAlertId() {
        givenFeederExists();

        service.handleResult(result(SCHEDULED, true));

        assertThat(captureNotification().alertId()).isEqualTo(42L);
    }

    /**
     * 저장이 실패하면 발송할 {@code alertId} 가 없다. 그때 푸시만 따로 보내면
     * <b>탭했을 때 없는 알림으로 가는</b> 상태가 된다 — 그것보다 조용히 넘기는 쪽이 낫다.
     * 수신 스레드는 어느 쪽이든 살아 있어야 한다.
     */
    @Test
    @DisplayName("🔴 alert 저장이 터져도 예외가 밖으로 나가지 않는다")
    void doesNotThrowWhenRecorderFails() {
        givenFeederExists();
        doThrow(new RuntimeException("DB down"))
                .when(alertRecorder).record(any(Alert.class), any());

        assertThatCode(() -> service.handleResult(result(SCHEDULED, true)))
                .doesNotThrowAnyException();

        verify(actuatorRepository).save(any(Actuator.class));
    }

    // =====================================================================
    // 3. 수동 / 예약 구분 (S15P11E205-271)
    //
    //   기기가 예약 실행에도 결과를 보내기 시작하면서 이 토픽에 두 종류가 섞인다.
    //   가르는 근거는 commandId 하나뿐이다.
    // =====================================================================

    /**
     * 🔴 이 테스트가 "내가 방금 누른 급여를 배너로 또 알리는" 중복의 방어선이다.
     *
     * <p>사용자는 급여 버튼을 누른 화면에서 결과를 본다({@code feed-section.tsx} 가
     * {@code GET /feed/commands/{id}} 를 폴링한다). 같은 사실을 푸시로 한 번 더 보낼 이유가 없다.
     */
    @Test
    @DisplayName("🔴 수동 급여는 푸시를 보내지 않는다 — 누른 화면이 결과를 직접 보여 준다")
    void manualFeedDoesNotPush() {
        givenFeederExists();

        service.handleResult(result(MANUAL, true));

        verify(alertNotifier, never()).notifyDelivered(any());
    }

    /**
     * 🔴 푸시를 끄는 것과 목록에서 빼는 것은 다르다. {@code record} 까지 건너뛰면
     * 알림함의 급여 탭에 <b>예약 급여만</b> 남아 하루의 절반만 보인다(사용자 결정 2026-08-05).
     */
    @Test
    @DisplayName("🔴 수동 급여도 알림함에는 남는다 — 끄는 것은 발송뿐이다")
    void manualFeedStillRecorded() {
        givenFeederExists();

        service.handleResult(result(MANUAL, true));

        assertThat(captureAlert().getAlertType()).isEqualTo(AlertType.FEEDING);
    }

    @Test
    @DisplayName("예약 급여는 푸시를 보낸다 — 화면이 없으니 알릴 방법이 이것뿐이다")
    void scheduledFeedPushes() {
        givenFeederExists();

        service.handleResult(result(SCHEDULED, true));

        assertThat(captureNotification().type()).isEqualTo(NotificationType.FEEDING_DONE);
    }

    @Test
    @DisplayName("🔴 수동 급여 결과가 device_command 에 기록된다 — 모달이 폴링하는 값이다")
    void manualResultIsPersisted() {
        givenFeederExists();

        service.handleResult(result(MANUAL, true));

        verify(deviceCommandRepository).updateExecutionResult(
                eq(MANUAL_COMMAND_ID), eq(ExecutionResult.SUCCESS), isNull(), any());
    }

    @Test
    @DisplayName("실패는 사유와 함께 기록된다 — 앱이 그 문자열로 문구를 고른다")
    void manualFailureKeepsReason() {
        givenFeederExists();

        service.handleResult("{\"commandId\":\"" + MANUAL
                + "\",\"success\":false,\"reason\":\"SCHEDULE_NOT_CONFIGURED\"}");

        verify(deviceCommandRepository).updateExecutionResult(
                eq(MANUAL_COMMAND_ID), eq(ExecutionResult.FAILED),
                eq("SCHEDULE_NOT_CONFIGURED"), any());
    }

    /**
     * 🔴 {@code commands/result} 는 QoS 1 이라 <b>같은 결과가 두 번 올 수 있다.</b>
     * 두 번째에도 알림을 만들면 알림함에 같은 급여가 두 줄 쌓인다.
     *
     * <p>0 은 리포지토리의 {@code execution_result IS NULL} 조건이 걸러 냈다는 뜻이다.
     */
    @Test
    @DisplayName("🔴 중복 배달(갱신 0건)이면 알림을 만들지 않는다 — QoS 1 은 두 번 온다")
    void duplicateDeliveryMakesNoAlert() {
        givenFeederExists();
        when(deviceCommandRepository.updateExecutionResult(anyLong(), any(), any(), any()))
                .thenReturn(0);

        service.handleResult(result(MANUAL, true));

        verify(alertRecorder, never()).record(any(), any());
        verify(alertNotifier, never()).notifyDelivered(any());
    }

    /**
     * 알림을 접더라도 장치 상태는 되돌려야 한다. 두 번째 배달이라고 급여기가
     * {@code ON} 으로 남아 있어도 되는 것은 아니다.
     */
    @Test
    @DisplayName("중복 배달이어도 급여기는 OFF 로 돌린다")
    void duplicateDeliveryStillTurnsFeederOff() {
        givenFeederExists();
        when(deviceCommandRepository.updateExecutionResult(anyLong(), any(), any(), any()))
                .thenReturn(0);

        service.handleResult(result(MANUAL, true));

        verify(actuatorRepository).save(any(Actuator.class));
    }

    @Test
    @DisplayName("예약 급여는 device_command 를 건드리지 않는다 — 적을 명령 행이 없다")
    void scheduledResultTouchesNoCommand() {
        givenFeederExists();

        service.handleResult(result(SCHEDULED, true));

        verify(deviceCommandRepository, never())
                .updateExecutionResult(anyLong(), any(), any(), any());
    }

    /**
     * 계약 위반이다. 수동으로 우기면 숫자 파싱이 터지거나 엉뚱한 행을 찾는다 —
     * 예약으로 보는 쪽이 안전하다. 증상은 "푸시가 하나 더 온다" 이고, 그건 관측된다.
     */
    @Test
    @DisplayName("🔴 feed- 로 시작해도 뒤가 숫자가 아니면 예약으로 본다")
    void nonNumericManualIdFallsBackToScheduled() {
        givenFeederExists();

        assertThatCode(() -> service.handleResult(result("feed-auto", true)))
                .doesNotThrowAnyException();

        verify(deviceCommandRepository, never())
                .updateExecutionResult(anyLong(), any(), any(), any());
        assertThat(captureNotification().type()).isEqualTo(NotificationType.FEEDING_DONE);
    }

    @Test
    @DisplayName("commandId 가 없어도 예약으로 보고 넘어간다 — 예외가 나면 수신이 멈춘다")
    void missingCommandIdIsScheduled() {
        givenFeederExists();

        assertThatCode(() -> service.handleResult("{\"success\":true}"))
                .doesNotThrowAnyException();

        verify(deviceCommandRepository, never())
                .updateExecutionResult(anyLong(), any(), any(), any());
    }

    // =====================================================================
    // 4. 장치 상태
    // =====================================================================

    @Test
    @DisplayName("결과를 받으면 급여기 상태가 OFF 로 바뀐다")
    void turnsFeederOffAfterResult() {
        givenFeederExists();

        service.handleResult(result(MANUAL, true));

        ArgumentCaptor<Actuator> saved = ArgumentCaptor.forClass(Actuator.class);
        verify(actuatorRepository).save(saved.capture());
        assertThat(saved.getValue().getCurrentState()).isEqualTo(ActuatorState.OFF);
    }

    @Test
    @DisplayName("급여기 행이 없어도 알림은 나가고 예외는 안 난다")
    void notifiesEvenWhenFeederRowMissing() {
        when(actuatorRepository.findByTankIdAndType(1L, ActuatorType.FEEDER))
                .thenReturn(Optional.empty());

        assertThatCode(() -> service.handleResult(result(SCHEDULED, true)))
                .doesNotThrowAnyException();

        // 급여는 실제로 일어났다. actuator 행이 없는 것은 우리 시드 문제이고
        // 그것 때문에 사용자에게 알리지 않을 이유가 없다.
        assertThat(captureNotification().type()).isEqualTo(NotificationType.FEEDING_DONE);
        verify(actuatorRepository, never()).save(any());
    }

}
