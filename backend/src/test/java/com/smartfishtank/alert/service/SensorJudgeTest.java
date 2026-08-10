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

    // ---------- 염도의 판정 축 (S15P11E205-258) ----------

    @ParameterizedTest(name = "수위 {0} → grade {0} / stage {2}")
    @CsvSource({
            "NORMAL,  30.5600, NORMAL",
            "CAUTION, 37.3154, CAUTION",
            "DANGER,  41.2205, DANGER",
    })
    @DisplayName("🔴 염도 등급은 수위에서 온다 — 도감으로 재면 수위와 다른 등급이 나온다")
    void salinityGradeComesFromLevelState(TankLevelState state, String ppt, Stage stage) {
        Judgement j = judge.judge(reading(SensorType.SALINITY, ppt, "ppt", "DERIVED"), BANDS, state)
                .orElseThrow();

        assertThat(j.grade()).as("전이 축도 수위와 같은 값이다").isEqualTo(state.name());
        assertThat(j.stage()).isEqualTo(stage);
        assertThat(j.band()).as("도감으로 재지 않는다는 사실이 여기 남는다").isNull();
    }

    @Test
    @DisplayName("🔴 도감으로 재면 주의 수위에 위험이 뜬다 — 그래서 도감을 쓰지 않는다")
    void speciesBandWouldContradictTheWaterLevel() {
        // 주의 등급의 염도 37.3154 은 여유폭 상한 35.20 을 넘는다.
        // 도감 축이었다면 "수위 주의" 와 "염도 위험" 이 같은 순간에 동시에 뜬다.
        assertThat(BANDS.get(SensorType.SALINITY).classify(new BigDecimal("37.3154")))
                .as("도감 축의 결과").isEqualTo(com.smartfishtank.alert.domain.WaterGrade.CRITICAL);

        // 실제 판정은 수위를 따라 주의다.
        assertThat(judge.judge(reading(SensorType.SALINITY, "37.3154", "ppt", "DERIVED"),
                BANDS, TankLevelState.CAUTION).orElseThrow().stage())
                .isEqualTo(Stage.CAUTION);
    }

    @Test
    @DisplayName("염도는 값을 싣고 방향은 항상 상승이다 — 물이 줄면 소금이 남아 올라가기만 한다")
    void salinityCarriesValueAndRisesOnly() {
        Judgement j = judge.judge(reading(SensorType.SALINITY, "41.2205", "ppt", "DERIVED"),
                BANDS, TankLevelState.DANGER).orElseThrow();

        assertThat(j.measuredValue()).as("ppt 는 실제 산출값이다").isEqualByComparingTo("41.2205");
        assertThat(j.direction()).isEqualTo(Direction.ABOVE);
    }

    @Test
    @DisplayName("정상 염도에는 방향이 없다 — 회복 문구는 높낮이를 쓰지 않는다")
    void normalSalinityHasNoDirection() {
        Judgement j = judge.judge(reading(SensorType.SALINITY, "30.5600", "ppt", "DERIVED"),
                BANDS, TankLevelState.NORMAL).orElseThrow();

        assertThat(j.abnormal()).isFalse();
        assertThat(j.direction()).isNull();
    }

    @Test
    @DisplayName("🔴 수위 등급이 없으면 염도를 판정하지 않는다 — 도감으로 대신 재지 않는다")
    void salinityWithoutLevelStateIsNotJudged() {
        // 구간이 있어도 판정하지 않는다. 도감으로 재면 수위와 등급이 갈라진다.
        assertThat(judge.judge(reading(SensorType.SALINITY, "36.0", "ppt", "DERIVED"), BANDS))
                .isEmpty();
    }

    // ---------- 수위 (S15P11E205-258) ----------

    @ParameterizedTest(name = "코드 {0} → {1} / stage {2}")
    @CsvSource({
            "0, DANGER,  DANGER",
            "1, CAUTION, CAUTION",
            "2, NORMAL,  NORMAL",
    })
    @DisplayName("수위는 저장된 등급 코드로 판정한다 — 도감도 여유폭도 쓰지 않는다")
    void waterLevelJudgedFromCode(String code, String grade, Stage stage) {
        Judgement j = judge.judge(reading(SensorType.WATER_LEVEL, code, "STATE", grade), BANDS)
                .orElseThrow();

        assertThat(j.grade()).as("전이 축이다").isEqualTo(grade);
        assertThat(j.stage()).isEqualTo(stage);
        assertThat(j.sensorType()).isEqualTo(SensorType.WATER_LEVEL);
    }

    @Test
    @DisplayName("수위는 구간이 없어도 판정된다 — 어종이 0행인 어항에서도 물이 마르면 알려야 한다")
    void waterLevelNeedsNoBand() {
        Judgement j = judge.judge(reading(SensorType.WATER_LEVEL, "0", "STATE", "DANGER"), Map.of())
                .orElseThrow();

        assertThat(j.abnormal()).isTrue();
        assertThat(j.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(j.band()).as("도감에 수위 범위가 없다").isNull();
    }

    @Test
    @DisplayName("수위는 값을 싣지 않는다 — 등급 코드를 값으로 내보내면 '평균 수위 1.4' 가 생긴다")
    void waterLevelCarriesNoValue() {
        Judgement j = judge.judge(reading(SensorType.WATER_LEVEL, "1", "STATE", "CAUTION"), BANDS)
                .orElseThrow();

        assertThat(j.measuredValue()).isNull();
        // 방향은 늘 BELOW 다 — 물은 내려가기만 한다. 그 고정값이 "수위 하락 주의" 문구를 만들고,
        // 염도의 "염도 상승 주의" 와 나란히 놓이면 원인과 결과가 한 쌍으로 읽힌다.
        assertThat(j.direction()).isEqualTo(Direction.BELOW);
    }

    @Test
    @DisplayName("정상 수위는 이상치가 아니다 — 회복 알림에만 쓰인다")
    void normalWaterLevelIsNotAbnormal() {
        Judgement j = judge.judge(reading(SensorType.WATER_LEVEL, "2", "STATE", "NORMAL"), BANDS)
                .orElseThrow();

        assertThat(j.abnormal()).isFalse();
        assertThat(j.severity()).isEqualTo(Severity.INFO);
    }

    @Test
    @DisplayName("🔴 옛 코드 9 는 판정하지 않는다 — 접점 순서를 바로잡기 전 행이 알림을 만들면 안 된다")
    void legacyFaultCodeIsNotJudged() {
        assertThat(judge.judge(reading(SensorType.WATER_LEVEL, "9", "STATE", "SENSOR_FAULT"), BANDS))
                .isEmpty();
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
    @DisplayName("보충수는 판정 대상이 아니다 — 보충통이라 어종 기준과 무관하다")
    void freshwaterIsOutOfScope() {
        // 어항 수위(WATER_LEVEL)는 2026-08-05 부터 판정한다. 보충통은 여전히 제외다 —
        // 그쪽이 비면 자동 급수가 멈추는 것이지 물고기가 사는 물이 변하는 것은 아니다.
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
