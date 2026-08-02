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
    @DisplayName("두 접점 모두 잠기면 과수위라 염도가 baseline 보다 낮다")
    void overfillIsLessSalineThanBaseline() {
        BigDecimal overfill = estimate(TankLevelState.OVERFILL);

        assertThat(overfill).isLessThan(BASELINE_PPT);
    }

    @Test
    @DisplayName("아래만 잠기면 정상 구간이라 염도가 baseline 근처다")
    void normalStaysNearBaseline() {
        BigDecimal normal = estimate(TankLevelState.NORMAL);

        // BASELINE_LEVEL_CM 을 두 접점의 중점으로 잡아 뒀으므로 정확히 baseline 이 된다.
        // 임시 상수가 결과를 왜곡하지 않는다는 사실을 여기서 고정한다.
        assertThat(normal).isEqualByComparingTo(BASELINE_PPT);
    }

    @Test
    @DisplayName("두 접점 모두 노출되면 증발이 진행돼 염도가 baseline 보다 높다")
    void lowIsMoreSalineThanBaseline() {
        BigDecimal low = estimate(TankLevelState.LOW);

        assertThat(low).isGreaterThan(BASELINE_PPT);
    }

    @Test
    @DisplayName("세 상태의 염도는 과수위 < 정상 < 저수위 순으로 단조다")
    void threeStatesAreMonotonic() {
        // 접점 높이가 어떤 값으로 바뀌어도 이 순서는 깨지지 않아야 한다.
        // 뒤집히면 "물이 줄었는데 염도가 내려간다" 는 물리적으로 틀린 값이 나간다.
        assertThat(estimate(TankLevelState.OVERFILL))
                .isLessThan(estimate(TankLevelState.NORMAL));
        assertThat(estimate(TankLevelState.NORMAL))
                .isLessThan(estimate(TankLevelState.LOW));
    }

    @Test
    @DisplayName("염도는 세 값만 가진다 — 연속값이 아니라 3단 계단이다")
    void yieldsExactlyThreeDistinctValues() {
        // 접점이 두 개뿐이라는 정밀도의 한계가 그대로 결과에 나타난다.
        // 5구간 밴드 중 최대 3개까지만 점등되는 근본 이유다.
        assertThat(java.util.Set.of(
                estimate(TankLevelState.OVERFILL),
                estimate(TankLevelState.NORMAL),
                estimate(TankLevelState.LOW))).hasSize(3);
    }

    @Test
    @DisplayName("센서 고장 조합으로는 염도를 산출하지 않는다")
    void faultProducesNothing() {
        // 고장난 센서로 만든 값을 흘려보내면 자동제어와 알림이 그것을 믿는다.
        assertThat(SalinityCalculator.estimatePpt(BASELINE_PPT, TankLevelState.FAULT)).isEmpty();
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
