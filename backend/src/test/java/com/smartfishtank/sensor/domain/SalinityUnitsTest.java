package com.smartfishtank.sensor.domain;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 단위 환산.
 *
 * <p>검증의 기준은 {@code V3__seed_marine_species.sql:14} 의 25 ℃ 환산이다 —
 * "SG 1.020 = 26.60 ppt, 1.025 = 33.20 ppt". 도감 데이터가 그 환산으로 들어가 있으므로
 * 우리 계산이 같은 직선 위에 있어야 판정이 성립한다.
 */
class SalinityUnitsTest {

    @Test
    @DisplayName("앵커 하단 — SG 1.020 은 26.60 ppt 다")
    void lowAnchorMatchesSeedComment() {
        assertThat(SalinityUnits.toPpt(new BigDecimal("1.020")))
                .isEqualByComparingTo("26.60");
    }

    @Test
    @DisplayName("앵커 상단 — SG 1.025 는 33.20 ppt 다")
    void highAnchorMatchesSeedComment() {
        assertThat(SalinityUnits.toPpt(new BigDecimal("1.025")))
                .isEqualByComparingTo("33.20");
    }

    @Test
    @DisplayName("온보딩 기본값 SG 1.023 은 도감 범위 안쪽인 30.56 ppt 다")
    void onboardingDefaultLandsInsideSpeciesRange() {
        BigDecimal ppt = SalinityUnits.toPpt(new BigDecimal("1.023"));

        assertThat(ppt).isEqualByComparingTo("30.56");
        // 도감 범위(26.60~33.20) 안이다. 기본값이 즉시 경보를 띄우면 안 된다.
        assertThat(ppt).isBetween(new BigDecimal("26.60"), new BigDecimal("33.20"));
    }

    @Test
    @DisplayName("앵커를 거꾸로 넣으면 원래 비중이 돌아온다")
    void reverseConversionRecoversAnchors() {
        assertThat(SalinityUnits.toSg(new BigDecimal("26.60")))
                .isEqualByComparingTo("1.020");
        assertThat(SalinityUnits.toSg(new BigDecimal("33.20")))
                .isEqualByComparingTo("1.025");
    }

    @Test
    @DisplayName("왕복 변환이 값을 보존한다")
    void roundTripPreservesValue() {
        BigDecimal sg = new BigDecimal("1.023");

        assertThat(SalinityUnits.toSg(SalinityUnits.toPpt(sg)))
                .isEqualByComparingTo(sg);
    }

    @Test
    @DisplayName("염도가 높을수록 비중도 높다 — 두 단위의 방향이 같다")
    void bothUnitsIncreaseTogether() {
        // 방향이 뒤집히면 "염도가 높습니다" 알림이 낮을 때 나간다. 부호 실수를 여기서 잡는다.
        assertThat(SalinityUnits.toPpt(new BigDecimal("1.025")))
                .isGreaterThan(SalinityUnits.toPpt(new BigDecimal("1.020")));
        assertThat(SalinityUnits.toSg(new BigDecimal("33.20")))
                .isGreaterThan(SalinityUnits.toSg(new BigDecimal("26.60")));
    }

    @Test
    @DisplayName("앵커 구간 밖으로 외삽해도 직선이 유지된다")
    void extrapolatesLinearlyOutsideAnchors() {
        // 저수위에서 염도가 도감 상한을 넘어가는 것이 정상 시나리오라 외삽이 실제로 쓰인다.
        // 앵커 간격(0.005 SG = 6.60 ppt)이 그대로 이어져야 한다.
        BigDecimal beyond = SalinityUnits.toPpt(new BigDecimal("1.030"));

        assertThat(beyond).isEqualByComparingTo("39.80");   // 33.20 + 6.60
    }
}
