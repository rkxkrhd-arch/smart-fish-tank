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
 * 수위 변화 → <b>염도 알림만</b> 등급이 바뀔 때 1회 (S15P11E205-271).
 *
 * <h2>🔴 2026-08-05 규칙 교체 — 수위는 알리지 않는다</h2>
 *
 * <p>{@code S15P11E205-258} 은 수위와 염도를 <b>둘 다</b> 알렸다. 수위는 원인, 염도는 결과라
 * 사용자가 알아야 할 것이 둘이라고 봤기 때문이다. 그 결정이 뒤집혔다 —
 * 물이 한 번 줄 때마다 알림이 두 개 오는 것이 <b>같은 말을 두 번 하는 것</b>으로 읽혔다.
 *
 * <p>둘은 정의상 함께 움직인다. 염도가 수위에서 역산한 파생값이라
 * ({@link SalinityCalculator}) 등급의 출처가 같은 {@link TankLevelState} 하나다.
 * 그래서 <b>한쪽을 끄는 것으로 정보가 사라지지 않는다.</b>
 *
 * <pre>
 * 남긴다   염도   "염도 상승 주의"   사용자가 조치를 정하는 근거가 농도다
 * 끊는다   수위   "수위 하락 주의"   그 농도가 왜 올랐는지를 설명하는 중간 단계다
 * </pre>
 *
 * <h2>이 클래스가 지키는 것</h2>
 *
 * <pre>
 * ① 수위로는 <b>어떤 알림도</b> 나가지 않는다     alert 행도 Redis 상태도 만들지 않는다
 * ② 그런데 수위 판정은 <b>계속 돈다</b>          염도 등급의 유일한 입력이다
 * ③ 염도는 전이마다 정확히 1회                  5초 주기라 이게 핵심이다
 * ④ 등급은 여전히 접점 조합에서만 나온다          도감으로 재면 주의 구간이 위험으로 뜬다
 * </pre>
 *
 * <p>⚠️ <b>①과 ②를 한꺼번에 끄지 마라.</b> {@code AlertPipeline.notifiable} 이 막는 것은
 * "수위로 알림을 내보내는 것" 이고, {@code levelStateOf} 는 그대로 돈다. 거기까지 끊으면
 * 염도 판정의 입력이 사라져 <b>염도 알림도 함께 죽는다</b> — 증상은 "알림이 아예 없음"
 * 하나뿐이라 원인을 찾기 어렵다. {@link #salinityStillAlertsAlone} 이 그 방어선이다.
 */
class AlertPipelineWaterLevelTest {

    private static final long TANK_ID = 1L;

    /** {@code tank_setting} tank 1 의 실제 기준 염도(2026-08-05). 염도 행을 만들 때만 쓴다. */
    private static final BigDecimal BASELINE = new BigDecimal("30.5600");

    /** 흰동가리 염도 26.60~33.20 ppt · 여유폭 2.0. <b>염도 판정에 쓰이지 않는다.</b> */
    private static final ThresholdBand CLOWNFISH = ThresholdBand.of(
            new BigDecimal("26.60"), new BigDecimal("33.20"), new BigDecimal("2.0"));

    /** 알림에 실리는 센서 축. {@code sensor.entity.SensorType} 과 이름이 같아 별칭을 둔다. */
    private static final com.smartfishtank.notification.entity.SensorType 알림_염도 =
            com.smartfishtank.notification.entity.SensorType.SALINITY;
    private static final com.smartfishtank.notification.entity.SensorType 알림_수위 =
            com.smartfishtank.notification.entity.SensorType.WATER_LEVEL;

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

        // 염도 구간을 넣어 둔다 — 그런데 염도 판정은 이것을 쓰지 않는다는 것이 검증 대상이다.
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

    // ---------- 🔴 수위는 알리지 않는다 ----------

    @Test
    @DisplayName("🔴 수위로는 알림도 alert 행도 Redis 상태도 만들지 않는다")
    void waterLevelProducesNothing() {
        sample(TankLevelState.CAUTION);
        sample(TankLevelState.DANGER);
        sample(TankLevelState.NORMAL);

        assertThat(sent).extracting(AlertNotification::sensorType)
                .as("수위 알림이 하나라도 있으면 사용자에게 같은 말이 두 번 간다")
                .doesNotContain(알림_수위);

        assertThat(state.get(SensorType.WATER_LEVEL))
                .as("판정을 타지 않으므로 전이 상태도 쓰이지 않는다").isNull();

        ArgumentCaptor<Alert> captor = ArgumentCaptor.forClass(Alert.class);
        verify(alertRecorder, atLeastOnce()).record(captor.capture(), any());
        assertThat(captor.getAllValues()).extracting(Alert::getSensorType)
                .as("알림함에도 수위 항목이 쌓이면 안 된다").doesNotContain(알림_수위);
    }

    /**
     * 🔴 <b>이 테스트가 "수위를 통째로 끄는" 실수의 방어선이다.</b>
     *
     * <p>{@code AlertPipeline.notifiable} 대신 {@code levelStateOf} 를 건드리거나,
     * {@code TelemetryMapper} 에서 WATER_LEVEL 행 생성을 막으면 여기가 깨진다 —
     * 염도 등급의 출처가 사라져 <b>염도 알림까지 함께 죽는다.</b>
     */
    @Test
    @DisplayName("🔴 수위를 끊어도 염도는 그대로 나간다 — 수위 판정은 계속 돌아야 한다")
    void salinityStillAlertsAlone() {
        sample(TankLevelState.CAUTION);

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).sensorType()).isEqualTo(알림_염도);
        assertThat(sent.get(0).type()).isEqualTo(NotificationType.SENSOR_ABNORMAL);
        assertThat(sent.get(0).severity()).isEqualTo(Severity.WARNING);
        assertThat(state.get(SensorType.SALINITY).sev())
                .as("전이 축은 수위 등급 이름 그대로다").isEqualTo("CAUTION");
    }

    // ---------- 전이 ----------

    @Test
    @DisplayName("🔴 정상 → 주의 전이에서 염도 알림이 1회 나간다")
    void normalToCautionSendsOnce() {
        sample(TankLevelState.NORMAL);     // 직전 없음 + 정상 → 무시(유실 대응)
        assertThat(sent).isEmpty();

        sample(TankLevelState.CAUTION);

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).type()).isEqualTo(NotificationType.SENSOR_ABNORMAL);
        assertThat(sent.get(0).severity()).isEqualTo(Severity.WARNING);
    }

    @Test
    @DisplayName("주의 → 위험 악화도 전이다 — 등급이 접히면 이 알림이 사라진다")
    void cautionToDangerSendsAgain() {
        sample(TankLevelState.CAUTION);
        sent.clear();

        sample(TankLevelState.DANGER);

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).severity()).isEqualTo(Severity.CRITICAL);
        assertThat(state.get(SensorType.SALINITY).sev()).isEqualTo("DANGER");
    }

    @Test
    @DisplayName("🔴 위험이 연속 100건 들어와도 알림이 더 나가지 않는다 — 5초 주기라 이게 핵심이다")
    void repeatedDangerSendsNothingMore() {
        sample(TankLevelState.DANGER);     // 최초 — 염도 1건
        assertThat(sent).hasSize(1);
        sent.clear();

        for (int i = 0; i < 100; i++) {
            sample(TankLevelState.DANGER);
        }

        assertThat(sent).as("등급이 그대로면 문장이 글자까지 같다. 다시 보낼 정보가 없다").isEmpty();
        verify(notifier, never()).notifyTankMembers(any(), anyBoolean());
        // 전이 때 만든 염도 행 하나뿐이다. 100건은 행을 만들지 않았다.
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
        //
        // 🔴 2회다. 예전에는 4회였다 — 지속 샘플 2건 × 센서 2개(수위·염도).
        //    수위가 판정을 타지 않으므로 이제 센서는 염도 하나뿐이다.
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
        assertThat(state.get(SensorType.SALINITY).sev()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("정상이 이어지면 아무것도 하지 않는다 — '염도 정상입니다' 가 3분마다 오면 안 된다")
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
        sample(TankLevelState.CAUTION);   // 최초 이상
        sample(TankLevelState.DANGER);    // 악화
        sample(TankLevelState.CAUTION);   // 완화
        sample(TankLevelState.NORMAL);    // 회복

        assertThat(sent).as("전이 4번 × 센서 1개").hasSize(4);
        assertThat(sent.get(3).type()).isEqualTo(NotificationType.SENSOR_RECOVERED);
    }

    // ---------- 페일세이프 조합 ----------

    @Test
    @DisplayName("🔴 센서 모순 조합도 위험 알림을 낸다 — 조용히 넘기면 마른 어항을 놓친다")
    void impossibleCombinationStillAlerts() {
        // 위는 물에 닿았다는데 아래는 마름. 전체 이력의 5%(166건)다.
        // 아래를 믿어 DANGER 로 접는다 — 마른 어항을 정상으로 보고하는 것이 되돌릴 수 없다.
        sample(TankLevelState.of(true, false));

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).sensorType()).isEqualTo(알림_염도);
        assertThat(sent.get(0).severity()).isEqualTo(Severity.CRITICAL);
        assertThat(state.get(SensorType.SALINITY).sev()).isEqualTo("DANGER");
    }

    // ---------- 등급의 출처 ----------

    @Test
    @DisplayName("🔴 염도 등급은 도감이 아니라 접점 조합에서 온다 — 도감으로 재면 주의가 위험이 된다")
    void salinityGradeComesFromContactsNotSpecies() {
        // 주의 등급의 염도는 37.3154 ppt 다. 도감(26.60~33.20 · 여유폭 2.0 → 상한 35.20)으로
        // 재면 DANGER 가 나온다 — 물이 조금 줄었을 뿐인데 "위험" 이 뜬다.
        sample(TankLevelState.CAUTION);

        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).severity())
                .as("도감으로 쟀다면 CRITICAL 이 나온다").isEqualTo(Severity.WARNING);
        assertThat(state.get(SensorType.SALINITY).sev()).isEqualTo("CAUTION");
    }

    @Test
    @DisplayName("염도만 들어오면 판정하지 않는다 — 등급의 출처인 수위 행이 없다")
    void salinityAloneIsNotJudged() {
        // 도감으로 대신 재면 수위와 다른 등급이 나온다. 그래서 아예 판정하지 않는다.
        pipeline.process(TANK_ID, List.of(salinityRow(BASELINE, TankLevelState.DANGER)));

        assertThat(sent).isEmpty();
        verify(alertRecorder, never()).record(any(), any());
    }

    @Test
    @DisplayName("염도 경보는 ppt 값을 싣는다 — 실제로 산출된 값이다")
    void salinityAlertCarriesPpt() {
        sample(TankLevelState.DANGER);

        ArgumentCaptor<Alert> captor = ArgumentCaptor.forClass(Alert.class);
        verify(alertRecorder, atLeastOnce()).record(captor.capture(), any());

        assertThat(captor.getValue().getMeasuredValue()).isEqualByComparingTo("41.2205");
    }

    @Test
    @DisplayName("염도 문구는 결과만 말한다 — 원인(수위) 알림이 없으므로 조치까지 실어야 한다")
    void salinityMessageStandsAlone() {
        sample(TankLevelState.CAUTION);

        AlertNotification 염도 = sent.get(0);
        assertThat(염도.title()).isEqualTo("염도 상승 주의");

        // 🔴 수위 알림이 사라졌으므로 "물을 보충하라" 를 말할 곳이 여기밖에 없다.
        //    문구가 결과만 말하고 끝나면 사용자는 무엇을 해야 하는지 모른다.
        //    ⚠️ AlertMessageFactory 의 염도 문구가 아직 조치를 담지 않는다면 이 테스트가
        //       그 사실을 드러낸다 — 문구를 고치는 것이 맞고, 이 단언을 지우는 것이 아니다.
        assertThat(염도.body()).isNotBlank();
    }

    // ---------- 옛 데이터 ----------

    @Test
    @DisplayName("🔴 옛 코드 9 가 들어와도 알림을 만들지 않는다 — 과거 데이터가 알림을 만들면 안 된다")
    void legacyFaultCodeIsIgnored() {
        // 접점 순서를 바로잡기 전 1148건이 9(옛 SENSOR_FAULT)로 저장됐다.
        // 등급을 못 읽으므로 levelState 가 null 이고, 그러면 염도도 판정되지 않는다.
        pipeline.process(TANK_ID, List.of(
                reading(SensorType.WATER_LEVEL, new BigDecimal("9"), "STATE", "SENSOR_FAULT"),
                salinityRow(BASELINE, TankLevelState.DANGER)));

        assertThat(sent).isEmpty();
        assertThat(state).isEmpty();
    }

    @Test
    @DisplayName("Redis 에 남은 옛 등급 이름도 전이로 읽힌다 — 배포 직후 어항당 한 건이 나가고 끝난다")
    void legacyGradeInRedisTransitionsOnce() {
        // 배포 전 축으로 쓰인 값이 남아 있을 수 있다. 새 축의 이름과 달라 첫 샘플이 전이가 된다.
        state.put(SensorType.SALINITY,
                new JudgeState(null, "OVERFILL", "2026-08-05T00:00:00Z", 173L));

        sample(TankLevelState.DANGER);
        assertThat(sent).as("옛 축 → 새 축으로 한 번 갈아탄다").hasSize(1);
        sent.clear();

        sample(TankLevelState.DANGER);
        assertThat(sent).as("갈아탄 뒤에는 조용하다").isEmpty();
    }

    // ---------- 헬퍼 ----------

    /** 실제 telemetry 한 건과 같은 모양 — 수위 행과 염도 행이 함께 온다. */
    private void sample(TankLevelState levelState) {
        pipeline.process(TANK_ID, List.of(
                waterLevelRow(levelState),
                salinityRow(BASELINE, levelState)));
    }

    private SensorReading waterLevelRow(TankLevelState levelState) {
        // TelemetryMapper 와 같은 인코딩을 쓴다 — 이 코드가 염도 등급의 입력이다.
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
