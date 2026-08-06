package com.smartfishtank.sensor.domain;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 증발 보존 산출.
 *
 * <p><b>높이를 직접 넘기는 형태로 검증한다.</b> {@link WaterLevelGeometry} 의 상수는
 * HW 실측이 오면 바뀔 임시값이라, 그 값에 기대는 단언을 쓰면 회신이 오는 날 테스트가
 * 무더기로 깨진다. 상수에 의존해도 되는 것은 <b>어떤 높이에서도 성립하는 성질</b>
 * (단조성·고장 처리)뿐이다.
 */
class SalinityCalculatorTest {

    /** 온보딩 기본값 SG 1.023 을 ppt 로 환산한 값. */
    private static final BigDecimal BASELINE_PPT = new BigDecimal("30.56");

    private static final BigDecimal BASELINE_HEIGHT = new BigDecimal("14.0");

    @Test
    @DisplayName("수위가 baseline 과 같으면 염도도 baseline 그대로다")
    void sameLevelKeepsBaseline() {
        Optional<BigDecimal> result =
                SalinityCalculator.estimatePpt(BASELINE_PPT, BASELINE_HEIGHT, BASELINE_HEIGHT);

        assertThat(result).hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("30.56"));
    }

    @Test
    @DisplayName("물이 절반으로 줄면 염도는 두 배가 된다")
    void halvingVolumeDoublesSalinity() {
        // 소금은 남고 물만 나간다. 이 한 줄이 이 티켓의 전부다.
        Optional<BigDecimal> result = SalinityCalculator.estimatePpt(
                BASELINE_PPT, new BigDecimal("14.0"), new BigDecimal("7.0"));

        assertThat(result).hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("61.12"));
    }

    @Test
    @DisplayName("물을 보충해 수위가 오르면 염도는 그만큼 묽어진다")
    void raisingLevelDilutes() {
        Optional<BigDecimal> result = SalinityCalculator.estimatePpt(
                BASELINE_PPT, new BigDecimal("14.0"), new BigDecimal("16.0"));

        // 30.56 × 14/16 = 26.74
        assertThat(result).hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("26.7400"));
    }

    @Test
    @DisplayName("정상 등급의 염도는 정확히 기준 염도다 — '정상이면 기준값' 이 이 계층의 계약이다")
    void normalEqualsBaseline() {
        // NORMAL 의 대표 높이를 h0(= BASELINE_LEVEL_CM)로 고르기 때문에 성립한다.
        // 이 단언이 깨지면 대표 높이 선택이 바뀐 것이다(WaterLevelGeometry javadoc 의 A안).
        //
        // ⚠️ UPPER_CONTACT_CM 과는 무관하다. 2026-08-06 실측으로 baseline 이 위 접점보다
        //    3.0cm 높다는 것이 확인됐다 — 둘을 같게 맞춰서 이 테스트를 통과시키지 마라.
        assertThat(estimate(TankLevelState.NORMAL)).isEqualByComparingTo(BASELINE_PPT);
    }

    @Test
    @DisplayName("주의 등급은 물이 줄어 염도가 기준보다 높다")
    void cautionIsMoreSalineThanBaseline() {
        assertThat(estimate(TankLevelState.CAUTION)).isGreaterThan(BASELINE_PPT);
    }

    @Test
    @DisplayName("위험 등급은 더 줄어 주의보다도 높다")
    void dangerIsMostSaline() {
        assertThat(estimate(TankLevelState.DANGER))
                .isGreaterThan(estimate(TankLevelState.CAUTION));
    }

    @Test
    @DisplayName("🔴 세 등급의 염도가 정상 < 주의 < 위험 순으로 단조다 — 뒤집히면 방향이 거짓이 된다")
    void threeGradesAreMonotonic() {
        // 접점 높이가 어떤 값으로 바뀌어도 이 순서는 깨지지 않아야 한다.
        // 2026-08-05 까지 정확히 이것이 뒤집혀 있었다 — 정상에 세 값 중 가장 낮은 26.3927 이
        // 들어가 "물이 줄었는데 염도가 내려간다" 를 저장하고 있었다.
        assertThat(estimate(TankLevelState.NORMAL))
                .isLessThan(estimate(TankLevelState.CAUTION));
        assertThat(estimate(TankLevelState.CAUTION))
                .isLessThan(estimate(TankLevelState.DANGER));
    }

    @Test
    @DisplayName("염도는 세 값만 가진다 — 연속값이 아니라 3단 계단이다")
    void yieldsExactlyThreeDistinctValues() {
        // 접점이 두 개뿐이라는 정밀도의 한계가 그대로 결과에 나타난다.
        assertThat(java.util.Set.of(
                estimate(TankLevelState.NORMAL),
                estimate(TankLevelState.CAUTION),
                estimate(TankLevelState.DANGER))).hasSize(3);
    }

    @Test
    @DisplayName("모든 등급이 염도를 갖는다 — 예전에는 고장 조합에서 값이 통째로 비었다")
    void everyGradeProducesAValue() {
        // FAULT 가 있던 시절에는 그 조합에서 행을 만들지 않았고, 등급이 뒤집혀 있어서
        // 실제로는 주의 구간 1148건이 통째로 비어 있었다. 이제 빈 등급이 없다.
        for (TankLevelState state : TankLevelState.values()) {
            assertThat(SalinityCalculator.estimatePpt(BASELINE_PPT, state))
                    .as("%s 는 염도를 가져야 한다", state).isPresent();
        }
    }

    @Test
    @DisplayName("baseline 이 없으면 염도를 산출하지 않는다")
    void missingBaselineProducesNothing() {
        assertThat(SalinityCalculator.estimatePpt(null, TankLevelState.NORMAL)).isEmpty();
        assertThat(SalinityCalculator.estimatePpt(null, BASELINE_HEIGHT, BASELINE_HEIGHT))
                .isEmpty();
    }

    @Test
    @DisplayName("상태가 없으면 염도를 산출하지 않는다")
    void missingStateProducesNothing() {
        assertThat(SalinityCalculator.estimatePpt(BASELINE_PPT, (TankLevelState) null)).isEmpty();
    }

    @Test
    @DisplayName("수위가 0 이면 나눗셈이 터지지 않고 빈 값을 돌려준다")
    void zeroHeightDoesNotThrow() {
        // 🔴 여기서 ArithmeticException 이 나가면 MQTT 콜백까지 올라가 Paho 가 연결을 끊고,
        //    그 뒤로 어떤 센서값도 들어오지 않는다. 염도 하나 때문에 파이프라인이 죽는다.
        assertThat(SalinityCalculator.estimatePpt(
                BASELINE_PPT, BASELINE_HEIGHT, BigDecimal.ZERO)).isEmpty();
    }

    @Test
    @DisplayName("음수 높이나 음수 baseline 은 성립하지 않는다")
    void negativeInputsProduceNothing() {
        assertThat(SalinityCalculator.estimatePpt(
                BASELINE_PPT, BASELINE_HEIGHT, new BigDecimal("-1.0"))).isEmpty();
        assertThat(SalinityCalculator.estimatePpt(
                new BigDecimal("-30.56"), BASELINE_HEIGHT, BASELINE_HEIGHT)).isEmpty();
    }

    private static BigDecimal estimate(TankLevelState state) {
        return SalinityCalculator.estimatePpt(BASELINE_PPT, state).orElseThrow();
    }
}
