package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Judgement;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.notification.entity.Direction;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.sensor.domain.TankLevelState;
import com.smartfishtank.sensor.entity.SensorReading;
import com.smartfishtank.sensor.entity.SensorType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 판정 규칙 단위 테스트. {@link SensorJudge} 는 순수 함수라 DB·Redis 없이 전부 검증된다.
 *
 * <p>이 클래스가 틀리면 나머지가 아무리 맞아도 잘못된 알림이 나간다.
 */
class SensorJudgeTest {

    private static final LocalDateTime MEASURED_AT = LocalDateTime.parse("2026-08-01T05:00:00");

    private final SensorJudge judge = new SensorJudge();

    /**
     * 흰동가리 도감 24.0~26.0 · 여유폭 1.0 · pH 7.9~8.3 · 여유폭 0.3
     * · 염도 26.60~33.20 ppt · 여유폭 2.0
     */
    private static final Map<SensorType, ThresholdBand> BANDS = Map.of(
            SensorType.TEMPERATURE,
            ThresholdBand.of(new BigDecimal("24.0"), new BigDecimal("26.0"), new BigDecimal("1.0")),
            SensorType.PH,
            ThresholdBand.of(new BigDecimal("7.9"), new BigDecimal("8.3"), new BigDecimal("0.3")),
            SensorType.SALINITY,
            ThresholdBand.of(new BigDecimal("26.60"), new BigDecimal("33.20"), new BigDecimal("2.0")));

    // ---------- 연속값 ----------

    @ParameterizedTest(name = "수온 {0} → {1}")
    @CsvSource({"25.0, NORMAL", "26.5, WARNING", "28.0, CRITICAL", "22.0, CRITICAL"})
    @DisplayName("수온은 도감 교집합 ± 여유폭으로 3단계가 된다")
    void temperature(String value, String grade) {
        Judgement j = judge.judge(reading(SensorType.TEMPERATURE, value, "C", "RAW"), BANDS).orElseThrow();

        assertThat(j.grade()).isEqualTo(grade);
        assertThat(j.sensorType()).isEqualTo(SensorType.TEMPERATURE);
        assertThat(j.measuredAt()).isEqualTo(MEASURED_AT);
    }

    @Test
    @DisplayName("pH 는 FE 하드코딩(7.6~8.6)과 같은 구간이 된다 — 도감 7.9~8.3 ± 0.3")
    void phMatchesFrontendConstants() {
        assertThat(grade("7.6", SensorType.PH)).isEqualTo("WARNING");
        assertThat(grade("8.6", SensorType.PH)).isEqualTo("WARNING");
        assertThat(grade("7.59", SensorType.PH)).isEqualTo("CRITICAL");
        assertThat(grade("8.61", SensorType.PH)).isEqualTo("CRITICAL");
        assertThat(grade("8.0", SensorType.PH)).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("이상이면 값·단위·방향·구간을 전부 들고 나온다 — 알림이 그때 그 값을 실어야 한다")
    void abnormalCarriesEverything() {
        Judgement j = judge.judge(reading(SensorType.TEMPERATURE, "28.0", "C", "RAW"), BANDS).orElseThrow();

        assertThat(j.abnormal()).isTrue();
        assertThat(j.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(j.stage()).isEqualTo(Stage.DANGER);
        // 내부 어휘다. FE 로 나갈 때 UP/DOWN 으로 변환된다.
        assertThat(j.direction()).isEqualTo(Direction.ABOVE);
        assertThat(j.measuredValue()).isEqualByComparingTo("28.0");
        assertThat(j.band()).isNotNull();
    }

    @Test
    @DisplayName("정상이면 방향이 없다 — 회복 문구는 높낮이를 쓰지 않는다")
    void normalHasNoDirection() {
        Judgement j = judge.judge(reading(SensorType.TEMPERATURE, "25.0", "C", "RAW"), BANDS).orElseThrow();

        assertThat(j.abnormal()).isFalse();
        assertThat(j.severity()).isEqualTo(Severity.INFO);
        assertThat(j.direction()).isNull();
        assertThat(j.measuredValue()).isEqualByComparingTo("25.0");
    }

    // ---------- 염도 ----------

    @ParameterizedTest(name = "염도 {0} ppt → {1}")
    @CsvSource({"30.56, NORMAL", "26.60, NORMAL", "33.20, NORMAL",
                "34.0, WARNING", "25.0, WARNING",
                "36.0, CRITICAL", "24.0, CRITICAL"})
    @DisplayName("염도도 도감 범위 ± 여유폭으로 3단계가 된다 — 센서가 없을 뿐 판정 규칙은 같다")
    void salinity(String value, String grade) {
        Judgement j = judge.judge(reading(SensorType.SALINITY, value, "ppt", "ESTIMATED"), BANDS)
                .orElseThrow();

        assertThat(j.grade()).isEqualTo(grade);
        assertThat(j.sensorType()).isEqualTo(SensorType.SALINITY);
    }

    /**
     * 물이 증발하면 소금이 남아 염도가 올라간다. 그때 필요한 조치는 <b>담수 보충</b>이고,
     * {@code AlertMessageFactory} 는 그 문장을 {@code direction} 으로 고른다.
     */
    @Test
    @DisplayName("증발로 염도가 올라가면 위쪽 위험이다 — 방향이 뒤집히면 '염분을 보충하라' 는 반대 안내가 나간다")
    void evaporationRaisesSalinityAbove() {
        Judgement j = judge.judge(reading(SensorType.SALINITY, "36.0", "ppt", "ESTIMATED"), BANDS)
                .orElseThrow();

        assertThat(j.abnormal()).isTrue();
        assertThat(j.direction()).isEqualTo(Direction.ABOVE);
        assertThat(j.stage()).isEqualTo(Stage.DANGER);
        assertThat(j.measuredValue()).as("추정치라도 값은 싣는다").isEqualByComparingTo("36.0");
    }

    /**
     * 🔴 회귀 방지. 값이 SG(1.023)면 예외도 로그도 없이 <b>영원히 CRITICAL + BELOW</b> 다.
     * 판정·저장은 ppt 로 하고 SG 변환은 FE 경계에서만 한다.
     */
    @Test
    @DisplayName("🔴 SG 를 그대로 넣으면 조용히 영원한 위험이 된다 — 내부 축은 ppt 다")
    void sgValueWouldBeSilentlyCritical() {
        Judgement j = judge.judge(reading(SensorType.SALINITY, "1.023", "SG", "ESTIMATED"), BANDS)
                .orElseThrow();

        assertThat(j.grade()).isEqualTo("CRITICAL");
        assertThat(j.direction()).isEqualTo(Direction.BELOW);
    }

    @Test
    @DisplayName("염도 구간이 없으면 판정하지 않는다 — 도감 범위가 비었거나 어종이 0행인 어항")
    void salinityWithoutBandIsSkipped() {
        assertThat(judge.judge(reading(SensorType.SALINITY, "36.0", "ppt", "ESTIMATED"), Map.of()))
                .isEmpty();
    }

    // ---------- 염도의 전이 축 (S15P11E205-258) ----------

    @ParameterizedTest(name = "{0} → grade {0} / stage {2}")
    @CsvSource({
            // 상태 · 그 상태의 염도(baseline 30.56 기준) · 표시 등급
            "LOW,      36.2900, DANGER",
            "NORMAL,   30.5600, NORMAL",
            "OVERFILL, 26.3927, CAUTION",
    })
    @DisplayName("🔴 염도의 grade 는 등급이 아니라 수위 상태다 — 전이가 사라지지 않는 축이어야 한다")
    void salinityGradeIsLevelState(TankLevelState state, String ppt, Stage stage) {
        Judgement j = judge.judge(reading(SensorType.SALINITY, ppt, "ppt", "DERIVED"), BANDS, state)
                .orElseThrow();

        // grade 는 Redis sev 로 들어가 전이를 재는 축이다.
        assertThat(j.grade()).isEqualTo(state.name());
        // 나머지 칸은 그대로 등급에서 나온다 — alert 행과 푸시 payload 모양이 바뀌지 않는다.
        assertThat(j.stage()).isEqualTo(stage);
        assertThat(j.measuredValue()).isEqualByComparingTo(new BigDecimal(ppt));
        assertThat(j.band()).isNotNull();
    }

    @Test
    @DisplayName("🔴 등급 축으로 보면 저수위와 과수위가 같은 등급이 되어 전이가 사라진다 — 이 티켓의 존재 이유")
    void waterGradeAxisCollapsesThreeStates() {
        // baseline 18.0 ppt 로 온보딩한 어항. SG 1.013 쯤이라 사용자가 실제로 넣을 수 있는 값이다.
        //   LOW      18.00 × 1.1875 = 21.3750   여유폭 하한 24.60 밖 → CRITICAL
        //   NORMAL   18.00                      여유폭 하한 24.60 밖 → CRITICAL
        //   OVERFILL 18.00 × 0.8636 = 15.5454   여유폭 하한 24.60 밖 → CRITICAL
        String low = "21.3750";
        String normal = "18.0000";
        String overfill = "15.5454";

        // 등급 축(수위 상태를 안 넘긴 경우) — 세 상태가 전부 같은 문자열이다.
        assertThat(gradeOf(low, null)).isEqualTo("CRITICAL");
        assertThat(gradeOf(normal, null)).isEqualTo("CRITICAL");
        assertThat(gradeOf(overfill, null)).isEqualTo("CRITICAL");

        // AlertPipeline 의 전이 판정은 이 문자열의 동등성뿐이다. 즉 물이 넘쳤다가 말라도
        // sev 가 그대로여서 알림이 한 건도 안 나간다. 그게 2일에 12건이던 알림의 정체다.
        assertThat(gradeOf(low, null)).isEqualTo(gradeOf(overfill, null));

        // 상태 축 — 같은 값인데도 셋이 갈라진다.
        assertThat(gradeOf(low, TankLevelState.LOW)).isEqualTo("LOW");
        assertThat(gradeOf(normal, TankLevelState.NORMAL)).isEqualTo("NORMAL");
        assertThat(gradeOf(overfill, TankLevelState.OVERFILL)).isEqualTo("OVERFILL");
        assertThat(gradeOf(low, TankLevelState.LOW))
                .isNotEqualTo(gradeOf(overfill, TankLevelState.OVERFILL));
    }

    @Test
    @DisplayName("수위 상태를 못 얻으면 등급 축으로 떨어진다 — 알림이 통째로 멈추는 것보다 낫다")
    void salinityFallsBackToGradeAxisWithoutState() {
        // 지금 WATER_LEVEL 알림이 0건이라 염도가 수위 이상을 알리는 유일한 창구다.
        // 축을 못 정했다고 판정을 건너뛰면 그 창구까지 닫힌다.
        assertThat(gradeOf("36.2900", null)).isEqualTo("CRITICAL");
        assertThat(gradeOf("36.2900", TankLevelState.FAULT)).isEqualTo("CRITICAL");
    }

    @Test
    @DisplayName("염도가 아닌 센서는 상태를 넘겨도 등급 축을 쓴다 — 수온에 수위 상태를 섞으면 안 된다")
    void otherSensorsIgnoreLevelState() {
        Judgement j = judge.judge(reading(SensorType.TEMPERATURE, "28.0", "C", "RAW"),
                BANDS, TankLevelState.OVERFILL).orElseThrow();

        assertThat(j.grade()).isEqualTo("CRITICAL");
    }

    @Test
    @DisplayName("2-인자 오버로드는 상태 없이 판정한다 — 염도가 관심사가 아닌 호출자용이다")
    void twoArgOverloadKeepsGradeAxis() {
        assertThat(judge.judge(reading(SensorType.SALINITY, "36.2900", "ppt", "DERIVED"), BANDS)
                .orElseThrow().grade()).isEqualTo("CRITICAL");
    }

    private String gradeOf(String ppt, TankLevelState state) {
        return judge.judge(reading(SensorType.SALINITY, ppt, "ppt", "DERIVED"), BANDS, state)
                .map(Judgement::grade).orElse(null);
    }

    // ---------- 암모니아 ----------

    @ParameterizedTest(name = "암모니아 {0} → severity {1} / stage {2}")
    @CsvSource({
            "SAFE,  INFO,     NORMAL",
            "ALERT, WARNING,  CAUTION",
            "ALARM, CRITICAL, WARNING",   // severity 는 TOXIC 과 같아지지만 stage 는 다르다
            "TOXIC, CRITICAL, DANGER"
    })
    @DisplayName("🔴 암모니아 4단계는 stage 에서만 살아남는다 — severity 는 ALARM 과 TOXIC 을 같게 만든다")
    void ammoniaKeepsFourGradesInStage(String level, Severity severity, Stage stage) {
        // TelemetryMapper 는 value 에 서수(0~3)를, status 에 등급 이름을 넣는다.
        Judgement j = judge.judge(reading(SensorType.AMMONIA, "2", "LEVEL", level), BANDS).orElseThrow();

        assertThat(j.grade()).isEqualTo(level);
        assertThat(j.severity()).isEqualTo(severity);
        assertThat(j.stage()).as("이 축이 없으면 FE 가 경고와 위험을 구분할 수 없다").isEqualTo(stage);
        assertThat(j.abnormal()).isEqualTo(!"SAFE".equals(level));
    }

    @ParameterizedTest(name = "수온 {0} → stage {1}")
    @CsvSource({"25.0, NORMAL", "26.5, CAUTION", "28.0, DANGER"})
    @DisplayName("연속값 센서는 3 → 3 매핑이라 stage 로 옮겨도 잃는 정보가 없다")
    void continuousStageMapping(String value, Stage stage) {
        Judgement j = judge.judge(reading(SensorType.TEMPERATURE, value, "C", "RAW"), BANDS).orElseThrow();

        assertThat(j.stage()).isEqualTo(stage);
        // WARNING 은 연속값 센서에서 나오지 않는다 — 지금은 암모니아 ALARM 전용이다.
        assertThat(j.stage()).isNotEqualTo(Stage.WARNING);
    }

    @Test
    @DisplayName("암모니아는 값을 싣지 않는다 — 서수 2 를 값으로 내보내면 평균이 무의미해진다")
    void ammoniaCarriesNoValue() {
        Judgement j = judge.judge(reading(SensorType.AMMONIA, "2", "LEVEL", "ALARM"), BANDS).orElseThrow();

        assertThat(j.measuredValue()).isNull();
        assertThat(j.direction()).isNull();
        assertThat(j.band()).isNull();
        // 측정 시각은 남긴다 — 언제 그 단계였는지는 알아야 한다.
        assertThat(j.measuredAt()).isEqualTo(MEASURED_AT);
    }

    @Test
    @DisplayName("계약에 없는 암모니아 등급은 판정하지 않는다 — HW 가 값을 추가해도 터지지 않는다")
    void unknownAmmoniaGradeIsSkipped() {
        assertThat(judge.judge(reading(SensorType.AMMONIA, "9", "LEVEL", "MELTDOWN"), BANDS)).isEmpty();
    }

    // ---------- 제외 대상 ----------

    @Test
    @DisplayName("수위·보충수는 판정 대상이 아니다 — 도감에 범위가 없고 값이 상태 코드다")
    void levelSensorsAreOutOfScope() {
        assertThat(judge.judge(reading(SensorType.WATER_LEVEL, "0", "STATE", "LOW"), BANDS)).isEmpty();
        assertThat(judge.judge(reading(SensorType.FRESHWATER_LEVEL, "0", "STATE", "EMPTY"), BANDS)).isEmpty();
    }

    @Test
    @DisplayName("구간이 없으면 판정하지 않는다 — 어종이 0행인 어항은 조용히 넘어간다")
    void noBandNoJudgement() {
        assertThat(judge.judge(reading(SensorType.TEMPERATURE, "28.0", "C", "RAW"), Map.of())).isEmpty();
    }

    // ---------- 헬퍼 ----------

    private String grade(String value, SensorType type) {
        return judge.judge(reading(type, value, "pH", "RAW"), BANDS).map(Judgement::grade).orElse(null);
    }

    private static SensorReading reading(SensorType type, String value, String unit, String status) {
        return new SensorReading(null, 1L, type, new BigDecimal(value), unit, status,
                MEASURED_AT, MEASURED_AT);
    }
}
