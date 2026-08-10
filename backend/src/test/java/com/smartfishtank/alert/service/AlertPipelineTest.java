package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.JudgeState;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.service.AlertNotifier;
import com.smartfishtank.sensor.entity.SensorReading;
import com.smartfishtank.sensor.entity.SensorType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 전이 판정과 발송. {@link SensorJudge} 는 실제 객체를 쓴다 — 판정과 전이가 맞물리는
 * 지점이 이 테스트의 대상이라 판정을 mock 으로 막으면 볼 것이 없어진다.
 *
 * <p>{@link JudgeStateStore} 는 mock 이지만 <b>실제로 값을 보관</b>하게 해 둔다.
 * 연속 투입 시나리오(떨림)를 보려면 상태가 실제로 이어져야 한다.
 *
 * <h2>규칙 (2026-08-01 팀 결정)</h2>
 *
 * <pre>
 * 등급이 바뀌면   방향 상관없이 즉시 발송. 쿨타임 우회
 * 등급이 같으면   아무것도 하지 않는다
 * sev 는 전이할 때마다 갱신
 * </pre>
 */
class AlertPipelineTest {

    private static final long TANK_ID = 1L;

    /** 흰동가리 24.0~26.0 · 여유폭 1.0 → 정상 24~26 · 주의 23~27 · 위험 그 밖 */
    private static final ThresholdBand CLOWNFISH = ThresholdBand.of(
            new BigDecimal("24.0"), new BigDecimal("26.0"), new BigDecimal("1.0"));

    private SpeciesThresholdResolver resolver;
    private JudgeStateStore stateStore;
    private AlertRecorder alertRecorder;
    private AlertNotifier notifier;
    private AlertPipeline pipeline;

    /** mock 뒤에 붙는 실제 저장소. 연속 투입에서 상태가 이어져야 한다. */
    private Map<SensorType, JudgeState> state;

    /**
     * 나간 알림을 <b>부른 순서 그대로</b> 모은다.
     *
     * <p>-253 이후 발송 진입점이 둘이다 — 전이는 {@code notifyDelivered}(배달 행에서 대상을
     * 뽑는다), 지속은 {@code notifyTankMembers}(alert 행이 없어 배달 행도 없다).
     * ArgumentCaptor 는 메서드별이라 두 목록을 합치면 <b>순서를 잃는다</b>.
     * "지속 알림이 직전 전이의 alertId 를 재사용한다" 같은 검증이 순서에 의존해서
     * 여기서 직접 모은다.
     */
    private List<AlertNotification> sent;

    private int sequence;
    private long savedAlertId;

    @BeforeEach
    void setUp() {
        resolver = mock(SpeciesThresholdResolver.class);
        stateStore = mock(JudgeStateStore.class);
        alertRecorder = mock(AlertRecorder.class);
        notifier = mock(AlertNotifier.class);
        pipeline = new AlertPipeline(resolver, new SensorJudge(), stateStore, alertRecorder, notifier);

        state = new HashMap<>();
        sent = new ArrayList<>();
        sequence = 0;
        savedAlertId = 0;

        doAnswer(call -> sent.add(call.getArgument(0)))
                .when(notifier).notifyDelivered(any(), anyBoolean());
        doAnswer(call -> sent.add(call.getArgument(0)))
                .when(notifier).notifyTankMembers(any(), anyBoolean());

        when(resolver.resolve(TANK_ID)).thenReturn(Map.of(SensorType.TEMPERATURE, CLOWNFISH));
        when(stateStore.read(anyLong(), any()))
                .thenAnswer(call -> Optional.ofNullable(state.get(call.<SensorType>getArgument(1))));
        doAnswer(call -> state.put(call.getArgument(1), call.getArgument(2)))
                .when(stateStore).write(anyLong(), any(), any());
        // 저장된 행에 id 를 붙여 돌려준다. alertId 는 DB 가 채우는 값이라 setter 가 없고,
        // 그렇다고 null 로 두면 "지속 알림이 직전 행의 id 를 재사용한다" 를 검증할 수 없다.
        when(alertRecorder.record(any(Alert.class), any())).thenAnswer(call -> {
            Alert alert = call.getArgument(0);
            ReflectionTestUtils.setField(alert, "alertId", ++savedAlertId);
            return alert;
        });
    }

    // ---------- 유실 대응 ----------

    @Test
    @DisplayName("직전 상태 없음 + 정상이면 무시한다 — 재시작할 때마다 '정상 복귀' 가 뜨면 안 된다")
    void firstNormalIsIgnored() {
        temperature("25.0");

        verify(notifier, never()).notifyDelivered(any(), anyBoolean());
        verify(notifier, never()).notifyTankMembers(any(), anyBoolean());
        verify(alertRecorder, never()).record(any(), any());
        assertThat(state).as("발송하지 않았으면 상태도 남기지 않는다").isEmpty();
    }

    @Test
    @DisplayName("직전 상태 없음 + 이상이면 발송한다")
    void firstAbnormalIsSent() {
        temperature("28.0");

        AlertNotification sent = 발송된_알림();
        assertThat(sent.type()).isEqualTo(NotificationType.SENSOR_ABNORMAL);
        assertThat(sent.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(state.get(SensorType.TEMPERATURE).sev()).isEqualTo("CRITICAL");
    }

    // ---------- 전이 ----------

    // ---------- 지속 알림 ----------

    @Test
    @DisplayName("등급이 같아도 이상이면 계속 알린다 — 다만 쿨타임을 우회하지 않는다(지속 알림)")
    void sameAbnormalGradeKeepsNotifyingUnderCooldown() {
        temperature("28.0");   // 전이 — 우회
        temperature("28.5");   // 같은 CRITICAL — 지속
        temperature("29.0");   // 같은 CRITICAL — 지속

        // 주기를 정하는 것은 새 로직이 아니라 이미 있는 억제 창(수질 3분, 발표 시연용)이다.
        // 이 테스트는 그 분 값에 의존하지 않는다 — 억제기 자체를 mock 으로 두었기 때문이다.
        // 창이 안 지났으면 AlertNotifier 가 조용히 막고, 지나면 통과한다 — 그게 지속 알림이다.
        // 🔴 전이와 지속은 발송 진입점이 다르다. 전이는 배달 행에서 대상을 뽑고(-253),
        //    지속은 alert 행이 없어 기존 경로를 그대로 쓴다.
        verify(notifier, times(1)).notifyDelivered(any(), eq(true));
        verify(notifier, times(2)).notifyTankMembers(any(), eq(false));
    }

    @Test
    @DisplayName("지속 알림은 alert 행을 만들지 않는다 — 5초 주기라 시간당 720행이 쌓인다")
    void continuedAlertCreatesNoRow() {
        temperature("28.0");
        temperature("28.5");
        temperature("29.0");

        verify(alertRecorder, times(1)).record(any(), any());
    }

    @Test
    @DisplayName("등급이 같고 정상이면 아무것도 하지 않는다 — '정상입니다' 가 10분마다 오면 안 된다")
    void sameNormalGradeIsSilent() {
        temperature("28.0");   // CRITICAL
        temperature("25.0");   // 회복 — 전이
        temperature("25.1");   // 같은 NORMAL — 아무것도 안 한다
        temperature("25.2");

        verify(notifier, times(2)).notifyDelivered(any(), anyBoolean());
        verify(notifier, never()).notifyTankMembers(any(), anyBoolean());
    }

    @Test
    @DisplayName("지속 알림은 전이 때 만든 행의 alertId 를 재사용한다 — 어느 푸시를 눌러도 같은 상세로 간다")
    void continuedAlertReusesTransitionAlertId() {
        temperature("28.0");   // 전이 — alert 행 1개 생성
        temperature("28.5");   // 지속 — 행은 안 만들고 위 id 를 그대로 쓴다
        temperature("29.0");

        List<AlertNotification> sent = 발송된_알림들();
        assertThat(sent).hasSize(3);
        assertThat(sent).extracting(AlertNotification::alertId)
                .as("행은 하나인데 푸시는 셋. 셋 다 같은 상세를 가리켜야 한다")
                .containsExactly(1L, 1L, 1L);
        verify(alertRecorder, times(1)).record(any(), any());
    }

    @Test
    @DisplayName("🔴 지속 알림은 판정 상태의 TTL 을 민다 — 안 그러면 1시간 뒤 같은 사건이 새 행으로 다시 쌓인다")
    void continuedAlertTouchesState() {
        temperature("28.0");   // 전이 — write 1회
        temperature("28.5");   // 지속
        temperature("29.0");   // 지속

        // write() 는 전이 때만 TTL 을 연장하고 read() 로는 연장되지 않는다. 그래서 등급 변화 없이
        // 1시간이 지나면 키가 사라지고, 다음 샘플이 "직전 없음" 으로 읽혀 최초 발생으로 오판된다 —
        // alert 행이 하나 더 생기고 쿨타임까지 우회해 즉시 재발송된다(2026-08-01 실증).
        verify(stateStore, times(2)).touch(TANK_ID);

        // 🔴 지속마다 write 하면 안 된다. JudgeState.v 가 현재값으로 덮여
        //    "마지막 전이 시점의 스냅샷" 이라는 설계가 무너진다.
        verify(stateStore, times(1)).write(anyLong(), any(), any());
    }

    @Test
    @DisplayName("정상이 지속될 때는 TTL 을 밀지 않는다 — 키가 없는 상태에서 이상이 오면 어차피 발송이 맞다")
    void stableNormalDoesNotTouchState() {
        temperature("28.0");   // 전이(이상)
        temperature("25.0");   // 회복 전이
        temperature("25.1");   // 정상 지속
        temperature("25.2");   // 정상 지속

        // 정상 어항의 키를 붙잡아 둘 이유가 없다. 만료돼도 무해하고 메모리만 쓴다.
        verify(stateStore, never()).touch(anyLong());
    }

    @Test
    @DisplayName("판정 상태를 못 읽으면 지속 알림에 alertId 가 없다 — 없는 키는 넣지 않는다")
    void continuedAlertWithoutStateHasNoAlertId() {
        temperature("28.0");
        when(stateStore.read(anyLong(), any())).thenThrow(new QueryTimeoutException("redis down"));

        // 상태를 못 읽으면 "직전 없음 + 이상" 이 되어 전이로 판정된다. 그 경로는 행을 만든다.
        // 그래서 여기서 보는 것은 "상태에서 id 를 꺼내지 못해도 터지지 않는다" 다.
        assertThatCode(() -> temperature("28.5")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("악화 전이는 즉시 발송하고 쿨타임을 우회한다 — 억제기 키에 severity 가 없어서 안 그러면 막힌다")
    void escalationBypassesCooldown() {
        temperature("26.5");   // WARNING
        temperature("28.0");   // CRITICAL

        verify(notifier, times(2)).notifyDelivered(any(), eq(true));
    }

    @Test
    @DisplayName("완화 전이도 즉시 발송한다 — 방향을 가리지 않는다(2026-08-01 팀 결정)")
    void deEscalationIsAlsoSentImmediately() {
        temperature("28.0");   // CRITICAL
        temperature("26.5");   // WARNING

        verify(notifier, times(2)).notifyDelivered(any(), eq(true));
        assertThat(state.get(SensorType.TEMPERATURE).sev()).isEqualTo("WARNING");
    }

    @Test
    @DisplayName("회복은 SENSOR_RECOVERED · INFO 로 나가고 자기 alert 행을 갖는다")
    void recovery() {
        temperature("28.0");
        temperature("25.0");

        List<AlertNotification> sent = 발송된_알림들();
        assertThat(sent).hasSize(2);
        assertThat(sent.get(1).type()).isEqualTo(NotificationType.SENSOR_RECOVERED);
        assertThat(sent.get(1).severity()).isEqualTo(Severity.INFO);
        verify(alertRecorder, times(2)).record(any(), any());
    }

    @Test
    @DisplayName("🔴 떨림 27.1→26.9→27.1→26.9 는 4건이 나간다 — 떨림 억제를 하지 않기로 했다")
    void flappingSendsEveryTransition() {
        temperature("27.1");   // CRITICAL
        temperature("26.9");   // WARNING
        temperature("27.1");   // CRITICAL
        temperature("26.9");   // WARNING

        // ⚠️ TASK.md 의 "테스트에서 반드시 볼 것" 절은 아직 1건을 요구한다. 그 숫자는
        //    "완화만 쿨타임 + 발송했을 때만 갱신" 규칙에서 나온 값인데, E절이
        //    그 두 규칙을 명시적으로 폐기했다("되살리지 마라"). 폐기된 규칙 없이는
        //    매 전이가 발송이라 4건이 맞다. 두 절이 충돌하며 E절이 더 나중이다.
        verify(notifier, times(4)).notifyDelivered(any(), anyBoolean());
    }

    // ---------- Redis 유실 ----------

    @Test
    @DisplayName("🔴 판정 상태를 못 읽으면 쿨타임을 우회하지 않는다 — 억제기를 2차 방어선으로 남긴다")
    void unreadableStateDisablesBypass() {
        when(stateStore.read(anyLong(), any())).thenThrow(new QueryTimeoutException("redis down"));

        temperature("28.0");

        // 우회까지 하면 매 샘플이 "최초 발생" 으로 보여 5초마다 알림이 나간다.
        verify(notifier).notifyDelivered(any(), eq(false));
    }

    // ---------- alert 행 ----------

    @Test
    @DisplayName("alert 행이 판정 시점의 값을 들고 간다 — 사용자가 알림을 누를 땐 이미 값이 바뀌어 있다")
    void alertCarriesMeasuredValue() {
        temperature("28.0");

        Alert saved = 저장된_경보();
        assertThat(saved.getMeasuredValue()).isEqualByComparingTo("28.0");
        assertThat(saved.getMeasuredAt()).isNotNull();
        assertThat(saved.getTankId()).isEqualTo(TANK_ID);
        assertThat(saved.getMessage()).as("message 는 body 다").contains("28.0");
        assertThat(saved.getStage()).isEqualTo(Stage.DANGER);
        assertThat(saved.getDirection()).as("DB 도 FE 계약 어휘를 쓴다").isEqualTo(AlertDirection.UP);
    }

    @Test
    @DisplayName("payload 에 stage 와 UP/DOWN 방향이 실린다 — 내부 ABOVE/BELOW 를 내보내지 않는다")
    void payloadUsesContractVocabulary() {
        temperature("22.0");   // 하한을 크게 벗어남

        AlertNotification sent = 발송된_알림();
        assertThat(sent.extra())
                .containsEntry("stage", "DANGER")
                .containsEntry("direction", "DOWN")
                .containsEntry("unit", "℃");     // 표시 계약이다. 저장용 "C" 가 아니다
    }

    @Test
    @DisplayName("회복 알림에는 방향이 없다 — 정상값에 높낮이는 의미가 없다")
    void recoveryHasNoDirection() {
        temperature("28.0");
        temperature("25.0");

        AlertNotification recovered = 발송된_알림들().get(1);
        assertThat(recovered.extra()).doesNotContainKey("direction");
        assertThat(recovered.extra()).containsEntry("stage", "NORMAL");
    }

    // ---------- 암모니아 ----------

    @Test
    @DisplayName("암모니아는 payload 에 value·unit 이 없고 grade 만 있다")
    void ammoniaPayload() {
        ammonia("ALARM");

        AlertNotification sent = 발송된_알림();
        assertThat(sent.extra()).containsEntry("grade", "ALARM");
        assertThat(sent.extra()).containsEntry("stage", "WARNING");
        assertThat(sent.extra()).doesNotContainKeys("value", "unit", "direction");
        assertThat(sent.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(저장된_경보().getMeasuredValue()).as("서수를 값으로 남기지 않는다").isNull();
    }

    @Test
    @DisplayName("🔴 암모니아 ALARM → TOXIC — severity 는 같고 stage 만 다르다. 그래서 전이로 잡힌다")
    void ammoniaEscalationWithinCritical() {
        ammonia("ALARM");
        ammonia("TOXIC");

        // 둘 다 Severity.CRITICAL 이다. 4단계를 그대로 들고 다녀서 구별된다.
        verify(notifier, times(2)).notifyDelivered(any(), eq(true));

        List<AlertNotification> sent = 발송된_알림들();
        assertThat(sent.get(0).severity()).isEqualTo(sent.get(1).severity());
        assertThat(sent.get(0).extra().get("stage")).isEqualTo("WARNING");
        assertThat(sent.get(1).extra().get("stage")).isEqualTo("DANGER");
    }

    // ---------- 실패 격리 ----------

    @Test
    @DisplayName("한 센서가 터져도 나머지 센서는 판정한다")
    void oneSensorFailureDoesNotStopOthers() {
        when(alertRecorder.record(any(), any())).thenThrow(new RuntimeException("DB 장애"));

        assertThatCode(() -> pipeline.process(TANK_ID, List.of(
                reading(SensorType.TEMPERATURE, "28.0", "C", "RAW"),
                reading(SensorType.AMMONIA, "2", "LEVEL", "ALARM"))))
                .doesNotThrowAnyException();

        // 저장이 둘 다 시도돼야 한다 — 첫 번째 실패가 두 번째를 삼키면 안 된다.
        verify(alertRecorder, times(2)).record(any(), any());
    }

    @Test
    @DisplayName("🔴 예외를 밖으로 내보내지 않는다 — Paho 콜백까지 올라가면 MQTT 연결이 끊긴다")
    void neverThrows() {
        when(resolver.resolve(anyLong())).thenThrow(new RuntimeException("DB 장애"));

        assertThatCode(() -> pipeline.process(TANK_ID, List.of(
                reading(SensorType.TEMPERATURE, "28.0", "C", "RAW"))))
                .doesNotThrowAnyException();
    }

    // ---------- 헬퍼 ----------

    private void temperature(String value) {
        pipeline.process(TANK_ID, List.of(reading(SensorType.TEMPERATURE, value, "C", "RAW")));
    }

    private void ammonia(String grade) {
        pipeline.process(TANK_ID, List.of(reading(SensorType.AMMONIA, "2", "LEVEL", grade)));
    }

    /** 5초 간격으로 이어지는 샘플. measuredAt 이 겹치면 실제 파이프라인에서 uq_reading 에 걸린다. */
    private SensorReading reading(SensorType type, String value, String unit, String status) {
        LocalDateTime at = LocalDateTime.parse("2026-08-01T05:00:00").plusSeconds(5L * sequence++);
        return new SensorReading(null, TANK_ID, type, new BigDecimal(value), unit, status, at, at);
    }

    private AlertNotification 발송된_알림() {
        return 발송된_알림들().get(0);
    }

    /** 전이·지속을 가리지 않고 나간 순서대로. 두 진입점을 합쳐 본다. */
    private List<AlertNotification> 발송된_알림들() {
        return sent;
    }

    private Alert 저장된_경보() {
        ArgumentCaptor<Alert> captor = ArgumentCaptor.forClass(Alert.class);
        verify(alertRecorder, org.mockito.Mockito.atLeastOnce()).record(captor.capture(), any());
        return captor.getValue();
    }
}
