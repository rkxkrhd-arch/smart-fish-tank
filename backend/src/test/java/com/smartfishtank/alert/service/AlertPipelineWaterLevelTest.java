package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.JudgeState;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.service.AlertNotifier;
import com.smartfishtank.sensor.domain.SalinityCalculator;
import com.smartfishtank.sensor.domain.TankLevelState;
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
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 수위 알림 — <b>등급이 바뀔 때만 1회</b> (S15P11E205-258).
 *
 * <h2>왜 별도 파일인가</h2>
 *
 * <p>{@link AlertPipelineTest} 는 전이 규칙의 정본이고 수온·암모니아로 그것을 검증한다.
 * 수위는 그 규칙에서 <b>두 가지가 다르다</b> — 판정 기준이 도감이 아니라 접점 조합이고
 * ({@link TankLevelState}), 지속 알림을 보내지 않는다. 같은 파일에 섞으면 어느 규칙이
 * 정본인지 읽는 사람이 알 수 없다.
 *
 * <h2>실측 배경 (2026-08-05)</h2>
 *
 * <pre>
 * 전체 이력 3021건   정상 894 · 주의 1148 · 위험 813 · 불가능 조합 166
 * WATER_LEVEL 알림   0건        ← 생산 경로가 아예 없었다
 * SALINITY 알림      12건/2일   ← 파생값이 원인을 대신 알리고 있었다
 * </pre>
 *
 * <p>사용자가 수위를 계속 바꾸는데도 알림이 0건이던 이유는 {@code SensorJudge} 가 수위를
 * 명시적으로 제외했기 때문이다(도감에 수위 범위가 없다). 이 티켓이 그 경로를 만든다.
 *
 * <h2>염도는 더 이상 알리지 않는다</h2>
 *
 * <p>염도 등급이 변하는 순간은 수위 등급이 변하는 순간과 같아서(염도가 수위의 파생값이다)
 * 둘 다 알리면 한 사건에 알림이 두 개 나간다. 그 중복이 없음을 이 클래스가 확인한다.
 */
class AlertPipelineWaterLevelTest {

    private static final long TANK_ID = 1L;

    /** {@code tank_setting} tank 1 의 실제 기준 염도(2026-08-05). 염도 행을 만들 때만 쓴다. */
    private static final BigDecimal BASELINE = new BigDecimal("30.5600");

    /** 흰동가리 염도 26.60~33.20 ppt · 여유폭 2.0. <b>수위 판정에는 쓰이지 않는다.</b> */
    private static final ThresholdBand CLOWNFISH = ThresholdBand.of(
            new BigDecimal("26.60"), new BigDecimal("33.20"), new BigDecimal("2.0"));

    private SpeciesThresholdResolver resolver;
    private JudgeStateStore stateStore;
    private AlertRecorder alertRecorder;
    private AlertNotifier notifier;
    private AlertPipeline pipeline;

    /** mock 뒤에 붙는 실제 저장소. 연속 투입에서 상태가 이어져야 한다. */
    private Map<SensorType, JudgeState> state;

    /** 전이({@code notifyDelivered})와 지속({@code notifyTankMembers})을 순서대로 모은다. */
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

        Mockito.doAnswer(call -> sent.add(call.getArgument(0)))
                .when(notifier).notifyDelivered(any(), anyBoolean());
        Mockito.doAnswer(call -> sent.add(call.getArgument(0)))
                .when(notifier).notifyTankMembers(any(), anyBoolean());

        // 염도 구간은 있다. 그래도 염도 알림이 나가지 않는다는 것이 이 클래스의 검증 대상이다.
        when(resolver.resolve(TANK_ID)).thenReturn(Map.of(SensorType.SALINITY, CLOWNFISH));
        when(stateStore.read(anyLong(), any()))
                .thenAnswer(call -> Optional.ofNullable(state.get(call.<SensorType>getArgument(1))));
        Mockito.doAnswer(call -> state.put(call.getArgument(1), call.getArgument(2)))
                .when(stateStore).write(anyLong(), any(), any());
        when(alertRecorder.record(any(Alert.class), any())).thenAnswer(call -> {
            Alert alert = call.getArgument(0);
            ReflectionTestUtils.setField(alert, "alertId", ++savedAlertId);
            return alert;
        });
    }

    // ---------- 전이 ----------

    @Test
    @DisplayName("🔴 정상 → 주의 전이에서 알림이 1회 나간다 — 여태 0건이던 그 알림이다")
    void normalToCautionSendsOnce() {
        sample(TankLevelState.NORMAL);     // 직전 없음 + 정상 → 무시(유실 대응)
        assertThat(sent).isEmpty();

        sample(TankLevelState.CAUTION);

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).type()).isEqualTo(NotificationType.SENSOR_ABNORMAL);
        assertThat(sent.get(0).severity()).isEqualTo(Severity.WARNING);
        assertThat(state.get(SensorType.WATER_LEVEL).sev()).isEqualTo("CAUTION");
    }

    @Test
    @DisplayName("주의 → 위험 악화도 전이다 — 등급이 접히면 이 알림이 사라진다")
    void cautionToDangerSendsAgain() {
        sample(TankLevelState.CAUTION);
        sent.clear();

        sample(TankLevelState.DANGER);

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).severity()).isEqualTo(Severity.CRITICAL);
        assertThat(state.get(SensorType.WATER_LEVEL).sev()).isEqualTo("DANGER");
    }

    @Test
    @DisplayName("🔴 위험이 연속 100건 들어와도 알림이 더 나가지 않는다 — 5초 주기라 이게 핵심이다")
    void repeatedDangerSendsNothingMore() {
        sample(TankLevelState.DANGER);     // 최초 1건
        assertThat(sent).hasSize(1);
        sent.clear();

        for (int i = 0; i < 100; i++) {
            sample(TankLevelState.DANGER);
        }

        assertThat(sent).as("등급이 그대로면 문장이 글자까지 같다. 다시 보낼 정보가 없다").isEmpty();
        verify(notifier, never()).notifyTankMembers(any(), anyBoolean());
        verify(alertRecorder, times(1)).record(any(), any());
    }

    @Test
    @DisplayName("등급이 그대로여도 TTL 은 계속 밀어야 한다 — 안 밀면 1시간마다 최초 발생으로 되살아난다")
    void sustainedGradeStillTouchesTtl() {
        sample(TankLevelState.DANGER);
        sample(TankLevelState.DANGER);
        sample(TankLevelState.DANGER);

        // 발송은 막지만 만료 연장은 막지 않는다. 순서가 뒤바뀌면(touch 를 return 뒤로 옮기면)
        // 키가 1시간에 사라지고 다음 샘플이 "직전 없음" 으로 읽혀 알림이 되살아난다.
        verify(stateStore, times(2)).touch(TANK_ID);
    }

    @Test
    @DisplayName("물을 보충해 정상으로 돌아오면 회복 알림이 나간다 — 그것도 전이다")
    void backToNormalSendsRecovery() {
        sample(TankLevelState.DANGER);
        sent.clear();

        sample(TankLevelState.NORMAL);

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).type()).isEqualTo(NotificationType.SENSOR_RECOVERED);
        assertThat(state.get(SensorType.WATER_LEVEL).sev()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("정상이 이어지면 아무것도 하지 않는다 — '수위 정상입니다' 가 3분마다 오면 안 된다")
    void sustainedNormalIsSilent() {
        sample(TankLevelState.NORMAL);
        sample(TankLevelState.NORMAL);
        sample(TankLevelState.NORMAL);

        assertThat(sent).isEmpty();
        verify(alertRecorder, never()).record(any(), any());
    }

    @Test
    @DisplayName("세 등급을 오가면 전이마다 1회씩 나간다 — 방향을 가리지 않는다")
    void everyGradeChangeSendsOnce() {
        sample(TankLevelState.CAUTION);   // 최초 이상 — 1
        sample(TankLevelState.DANGER);    // 악화 — 2
        sample(TankLevelState.CAUTION);   // 완화 — 3
        sample(TankLevelState.NORMAL);    // 회복 — 4

        assertThat(sent).hasSize(4);
        assertThat(sent.get(3).type()).isEqualTo(NotificationType.SENSOR_RECOVERED);
    }

    // ---------- 페일세이프 조합 ----------

    @Test
    @DisplayName("🔴 센서 모순 조합도 위험 알림을 낸다 — 조용히 넘기면 마른 어항을 놓친다")
    void impossibleCombinationStillAlerts() {
        // 위는 물에 닿았다는데 아래는 마름. 전체 이력의 5%(166건)다.
        // 예전에는 이 조합이 FAULT 였고 판정 대상이 아니라 아무 신호도 나가지 않았다.
        pipeline.process(TANK_ID, List.of(waterLevelRow(TankLevelState.of(true, false))));

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).severity()).isEqualTo(Severity.CRITICAL);
        assertThat(state.get(SensorType.WATER_LEVEL).sev()).isEqualTo("DANGER");
    }

    // ---------- 염도와 중복되지 않는다 ----------

    @Test
    @DisplayName("🔴 한 사건에 알림은 하나다 — 염도 행이 같이 들어와도 수위 알림만 나간다")
    void salinityDoesNotDoubleTheAlert() {
        // 실제 telemetry 는 수위 행과 염도 행을 함께 만든다. 둘 다 판정하면
        // "물이 줄었어요" 와 "염도가 올라갔어요" 가 같은 순간에 두 건 나간다.
        sample(TankLevelState.CAUTION);

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).sensorType())
                .isEqualTo(com.smartfishtank.notification.entity.SensorType.WATER_LEVEL);
        assertThat(state).as("염도는 Redis 상태도 남기지 않는다")
                .containsOnlyKeys(SensorType.WATER_LEVEL);
    }

    @Test
    @DisplayName("염도만 들어오면 알림이 없다 — 판정 대상에서 빠졌다")
    void salinityAloneProducesNothing() {
        pipeline.process(TANK_ID, List.of(salinityRow(BASELINE, TankLevelState.DANGER)));

        assertThat(sent).isEmpty();
        verify(alertRecorder, never()).record(any(), any());
    }

    // ---------- 옛 데이터 ----------

    @Test
    @DisplayName("🔴 옛 코드 9 가 들어와도 알림을 만들지 않는다 — 과거 데이터가 알림을 만들면 안 된다")
    void legacyFaultCodeIsIgnored() {
        // 접점 순서를 바로잡기 전 1148건이 9(옛 SENSOR_FAULT)로 저장됐다.
        pipeline.process(TANK_ID, List.of(reading(
                SensorType.WATER_LEVEL, new BigDecimal("9"), "STATE", "SENSOR_FAULT")));

        assertThat(sent).isEmpty();
        assertThat(state).isEmpty();
    }

    @Test
    @DisplayName("Redis 에 남은 옛 등급 이름도 전이로 읽힌다 — 배포 직후 어항당 한 건이 나가고 끝난다")
    void legacyGradeInRedisTransitionsOnce() {
        // 배포 전 축으로 쓰인 값이 남아 있을 수 있다. 새 축의 이름과 달라 첫 샘플이 전이가 된다.
        state.put(SensorType.WATER_LEVEL,
                new JudgeState(null, "OVERFILL", "2026-08-05T00:00:00Z", 173L));

        sample(TankLevelState.DANGER);
        assertThat(sent).as("옛 축 → 새 축으로 한 번 갈아탄다").hasSize(1);
        sent.clear();

        sample(TankLevelState.DANGER);
        assertThat(sent).as("갈아탄 뒤에는 조용하다").isEmpty();
    }

    // ---------- 저장된 행 ----------

    @Test
    @DisplayName("수위 경보는 값을 싣지 않는다 — 등급 코드를 값으로 내보내면 무의미한 집계가 생긴다")
    void alertRowCarriesNoValue() {
        sample(TankLevelState.DANGER);

        ArgumentCaptor<Alert> captor = ArgumentCaptor.forClass(Alert.class);
        verify(alertRecorder, atLeastOnce()).record(captor.capture(), any());
        Alert saved = captor.getValue();

        assertThat(saved.getSensorType())
                .isEqualTo(com.smartfishtank.notification.entity.SensorType.WATER_LEVEL);
        assertThat(saved.getMeasuredValue()).isNull();
    }

    // ---------- 헬퍼 ----------

    /** 실제 telemetry 한 건과 같은 모양 — 수위 행과 염도 행이 함께 온다. */
    private void sample(TankLevelState levelState) {
        pipeline.process(TANK_ID, List.of(
                waterLevelRow(levelState),
                salinityRow(BASELINE, levelState)));
    }

    private SensorReading waterLevelRow(TankLevelState levelState) {
        // TelemetryMapper 와 같은 인코딩을 쓴다 — 이 코드가 전이 축의 입력이다.
        return reading(SensorType.WATER_LEVEL,
                BigDecimal.valueOf(levelState.levelCode()), "STATE", levelState.name());
    }

    private SensorReading salinityRow(BigDecimal baseline, TankLevelState levelState) {
        // 접점 높이 상수가 임시값이라 값을 적지 않고 계산한다.
        return reading(SensorType.SALINITY,
                SalinityCalculator.estimatePpt(baseline, levelState).orElseThrow(), "ppt", "DERIVED");
    }

    /** 5초 간격으로 이어지는 샘플. measuredAt 이 겹치면 실제 파이프라인에서 uq_reading 에 걸린다. */
    private SensorReading reading(SensorType type, BigDecimal value, String unit, String status) {
        LocalDateTime at = LocalDateTime.parse("2026-08-05T00:00:00").plusSeconds(5L * sequence++);
        return new SensorReading(null, TANK_ID, type, value, unit, status, at, at);
    }
}
