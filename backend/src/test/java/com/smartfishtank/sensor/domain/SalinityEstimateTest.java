package com.smartfishtank.sensor.domain;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 추정 염도에 <b>판정 결과({@code stage})가 함께 붙는지</b>를 본다.
 *
 * <p>왜 값만으로 부족한가 — 앱은 {@code SALINITY_BAND} 를 SG 로 갖고 있고 그건 5단계다.
 * 그런데 우리 값은 접점이 두 개뿐이라 <b>세 구간짜리 계단</b>이다. {@code stage} 를 안 주면
 * 앱이 세 구간짜리 추정치를 5단계 밴드에 밀어넣게 되고, 그 순간 앱과 서버가 서로 다른
 * 임계값을 갖는다. 임계값 정본은 백엔드다.
 *
 * <p>{@link WaterLevelGeometry} 상수는 HW 실측이 오면 바뀔 임시값이라, 여기서는
 * <b>어떤 높이에서도 성립하는 성질</b>만 단언한다. 자리수가 걸린 단언은 ppt 를 직접 넘긴다.
 */
class SalinityEstimateTest {

    /** 온보딩 기본값 SG 1.023 을 ppt 로 환산한 값. */
    private static final BigDecimal BASELINE_PPT = new BigDecimal("30.56");

    /** 흰동가리 도감 26.60~33.20 ppt · 여유폭 2.0 */
    private static final ThresholdBand BAND = ThresholdBand.of(
            new BigDecimal("26.60"), new BigDecimal("33.20"), new BigDecimal("2.0"));

    // ---------- stage ----------

    @ParameterizedTest(name = "{0} ppt → {1}")
    @CsvSource({"30.56, NORMAL", "26.60, NORMAL", "33.20, NORMAL",
                "34.0, CAUTION", "25.0, CAUTION",
                "36.0, DANGER", "24.0, DANGER"})
    @DisplayName("추정 염도에 판정 결과가 함께 붙는다 — 앱이 밴드를 다시 나누지 않는다")
    void stageRidesAlongWithTheValue(String ppt, Stage stage) {
        SalinityEstimate estimate =
                SalinityEstimate.of(new BigDecimal(ppt), TankLevelState.LOW, BAND);

        assertThat(estimate.stage()).isEqualTo(stage);
    }

    @Test
    @DisplayName("구간이 없으면 stage 는 null 이고 값만 낸다 — 어종이 0행이면 판정할 근거가 없다")
    void noBandMeansNoStageButStillAValue() {
        SalinityEstimate estimate =
                SalinityEstimate.of(BASELINE_PPT, TankLevelState.NORMAL, null);

        assertThat(estimate.stage()).as("모르는 것을 NORMAL 로 지어내지 않는다").isNull();
        assertThat(estimate.ppt()).isEqualByComparingTo(BASELINE_PPT);
    }

    /**
     * 🔴 {@code Stage.WARNING} 은 암모니아 {@code ALARM} 전용이다. 염도는 연속값 판정이라
     * 3 → 3 매핑이고, 여기서 {@code WARNING} 이 나오면 축이 섞인 것이다.
     */
    @Test
    @DisplayName("🔴 염도 stage 에 WARNING 은 없다 — 그 칸은 암모니아 ALARM 전용이다")
    void salinityNeverProducesWarningStage() {
        for (String ppt : new String[]{"20.0", "26.0", "30.56", "34.0", "40.0"}) {
            assertThat(SalinityEstimate.of(new BigDecimal(ppt), TankLevelState.LOW, BAND).stage())
                    .isNotEqualTo(Stage.WARNING);
        }
    }

    // ---------- 단위 ----------

    @Test
    @DisplayName("판정은 ppt 로 하고 표시값 SG 를 함께 낸다 — 앱 카드는 SG 관례다")
    void carriesBothUnits() {
        SalinityEstimate estimate =
                SalinityEstimate.of(BASELINE_PPT, TankLevelState.NORMAL, BAND);

        assertThat(estimate.ppt()).as("내부 축").isEqualByComparingTo("30.56");
        assertThat(estimate.sg()).as("표시 축").isEqualByComparingTo("1.02300");
        assertThat(estimate.stage()).as("판정은 ppt 로 했으므로 정상이다").isEqualTo(Stage.NORMAL);
    }

    /**
     * 🔴 회귀 방지. SG 를 판정에 넣으면 {@code classify} 가 예외도 로그도 없이
     * <b>영원히 CRITICAL</b> 을 돌려준다. 두 축이 섞였는지 확인하는 가장 싼 방법이다.
     */
    @Test
    @DisplayName("🔴 SG 로 판정했다면 정상이 위험으로 뒤집힌다 — 그래서 stage 는 ppt 축에서만 나온다")
    void judgingOnSgWouldFlipNormalToDanger() {
        SalinityEstimate estimate =
                SalinityEstimate.of(BASELINE_PPT, TankLevelState.NORMAL, BAND);

        assertThat(estimate.stage()).isEqualTo(Stage.NORMAL);
        assertThat(Stage.of(BAND.classify(estimate.sg())))
                .as("같은 물인데 SG 로 재면 위험이 된다").isEqualTo(Stage.DANGER);
    }

    // ---------- 수위 상태와의 합성 ----------

    @Test
    @DisplayName("수위 상태에서 값·표시단위·판정이 한 번에 나온다")
    void estimateFromLevelState() {
        Optional<SalinityEstimate> estimate =
                SalinityCalculator.estimate(BASELINE_PPT, TankLevelState.NORMAL, BAND);

        assertThat(estimate).hasValueSatisfying(e -> {
            assertThat(e.levelState()).isEqualTo(TankLevelState.NORMAL);
            assertThat(e.ppt()).isNotNull();
            assertThat(e.sg()).isNotNull();
            assertThat(e.stage()).isNotNull();
        });
    }

    @Test
    @DisplayName("고장 조합이면 아무것도 만들지 않는다 — 고장난 센서로 만든 값은 값이 아니다")
    void faultProducesNothing() {
        assertThat(SalinityCalculator.estimate(BASELINE_PPT, TankLevelState.FAULT, BAND)).isEmpty();
    }

    /**
     * 접점이 두 개뿐이라 관측 가능한 상태가 셋이고, 염도도 세 값뿐이다.
     * 그래서 <b>5구간 중 최대 3개까지만 점등된다</b> — 계약 위반이 아니라 희소 도달이다.
     */
    @Test
    @DisplayName("세 상태의 염도는 과수위 < 정상 < 저수위 순이고 stage 도 그 순서를 뒤집지 않는다")
    void threeStatesAreMonotone() {
        BigDecimal overfill = ppt(TankLevelState.OVERFILL);
        BigDecimal normal = ppt(TankLevelState.NORMAL);
        BigDecimal low = ppt(TankLevelState.LOW);

        assertThat(overfill).isLessThan(normal);
        assertThat(normal).isLessThan(low);

        // 정상 상태 추정치 주변으로 좁은 구간을 잡으면 양끝이 반드시 밖으로 나간다.
        // 구간을 계산 결과에서 만들기 때문에 HW 실측이 와도 이 단언은 살아남는다.
        ThresholdBand narrow = ThresholdBand.of(
                normal.subtract(new BigDecimal("0.01")),
                normal.add(new BigDecimal("0.01")),
                new BigDecimal("0.02"));

        assertThat(stage(TankLevelState.NORMAL, narrow)).isEqualTo(Stage.NORMAL);
        assertThat(stage(TankLevelState.OVERFILL, narrow)).isNotEqualTo(Stage.NORMAL);
        assertThat(stage(TankLevelState.LOW, narrow)).isNotEqualTo(Stage.NORMAL);
    }

    // ---------- 헬퍼 ----------

    private static BigDecimal ppt(TankLevelState state) {
        return SalinityCalculator.estimate(BASELINE_PPT, state, BAND).orElseThrow().ppt();
    }

    private static Stage stage(TankLevelState state, ThresholdBand band) {
        return SalinityCalculator.estimate(BASELINE_PPT, state, band).orElseThrow().stage();
    }
}
