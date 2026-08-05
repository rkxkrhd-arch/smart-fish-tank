package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.JudgeState;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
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
 * 염도 알림 — <b>상태가 바뀔 때만 1회</b> (S15P11E205-258).
 *
 * <h2>왜 별도 파일인가</h2>
 *
 * <p>{@link AlertPipelineTest} 는 전이 규칙의 정본이고 수온·암모니아로 그것을 검증한다.
 * 염도는 그 규칙에서 <b>두 가지가 다르다</b> — 전이를 재는 축({@code WaterGrade} 대신
 * {@link TankLevelState})과 지속 알림 여부(보내지 않는다). 같은 파일에 섞으면 어느 규칙이
 * 정본인지 읽는 사람이 알 수 없다.
 *
 * <h2>실측 배경 (2026-08-05 EC2)</h2>
 *
 * <pre>
 * SALINITY 36.2900  580건  수위 LOW        알림 12건 / 2일
 * SALINITY 26.3927  343건  수위 OVERFILL   ← 두 상태가 계속 오가는데
 * WATER_LEVEL 알림       0건               ← 수위 알림은 아예 없다
 * </pre>
 *
 * 그래서 <b>염도를 그냥 끄면 사용자가 수위 이상을 알 방법이 사라진다.</b> 끄는 것이 아니라
 * 축을 바꾼다.
 *
 * <h2>염도 값을 하드코딩하지 않는다</h2>
 *
 * <p>{@link SalinityCalculator} 로 실제 산출한다. {@code WaterLevelGeometry} 의 접점 높이가
 * <b>HW 실측 대기 중인 임시값</b>이라, 숫자를 적어 두면 실측이 오는 날 이 테스트가 통째로
 * 깨지면서 <b>정작 검증하려던 전이 규칙은 하나도 안 바뀐다.</b>
 */
class AlertPipelineSalinityTest {

    private static final long TANK_ID = 1L;

    /** {@code tank_setting} tank 1 의 실제 값(2026-08-05). */
    private static final BigDecimal BASELINE = new BigDecimal("30.5600");

    /** 흰동가리 염도 26.60~33.20 ppt · 여유폭 2.0 → 정상 26.60~33.20 · 주의 24.60~35.20 */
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

        org.mockito.Mockito.doAnswer(call -> sent.add(call.getArgument(0)))
                .when(notifier).notifyDelivered(any(), anyBoolean());
        org.mockito.Mockito.doAnswer(call -> sent.add(call.getArgument(0)))
                .when(notifier).notifyTankMembers(any(), anyBoolean());

        when(resolver.resolve(TANK_ID)).thenReturn(Map.of(SensorType.SALINITY, CLOWNFISH));
        when(stateStore.read(anyLong(), any()))
                .thenAnswer(call -> Optional.ofNullable(state.get(call.<SensorType>getArgument(1))));
        org.mockito.Mockito.doAnswer(call -> state.put(call.getArgument(1), call.getArgument(2)))
                .when(stateStore).write(anyLong(), any(), any());
        when(alertRecorder.record(any(Alert.class), any())).thenAnswer(call -> {
            Alert alert = call.getArgument(0);
            ReflectionTestUtils.setField(alert, "alertId", ++savedAlertId);
            return alert;
        });
    }

    // ---------- 전이 ----------

    @Test
    @DisplayName("🔴 LOW → OVERFILL 전이에서 알림이 1회 나간다 — 등급 축이면 놓칠 수 있는 전이다")
    void lowToOverfillSendsOnce() {
        sample(TankLevelState.LOW);        // 직전 없음 + 이상 → 유실 대응으로 1건
        sent.clear();

        sample(TankLevelState.OVERFILL);

        assertThat(sent).as("상태가 바뀌었으므로 정확히 한 건").hasSize(1);
        assertThat(state.get(SensorType.SALINITY).sev())
                .as("Redis sev 가 상태 이름으로 진전된다").isEqualTo("OVERFILL");
        // 전이는 쿨타임을 우회하는 경로다(-253 이후 배달 행에서 대상을 뽑는다).
        verify(notifier, times(2)).notifyDelivered(any(), anyBoolean());
    }

    @Test
    @DisplayName("🔴 OVERFILL 이 연속 100건 들어와도 알림이 더 나가지 않는다 — 5초 주기라 이게 핵심이다")
    void repeatedOverfillSendsNothingMore() {
        sample(TankLevelState.OVERFILL);   // 최초 1건
        assertThat(sent).hasSize(1);
        sent.clear();

        for (int i = 0; i < 100; i++) {
            sample(TankLevelState.OVERFILL);
        }

        assertThat(sent).as("상태가 그대로면 값도 글자까지 같다. 다시 보낼 정보가 없다").isEmpty();
        verify(notifier, never()).notifyTankMembers(any(), anyBoolean());
        verify(alertRecorder, times(1)).record(any(), any());
    }

    @Test
    @DisplayName("상태가 그대로여도 TTL 은 계속 밀어야 한다 — 안 밀면 1시간마다 최초 발생으로 되살아난다")
    void sustainedStateStillTouchesTtl() {
        sample(TankLevelState.OVERFILL);
        sample(TankLevelState.OVERFILL);
        sample(TankLevelState.OVERFILL);

        // 발송은 막지만 만료 연장은 막지 않는다. 순서가 뒤바뀌면(touch 를 return 뒤로 옮기면)
        // 키가 1시간에 사라지고 다음 샘플이 "직전 없음" 으로 읽혀 알림이 되살아난다.
        verify(stateStore, times(2)).touch(TANK_ID);
    }

    @Test
    @DisplayName("두 상태를 오가면 왕복마다 1회씩 나간다 — 넘쳤다 말랐다를 사용자가 안다")
    void alternatingStatesSendEachTime() {
        sample(TankLevelState.LOW);
        sample(TankLevelState.OVERFILL);
        sample(TankLevelState.LOW);
        sample(TankLevelState.OVERFILL);

        assertThat(sent).hasSize(4);
        assertThat(sent).allSatisfy(n ->
                assertThat(n.type()).isEqualTo(NotificationType.SENSOR_ABNORMAL));
    }

    @Test
    @DisplayName("정상 수위로 돌아오면 회복 알림이 나간다 — 그것도 전이다")
    void backToNormalSendsRecovery() {
        sample(TankLevelState.LOW);
        sent.clear();

        sample(TankLevelState.NORMAL);

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).type()).isEqualTo(NotificationType.SENSOR_RECOVERED);
        assertThat(state.get(SensorType.SALINITY).sev()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("정상이 이어지면 아무것도 하지 않는다 — '정상입니다' 가 3분마다 오면 안 된다")
    void sustainedNormalIsSilent() {
        sample(TankLevelState.NORMAL);
        sample(TankLevelState.NORMAL);
        sample(TankLevelState.NORMAL);

        assertThat(sent).isEmpty();
        verify(alertRecorder, never()).record(any(), any());
    }

    // ---------- 축이 상태라는 것 ----------

    @Test
    @DisplayName("🔴 baseline 이 낮으면 세 상태가 한 등급으로 접히는데, 그래도 전이가 잡힌다")
    void transitionSurvivesGradeCollapse() {
        // baseline 18.0 ppt → LOW 21.38 · NORMAL 18.00 · OVERFILL 15.55 로
        // 셋 다 여유폭 하한(24.60) 밖이라 WaterGrade 는 전부 CRITICAL 이다.
        // 등급 축이었다면 아래 두 샘플이 "변화 없음" 으로 읽혀 알림이 0건이었다.
        BigDecimal lowBaseline = new BigDecimal("18.0000");

        sample(lowBaseline, TankLevelState.OVERFILL);
        sent.clear();

        sample(lowBaseline, TankLevelState.LOW);

        assertThat(sent).as("등급은 같지만 상태가 달라 전이다").hasSize(1);
        assertThat(state.get(SensorType.SALINITY).sev()).isEqualTo("LOW");
    }

    @Test
    @DisplayName("Redis 에 남은 옛 등급 축 값도 전이로 읽힌다 — 배포 직후 어항당 한 건이 나가고 끝난다")
    void legacyGradeInRedisTransitionsOnce() {
        // 배포 전에는 sev 가 "CRITICAL" 이었다. 새 축의 이름과 달라 첫 샘플이 전이가 된다.
        state.put(SensorType.SALINITY,
                new JudgeState(new BigDecimal("36.2900"), "CRITICAL", "2026-08-05T00:00:00Z", 173L));

        sample(TankLevelState.LOW);
        assertThat(sent).as("옛 축 → 새 축으로 한 번 갈아탄다").hasSize(1);
        sent.clear();

        sample(TankLevelState.LOW);
        assertThat(sent).as("갈아탄 뒤에는 조용하다").isEmpty();
    }

    @Test
    @DisplayName("문구는 직전 상태의 염도로 고른다 — sev 에 등급이 없어도 '위험 → 정상' 을 구별한다")
    void previousStageComesFromStoredValue() {
        sample(TankLevelState.LOW);       // 36.29 → DANGER
        sample(TankLevelState.NORMAL);    // 회복

        // 회복 문구는 방향을 쓰지 않는다. 여기서 검증하는 것은 previousStage 계산이
        // WaterGrade.valueOf("LOW") 로 터지지 않고 저장된 값에서 단계를 되찾는다는 것이다.
        assertThat(sent).hasSize(2);
        assertThat(sent.get(1).type()).isEqualTo(NotificationType.SENSOR_RECOVERED);
        assertThat(sent.get(1).body()).isNotBlank();
    }

    // ---------- 고장·결측 ----------

    @Test
    @DisplayName("센서 고장이면 염도 행이 없어 판정할 것도 없다 — 상태도 그대로 남는다")
    void faultProducesNoSalinityRow() {
        sample(TankLevelState.LOW);
        sent.clear();

        // TelemetryMapper 는 FAULT 에서 SALINITY 행을 만들지 않는다. 수위 행만 들어온다.
        pipeline.process(TANK_ID, List.of(waterLevelRow(TankLevelState.FAULT)));

        assertThat(sent).isEmpty();
        assertThat(state.get(SensorType.SALINITY).sev())
                .as("고장 구간이 상태를 지우면 복구 순간에 최초 발생으로 오판된다").isEqualTo("LOW");
    }

    @Test
    @DisplayName("수위 행이 없으면 등급 축으로 떨어진다 — 판정을 건너뛰지는 않는다")
    void withoutWaterLevelRowFallsBackToGrade() {
        pipeline.process(TANK_ID, List.of(salinityRow(BASELINE, TankLevelState.LOW)));

        assertThat(sent).hasSize(1);
        assertThat(state.get(SensorType.SALINITY).sev()).isEqualTo("CRITICAL");
    }

    @Test
    @DisplayName("저장된 경보는 여전히 염도 경보다 — 축을 바꿨다고 행의 모양이 바뀌지 않는다")
    void alertRowShapeIsUnchanged() {
        sample(TankLevelState.LOW);

        org.mockito.ArgumentCaptor<Alert> captor = org.mockito.ArgumentCaptor.forClass(Alert.class);
        verify(alertRecorder, atLeastOnce()).record(captor.capture(), any());
        Alert saved = captor.getValue();

        assertThat(saved.getSensorType())
                .isEqualTo(com.smartfishtank.notification.entity.SensorType.SALINITY);
        assertThat(saved.getMeasuredValue())
                .as("ppt 값을 그대로 싣는다 — 반올림해 정밀도를 숨기지 않는다")
                .isEqualByComparingTo(ppt(BASELINE, TankLevelState.LOW));
    }

    // ---------- 헬퍼 ----------

    /** 실제 telemetry 한 건과 같은 모양 — 수위 행과 염도 행이 함께 온다. */
    private void sample(TankLevelState levelState) {
        sample(BASELINE, levelState);
    }

    private void sample(BigDecimal baseline, TankLevelState levelState) {
        pipeline.process(TANK_ID, List.of(
                waterLevelRow(levelState),
                salinityRow(baseline, levelState)));
    }

    private SensorReading waterLevelRow(TankLevelState levelState) {
        // TelemetryMapper 와 같은 인코딩을 쓴다 — 이 코드가 전이 축의 입력이다.
        return reading(SensorType.WATER_LEVEL,
                BigDecimal.valueOf(levelState.levelCode()), "STATE", levelState.name());
    }

    private SensorReading salinityRow(BigDecimal baseline, TankLevelState levelState) {
        return reading(SensorType.SALINITY, ppt(baseline, levelState), "ppt", "DERIVED");
    }

    /** 접점 높이 상수가 임시값이라 값을 적지 않고 계산한다. */
    private BigDecimal ppt(BigDecimal baseline, TankLevelState levelState) {
        return SalinityCalculator.estimatePpt(baseline, levelState).orElseThrow();
    }

    /** 5초 간격으로 이어지는 샘플. measuredAt 이 겹치면 실제 파이프라인에서 uq_reading 에 걸린다. */
    private SensorReading reading(SensorType type, BigDecimal value, String unit, String status) {
        LocalDateTime at = LocalDateTime.parse("2026-08-05T00:00:00").plusSeconds(5L * sequence++);
        return new SensorReading(null, TANK_ID, type, value, unit, status, at, at);
    }
}
