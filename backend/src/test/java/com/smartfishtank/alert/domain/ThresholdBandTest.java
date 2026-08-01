package com.smartfishtank.alert.domain;

import com.smartfishtank.notification.entity.Direction;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 판정 구간의 경계 규칙.
 *
 * <p>값은 흰동가리 도감 범위(24.0~26.0)에 여유폭 1.0 을 더한 실제 구성이다.
 * 이 숫자가 HW 상수와 맞물린다 — 26.0 은 급여 재개선, 27.0 은 급여 잠금선이다.
 */
class ThresholdBandTest {

    private static final ThresholdBand CLOWNFISH = ThresholdBand.of(
            new BigDecimal("24.0"), new BigDecimal("26.0"), new BigDecimal("1.0"));

    @Test
    @DisplayName("여유폭은 도감 범위 양쪽에 더해진다")
    void marginWidensBothSides() {
        assertThat(CLOWNFISH.warnMin()).isEqualByComparingTo("23.0");
        assertThat(CLOWNFISH.normalMin()).isEqualByComparingTo("24.0");
        assertThat(CLOWNFISH.normalMax()).isEqualByComparingTo("26.0");
        assertThat(CLOWNFISH.warnMax()).isEqualByComparingTo("27.0");
    }

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("경계는 정상 쪽에 포함된다 — 26.0 은 정상이고 26.01 부터 주의다")
    @CsvSource({
            "22.9, CRITICAL",
            "23.0, WARNING",     // 여유폭 하한 — 경계는 주의에 포함
            "23.99, WARNING",
            "24.0, NORMAL",      // 도감 하한 — 경계는 정상에 포함
            "25.0, NORMAL",
            "26.0, NORMAL",      // 도감 상한 — HW 급여 재개선과 같은 값
            "26.01, WARNING",
            "27.0, WARNING",     // 여유폭 상한 — HW 급여 잠금선과 같은 값
            "27.1, CRITICAL"
    })
    void classify(String value, WaterGrade expected) {
        assertThat(CLOWNFISH.classify(new BigDecimal(value))).isEqualTo(expected);
    }

    @Test
    @DisplayName("스케일이 달라도 같은 값으로 본다 — DB 는 도감 DECIMAL(5,2), 센서값은 DECIMAL(10,4) 다")
    void scaleDoesNotChangeClassification() {
        // equals 로 비교하면 26.0 과 26.0000 이 다른 값이 되어 조용히 틀린다.
        assertThat(CLOWNFISH.classify(new BigDecimal("26.0000"))).isEqualTo(WaterGrade.NORMAL);
        assertThat(CLOWNFISH.classify(new BigDecimal("24.00"))).isEqualTo(WaterGrade.NORMAL);
    }

    @Test
    @DisplayName("방향은 정상 구간 위쪽이면 ABOVE, 나머지는 전부 BELOW 다")
    void direction() {
        assertThat(CLOWNFISH.directionOf(new BigDecimal("28.0"))).isEqualTo(Direction.ABOVE);
        assertThat(CLOWNFISH.directionOf(new BigDecimal("26.5"))).isEqualTo(Direction.ABOVE);
        assertThat(CLOWNFISH.directionOf(new BigDecimal("23.5"))).isEqualTo(Direction.BELOW);
        assertThat(CLOWNFISH.directionOf(new BigDecimal("20.0"))).isEqualTo(Direction.BELOW);
    }
}
