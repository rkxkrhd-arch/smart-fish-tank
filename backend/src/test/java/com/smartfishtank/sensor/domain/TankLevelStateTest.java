package com.smartfishtank.sensor.domain;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.WaterGrade;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 접점 두 개의 조합 판정. <b>이 클래스가 틀리면 수위·염도가 전부 틀린다.</b>
 *
 * <h2>왜 이름을 위/아래로 부르는가</h2>
 *
 * <p>payload 의 {@code tankNormal}·{@code tankAbnormal} 을 그대로 쓰면 "normal 이 참인데
 * 등급이 CAUTION" 같은 읽을 수 없는 문장이 나온다. 게다가 <b>그 이름이 위치를 반대로 말한다</b> —
 * {@code tankNormal} 이 위, {@code tankAbnormal} 이 아래다. 그 착각으로 2026-08-05 까지
 * 정상을 과수위로, 주의를 센서 고장으로 기록하고 있었다.
 *
 * <h2>실측으로 검증된 진리표다</h2>
 *
 * <p>전체 이력 3021건의 분포가 이 표와 정확히 맞는다 — 그중 물리적으로 불가능한 조합이
 * 166건(5%) 관측되고, 그것을 어디로 보낼지가 이 클래스의 가장 중요한 판단이다.
 */
class TankLevelStateTest {

    @ParameterizedTest(name = "위={0} 아래={1} → {2}")
    @DisplayName("접점 조합 네 가지를 전수 판정한다 — 실측 분포와 일치한다")
    @CsvSource({
            // 위(tankNormal) · 아래(tankAbnormal) · 기대 등급 · 실측 건수
            "true,  true,  NORMAL",    // 둘 다 물에 닿음 = 기준 수위 이상        894건
            "false, true,  CAUTION",   // 위만 노출 = 물이 줄기 시작              1148건
            "false, false, DANGER",    // 아래도 노출 = 많이 줄었다                813건
            "true,  false, DANGER",    // 불가능 조합 → 페일세이프로 위험          166건
    })
    void classifiesAllFourCombinations(boolean upperWet, boolean lowerWet, TankLevelState expected) {
        assertThat(TankLevelState.of(upperWet, lowerWet)).isEqualTo(expected);
    }

    @Test
    @DisplayName("🔴 위는 닿았는데 아래가 마른 조합은 위험이다 — 페일세이프. 정상으로 흘리면 물고기가 죽는다")
    void impossibleCombinationFailsSafeToDanger() {
        // 물이 아래를 채우지 않고 위에만 있을 수는 없다. 즉 센서 하나가 고장난 상태다.
        // 위를 믿으면 NORMAL, 아래를 믿으면 DANGER 인데 두 오류의 대가가 대칭이 아니다 —
        // 거짓 경보는 사용자가 확인하고 넘기면 끝이지만 마른 어항을 놓치면 되돌릴 수 없다.
        //
        // 🔴 이 단언을 NORMAL 로 바꾸지 마라. "위 센서가 물을 봤으니 물이 있다" 는 추론이
        //    그럴듯해서 되돌리려는 유혹이 있는데, 그 조합이 나온 자체가 센서를 믿을 수
        //    없다는 증거다. 전체 이력의 5%(166건)라 드문 예외도 아니다.
        assertThat(TankLevelState.of(true, false)).isEqualTo(TankLevelState.DANGER);
    }

    @Test
    @DisplayName("아래 센서가 마르면 위와 무관하게 위험이다 — 규칙이 한 줄로 시작하는 이유")
    void lowerSensorDecidesDangerAlone() {
        assertThat(TankLevelState.of(true, false)).isEqualTo(TankLevelState.DANGER);
        assertThat(TankLevelState.of(false, false)).isEqualTo(TankLevelState.DANGER);
    }

    @Test
    @DisplayName("과수위 상태는 없다 — 넘침을 감지할 접점이 없고 HW 에 배수 경로도 없다")
    void thereIsNoOverfillState() {
        // 두 접점이 모두 닿은 것이 정상의 정의이고, 그 위로는 구별할 수단이 없다.
        // -219 에서 GP12 가 저수위 담수 보충 펌프로 바뀌며 배수 동작도 펌웨어에서 사라졌다.
        assertThat(TankLevelState.values()).hasSize(3);
        assertThat(TankLevelState.of(true, true)).isEqualTo(TankLevelState.NORMAL);
    }

    // ---------- 등급 축 ----------

    @ParameterizedTest(name = "{0} → grade {1} / stage {2}")
    @DisplayName("등급·표시단계로 3 → 3 무손실 변환된다 — 수온·pH 와 같은 규칙을 태운다")
    @CsvSource({
            "NORMAL,  NORMAL,   NORMAL",
            "CAUTION, WARNING,  CAUTION",
            "DANGER,  CRITICAL, DANGER",
    })
    void mapsToGradeAndStage(TankLevelState state, WaterGrade grade, Stage stage) {
        assertThat(state.grade()).isEqualTo(grade);
        assertThat(state.stage()).isEqualTo(stage);
    }

    @Test
    @DisplayName("정상만 이상치가 아니다")
    void onlyNormalIsNotAbnormal() {
        assertThat(TankLevelState.NORMAL.abnormal()).isFalse();
        assertThat(TankLevelState.CAUTION.abnormal()).isTrue();
        assertThat(TankLevelState.DANGER.abnormal()).isTrue();
    }

    // ---------- 저장 코드 왕복 ----------

    @ParameterizedTest(name = "{0} ↔ {1}")
    @DisplayName("등급과 저장 코드가 왕복한다 — 이 왕복이 수위 알림 전이의 입력이다")
    @CsvSource({
            "DANGER,  0",
            "CAUTION, 1",
            "NORMAL,  2",
    })
    void levelCodeRoundTrips(TankLevelState state, int code) {
        assertThat(state.levelCode()).isEqualTo(code);
        assertThat(TankLevelState.ofLevelCode(new BigDecimal(code))).isEqualTo(state);
    }

    @Test
    @DisplayName("코드 오름차순이 수위 오름차순이다 — 9 가 사라져 대소 비교가 성립한다")
    void codesAreOrderedByWaterLevel() {
        // 예전에는 FAULT=9 때문에 정렬에 쓸 수 없었다. 등급이 셋으로 정리되면서 그 예외가 없다.
        assertThat(TankLevelState.DANGER.levelCode())
                .isLessThan(TankLevelState.CAUTION.levelCode());
        assertThat(TankLevelState.CAUTION.levelCode())
                .isLessThan(TankLevelState.NORMAL.levelCode());
    }

    @Test
    @DisplayName("DECIMAL(10,4) 스케일이 붙어도 같은 등급이다 — 호출자가 sensor_reading.value 를 그대로 넘긴다")
    void scaleDoesNotChangeState() {
        assertThat(TankLevelState.ofLevelCode(new BigDecimal("2.0000")))
                .isEqualTo(TankLevelState.NORMAL);
        assertThat(TankLevelState.ofLevelCode(new BigDecimal("0.0000")))
                .isEqualTo(TankLevelState.DANGER);
    }

    @Test
    @DisplayName("🔴 옛 코드 9 는 null 이다 — 접점 순서를 바로잡기 전 행이 알림을 만들면 안 된다")
    void legacyFaultCodeIsUnknown() {
        // 옛 SENSOR_FAULT=9 로 저장된 1148건이 실제로는 CAUTION 이었다. 그렇다고 여기서
        // 9 를 CAUTION 으로 매핑하면 과거 데이터가 새 알림을 만든다 — 모른다고 답하는 것이 맞다.
        assertThat(TankLevelState.ofLevelCode(new BigDecimal("9"))).isNull();
    }

    @Test
    @DisplayName("모르는 코드와 null 은 예외가 아니라 null 이다 — MQTT 콜백에서 던지면 연결이 끊긴다")
    void unknownCodeIsNullNotThrow() {
        assertThat(TankLevelState.ofLevelCode(null)).isNull();
        assertThat(TankLevelState.ofLevelCode(new BigDecimal("3"))).isNull();
        assertThat(TankLevelState.ofLevelCode(new BigDecimal("-1"))).isNull();
    }
}
