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
 * 추정 염도에 <b>등급({@code stage})이 함께 붙는지</b>를 본다.
 *
 * <p>왜 값만으로 부족한가 — 앱은 {@code SALINITY_BAND} 를 SG 로 갖고 있고 그건 5단계다.
 * 그런데 우리 값은 접점이 두 개뿐이라 <b>세 등급짜리 계단</b>이다. {@code stage} 를 안 주면
 * 앱이 세 등급짜리 추정치를 5단계 밴드에 밀어넣게 되고, 그 순간 앱과 서버가 서로 다른
 * 기준을 갖는다. 등급 정본은 백엔드다.
 *
 * <h2>🔴 2026-08-05 판정 축이 바뀌었다 (S15P11E205-258)</h2>
 *
 * <p>{@code stage} 가 도감 범위({@link ThresholdBand})가 아니라 <b>수위 등급</b>에서 온다.
 * 염도가 수위에서 역산한 값이라 원인이 하나뿐인데 등급을 따로 계산하면 한 사건에 화면이
 * 두 등급을 말한다 — 이 클래스가 그 단일 축을 지킨다.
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

    // ---------- stage 는 수위 등급에서 온다 ----------

    @ParameterizedTest(name = "수위 {0} → stage {1}")
    @CsvSource({"NORMAL, NORMAL", "CAUTION, CAUTION", "DANGER, DANGER"})
    @DisplayName("등급은 수위에서 그대로 온다 — 수위 카드와 염도 카드가 같은 말을 한다")
    void stageComesFromLevelState(TankLevelState state, Stage stage) {
        assertThat(SalinityEstimate.of(BASELINE_PPT, state, BAND).stage()).isEqualTo(stage);
    }

    @Test
    @DisplayName("🔴 값이 도감 범위 밖이어도 등급은 수위가 정한다 — 두 축이 어긋나는 것을 막는다")
    void valueOutsideBandDoesNotChangeStage() {
        // 41.2205 ppt 는 도감 여유폭 상한(35.20)을 훌쩍 넘지만, 수위가 정상이라면 정상이다.
        // 반대 방향이 더 중요하다 — 수위가 위험인데 값이 도감 안에 들어와도 위험이다.
        assertThat(SalinityEstimate.of(new BigDecimal("41.2205"), TankLevelState.NORMAL, BAND).stage())
                .isEqualTo(Stage.NORMAL);
        assertThat(SalinityEstimate.of(new BigDecimal("30.5600"), TankLevelState.DANGER, BAND).stage())
                .as("값이 정상 범위라도 물이 말랐으면 위험이다").isEqualTo(Stage.DANGER);
    }

    @Test
    @DisplayName("도감 구간을 넘기지 않아도 등급이 나온다 — band 는 이제 판정에 쓰이지 않는다")
    void bandIsNoLongerRequired() {
        SalinityEstimate estimate =
                SalinityEstimate.of(BASELINE_PPT, TankLevelState.CAUTION, null);

        assertThat(estimate.stage()).isEqualTo(Stage.CAUTION);
        assertThat(estimate.ppt()).isEqualByComparingTo(BASELINE_PPT);
    }

    @Test
    @DisplayName("수위를 모르면 stage 는 null 이고 값만 낸다 — 모르는 것을 NORMAL 로 지어내지 않는다")
    void unknownLevelMeansNoStage() {
        SalinityEstimate estimate = SalinityEstimate.of(BASELINE_PPT, null, BAND);

        assertThat(estimate.stage()).isNull();
        assertThat(estimate.levelState()).isNull();
        assertThat(estimate.ppt()).isEqualByComparingTo(BASELINE_PPT);
    }

    /**
     * 🔴 {@code Stage.WARNING} 은 암모니아 {@code ALARM} 전용이다. 수위는 3등급이라
     * 여기서 {@code WARNING} 이 나오면 축이 섞인 것이다.
     */
    @Test
    @DisplayName("🔴 염도 stage 에 WARNING 은 없다 — 그 칸은 암모니아 ALARM 전용이다")
    void salinityNeverProducesWarningStage() {
        for (TankLevelState state : TankLevelState.values()) {
            assertThat(SalinityEstimate.of(BASELINE_PPT, state, BAND).stage())
                    .isNotEqualTo(Stage.WARNING);
        }
    }

    // ---------- 단위 ----------

    @Test
    @DisplayName("저장은 ppt 로 하고 표시값 SG 를 함께 낸다 — 앱 카드는 SG 관례다")
    void carriesBothUnits() {
        SalinityEstimate estimate =
                SalinityEstimate.of(BASELINE_PPT, TankLevelState.NORMAL, BAND);

        assertThat(estimate.ppt()).as("내부 축").isEqualByComparingTo("30.56");
        assertThat(estimate.sg()).as("표시 축").isEqualByComparingTo("1.02300");
    }

    /**
     * 🔴 회귀 방지. 축이 섞였는지 확인하는 가장 싼 방법이다 — SG 값을 ppt 구간에 재면
     * {@code classify} 가 예외도 로그도 없이 <b>영원히 CRITICAL</b> 을 돌려준다.
     * 지금은 등급이 수위에서 오므로 이 사고가 등급까지 번지지는 않지만, 저장·집계 축은
     * 여전히 ppt 다.
     */
    @Test
    @DisplayName("🔴 SG 를 구간에 재면 정상이 위험으로 뒤집힌다 — 저장·집계 축은 ppt 다")
    void judgingOnSgWouldFlipNormalToDanger() {
        SalinityEstimate estimate =
                SalinityEstimate.of(BASELINE_PPT, TankLevelState.NORMAL, BAND);

        assertThat(estimate.stage()).isEqualTo(Stage.NORMAL);
        assertThat(Stage.of(BAND.classify(estimate.sg())))
                .as("같은 물인데 SG 로 재면 위험이 된다").isEqualTo(Stage.DANGER);
    }

    // ---------- 수위 등급과의 합성 ----------

    @Test
    @DisplayName("수위 등급에서 값·표시단위·등급이 한 번에 나온다")
    void estimateFromLevelState() {
        Optional<SalinityEstimate> estimate =
                SalinityCalculator.estimate(BASELINE_PPT, TankLevelState.NORMAL, BAND);

        assertThat(estimate).hasValueSatisfying(e -> {
            assertThat(e.levelState()).isEqualTo(TankLevelState.NORMAL);
            assertThat(e.ppt()).isNotNull();
            assertThat(e.sg()).isNotNull();
            assertThat(e.stage()).isEqualTo(Stage.NORMAL);
        });
    }

    @Test
    @DisplayName("모든 등급이 값을 만든다 — 예전에는 고장 조합에서 통째로 비었다")
    void everyGradeProducesAValue() {
        for (TankLevelState state : TankLevelState.values()) {
            assertThat(SalinityCalculator.estimate(BASELINE_PPT, state, BAND))
                    .as("%s", state).isPresent();
        }
    }

    /**
     * 접점이 두 개뿐이라 관측 가능한 등급이 셋이고, 염도도 세 값뿐이다.
     */
    @Test
    @DisplayName("🔴 세 등급의 염도가 정상 < 주의 < 위험 순이다 — 2026-08-05 까지 뒤집혀 있었다")
    void threeGradesAreMonotone() {
        BigDecimal normal = ppt(TankLevelState.NORMAL);
        BigDecimal caution = ppt(TankLevelState.CAUTION);
        BigDecimal danger = ppt(TankLevelState.DANGER);

        // 물이 줄면 소금이 남아 염도가 올라간다. 반대로 저장하고 있었다.
        assertThat(normal).isLessThan(caution);
        assertThat(caution).isLessThan(danger);
        assertThat(normal).as("정상은 기준 염도 그대로다").isEqualByComparingTo(BASELINE_PPT);
    }

    // ---------- 헬퍼 ----------

    private static BigDecimal ppt(TankLevelState state) {
        return SalinityCalculator.estimate(BASELINE_PPT, state, BAND).orElseThrow().ppt();
    }
}
