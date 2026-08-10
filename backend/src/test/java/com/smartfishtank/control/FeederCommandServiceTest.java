package com.smartfishtank.control;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.control.dto.FeedResult;
import com.smartfishtank.control.dto.FeedingSettings;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.control.entity.DeviceCommand;
import com.smartfishtank.control.entity.DispatchStatus;
import com.smartfishtank.control.repository.ActuatorRepository;
import com.smartfishtank.control.repository.DeviceCommandRepository;
import com.smartfishtank.control.repository.FeedingSettingRepository;
import com.smartfishtank.control.service.FeederCommandService;
import com.smartfishtank.mqtt.MqttClientManager;
import com.smartfishtank.mqtt.MqttTopics;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 수동 급여 명령 발행. <b>고정하는 것은 페이로드 모양과 "언제 쏘지 않는가" 다.</b>
 *
 * <h2>왜 "쏘지 않는가" 가 중요한가</h2>
 *
 * <p>급여는 <b>되돌릴 수 없다.</b> 잘못 쏘면 사료가 물에 들어가고, 과급여는 암모니아를 올려
 * 어항 전체를 위험하게 만든다. 그래서 이 클래스에서 가장 값진 단언은 발행 성공이 아니라
 * <b>발행하지 않았음</b>이다.
 *
 * <p>순수 단위 테스트다 — 컨테이너도 브로커도 없다.
 */
class FeederCommandServiceTest {

    private static final long TANK_ID = 1L;
    private static final long USER_ID = 9L;
    private static final long ACTUATOR_ID = 7L;
    private static final long COMMAND_ID = 123L;

    private MqttClientManager mqtt;
    private ActuatorRepository actuatorRepository;
    private DeviceCommandRepository deviceCommandRepository;
    private FeedingSettingRepository feedingSettingRepository;
    private FeederCommandService service;

    @BeforeEach
    void setUp() {
        mqtt = mock(MqttClientManager.class);
        actuatorRepository = mock(ActuatorRepository.class);
        deviceCommandRepository = mock(DeviceCommandRepository.class);
        feedingSettingRepository = mock(FeedingSettingRepository.class);
        service = new FeederCommandService(mqtt, new ObjectMapper(), actuatorRepository,
                deviceCommandRepository, feedingSettingRepository);

        givenFeederExists();
        // save() 는 id 가 채워진 행을 돌려준다. payload 에 commandId 가 들어가야 하므로
        // 이 값이 없으면 발행 자체를 할 수 없다.
        when(deviceCommandRepository.save(any(DeviceCommand.class)))
                .thenAnswer(invocation -> withId(invocation.getArgument(0)));
    }

    private void givenFeederExists() {
        Actuator feeder = new Actuator(ACTUATOR_ID, TANK_ID, ActuatorType.FEEDER, "급여기",
                ActuatorState.UNKNOWN, null, LocalDateTime.now(), LocalDateTime.now());
        when(actuatorRepository.findByTankIdAndType(TANK_ID, ActuatorType.FEEDER))
                .thenReturn(Optional.of(feeder));
    }

    /** JPA 가 INSERT 후 id 를 채우는 것을 흉내낸다. */
    private DeviceCommand withId(DeviceCommand saved) {
        return new DeviceCommand(COMMAND_ID, saved.getTankId(), saved.getActuatorId(),
                saved.getIssuedBy(), saved.getCommandType(), saved.getValidationResult(),
                saved.getRejectReason(), saved.getDispatchStatus(),
                // 실행 결과 3칸은 발행 시점에 반드시 비어 있다 — 기기가 답해야 채워진다
                // (S15P11E205-271). 여기에 값을 넣으면 "보내기도 전에 성공한" 행이 된다.
                saved.getExecutionResult(), saved.getExecutionReason(), saved.getResultedAt(),
                saved.getCreatedAt());
    }

    private void givenSavedAmount(String amountG) {
        when(feedingSettingRepository.find(TANK_ID)).thenReturn(Optional.of(
                new FeedingSettings(LocalTime.of(18, 0), new BigDecimal(amountG), true)));
    }

    private String capturedCommand() throws Exception {
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(mqtt).publish(eq(MqttTopics.feederCommand()), payload.capture(), anyBoolean());
        return payload.getValue();
    }

    // =====================================================================
    // 1. 페이로드 모양 — 계약서 3장
    // =====================================================================

    @Test
    @DisplayName("명령은 commandId·action 두 필드뿐이다 — 급여량을 싣지 않는다")
    void commandCarriesOnlyIdAndAction() throws Exception {
        givenSavedAmount("0.50");

        service.feedNow(TANK_ID, USER_ID);

        // 계약서 129행 — 기기가 저장된 targetGrams 로 급여한다.
        // ⚠️ 커밋된 펌웨어(main.py:454-457)는 반대로 급여량을 요구한다.
        //    계약서를 정본으로 택한 결정(S15P11E205-257)을 여기서 고정한다.
        assertThat(capturedCommand()).isEqualTo("{\"commandId\":\"feed-123\",\"action\":\"FEED\"}");
    }

    @Test
    @DisplayName("🔴 계약서가 금지한 필드를 보내지 않는다 — targetPellets·durationSec·type")
    void commandOmitsForbiddenFields() throws Exception {
        givenSavedAmount("0.50");

        service.feedNow(TANK_ID, USER_ID);

        String json = capturedCommand();
        // 계약서 131-139행. 급여량이 두 곳(명령·저장값)에서 오면 어느 쪽이 이기는지 알 수 없다.
        // 옛 이름도 계속 막는다 — 되살아나면 급여량이 두 곳에서 오게 된다.
        assertThat(json).doesNotContain("targetPellets");
        assertThat(json).doesNotContain("targetGrams");
        assertThat(json).doesNotContain("amountGrams");
        assertThat(json).doesNotContain("durationSec");
        assertThat(json).doesNotContain("durationMs");
        assertThat(json).doesNotContain("type");
    }

    @Test
    @DisplayName("🔴 retain=false 로 보낸다 — 걸면 재접속한 기기가 옛 명령을 받아 유령 급여가 난다")
    void commandIsNotRetained() throws Exception {
        givenSavedAmount("0.50");

        service.feedNow(TANK_ID, USER_ID);

        verify(mqtt).publish(eq(MqttTopics.feederCommand()), anyString(), eq(false));
    }

    // =====================================================================
    // 2. 🔴 쏘지 않는 경우 — 이 절이 이 클래스의 존재 이유다
    // =====================================================================

    @Test
    @DisplayName("🔴 저장된 급여량이 없으면 발행하지 않고 사유를 남긴다")
    void rejectsWhenAmountNeverSaved() throws Exception {
        when(feedingSettingRepository.find(TANK_ID)).thenReturn(Optional.empty());

        FeedResult result = service.feedNow(TANK_ID, USER_ID);

        // 명령에 급여량을 싣지 않으므로 기기에 저장값이 없으면 SCHEDULE_NOT_CONFIGURED 로
        // 실패할 것이 확실하다. 헛발행하는 대신 사용자에게 이유를 말한다.
        verify(mqtt, never()).publish(anyString(), anyString(), anyBoolean());
        assertThat(result.isRejected()).isTrue();
        assertThat(result.rejectReason()).contains("급여 설정을 먼저 저장");
        // 거부도 기록으로 남아야 한다 — 왜 안 나갔는지 나중에 알 수 있어야 한다.
        assertThat(result.commandId()).isEqualTo(COMMAND_ID);
        assertThat(result.dispatchStatus()).isEqualTo(DispatchStatus.FAILED);
    }

    @Test
    @DisplayName("급여량이 0 이면 발행하지 않는다")
    void rejectsWhenAmountIsZero() throws Exception {
        givenSavedAmount("0.00");

        assertThat(service.feedNow(TANK_ID, USER_ID).isRejected()).isTrue();
        verify(mqtt, never()).publish(anyString(), anyString(), anyBoolean());
    }

    @Test
    @DisplayName("급여기 행이 없으면 ACTUATOR_NOT_FOUND 다 — device_command 의 FK 를 만들 수 없다")
    void throwsWhenFeederRowMissing() {
        when(actuatorRepository.findByTankIdAndType(TANK_ID, ActuatorType.FEEDER))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.feedNow(TANK_ID, USER_ID))
                .isInstanceOf(BusinessException.class);
    }

    // =====================================================================
    // 3. 응답의 amountG — 화면 문구의 근거
    // =====================================================================

    @Test
    @DisplayName("응답의 amountG 는 저장된 설정값이다 — 화면이 '몇 g' 을 말할 근거")
    void resultCarriesSavedAmount() {
        givenSavedAmount("0.30");

        FeedResult result = service.feedNow(TANK_ID, USER_ID);

        assertThat(result.amountG()).isEqualByComparingTo("0.30");
    }

    // =====================================================================
    // 4. 발행 예외를 세 갈래로 나눈다 — 사료가 두 번 나가지 않게 하는 판단
    // =====================================================================

    @Test
    @DisplayName("정상 발행이면 SENT 다")
    void sentOnSuccess() {
        givenSavedAmount("0.50");

        assertThat(service.feedNow(TANK_ID, USER_ID).dispatchStatus())
                .isEqualTo(DispatchStatus.SENT);
    }

    @Test
    @DisplayName("브로커 미연결이면 FAILED 다 — 확실히 나가지 않았다")
    void failedWhenNotConnected() throws Exception {
        givenSavedAmount("0.50");
        doThrow(new MqttException(MqttException.REASON_CODE_CLIENT_NOT_CONNECTED))
                .when(mqtt).publish(anyString(), anyString(), anyBoolean());

        assertThat(service.feedNow(TANK_ID, USER_ID).dispatchStatus())
                .isEqualTo(DispatchStatus.FAILED);
    }

    @Test
    @DisplayName("🔴 그 외 예외는 PENDING 이다 — QoS1 이라 이미 도착했을 수 있다")
    void pendingOnUnknownFailure() throws Exception {
        givenSavedAmount("0.50");
        doThrow(new MqttException(MqttException.REASON_CODE_CONNECTION_LOST))
                .when(mqtt).publish(anyString(), anyString(), anyBoolean());

        // FAILED 로 적으면 FE 가 실패로 표시하고 사용자가 다시 누른다 → 사료가 두 번 나간다.
        // PENDING 은 "모른다" 를 정직하게 표현한 값이다.
        assertThat(service.feedNow(TANK_ID, USER_ID).dispatchStatus())
                .isEqualTo(DispatchStatus.PENDING);
    }

    @Test
    @DisplayName("발행 결과가 device_command 에 기록된다")
    void recordsDispatchStatus() {
        givenSavedAmount("0.50");

        service.feedNow(TANK_ID, USER_ID);

        verify(deviceCommandRepository).updateDispatchStatus(COMMAND_ID, DispatchStatus.SENT);
    }
}
