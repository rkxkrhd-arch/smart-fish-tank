package com.smartfishtank.control;

import com.smartfishtank.control.service.FeedAmountConverter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 그램 ↔ 초 환산. DB·브로커가 필요 없는 순수 단위 테스트다.
 */
class FeedAmountConverterTest {

    private final FeedAmountConverter converter = new FeedAmountConverter(new BigDecimal("0.5"));

    @Test
    @DisplayName("계수가 NULL 이면 변환 결과가 비어 있다 — 현재 실제 상태다")
    void returnsEmptyWhenCoefficientIsNull() {
        Optional<BigDecimal> result = converter.toDurationSec(new BigDecimal("0.5"), null);

        // actuator.feed_g_per_sec 가 NULL 인 동안 급여 명령은 발행되지 않는다.
        // 버그가 아니라 HW 실측 대기 상태를 정직하게 드러내는 동작이다.
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("계수가 0 이면 비어 있다 — 0으로 나누기를 막는다")
    void returnsEmptyWhenCoefficientIsZero() {
        assertThat(converter.toDurationSec(new BigDecimal("0.5"), BigDecimal.ZERO)).isEmpty();
    }

    @Test
    @DisplayName("급여량이 0 이하이면 비어 있다")
    void returnsEmptyWhenAmountIsNotPositive() {
        assertThat(converter.toDurationSec(BigDecimal.ZERO, new BigDecimal("2.0"))).isEmpty();
        assertThat(converter.toDurationSec(null, new BigDecimal("2.0"))).isEmpty();
    }

    @Test
    @DisplayName("0.5g 을 계수 2.0 으로 나누면 0.25초다")
    void dividesAmountByCoefficient() {
        Optional<BigDecimal> result = converter.toDurationSec(new BigDecimal("0.5"), new BigDecimal("2.0"));

        // BigDecimal 은 scale 이 다르면 equals 가 false 다("0.25" vs "0.250").
        // 값 비교는 compareTo 기반인 isEqualByComparingTo 로 한다.
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualByComparingTo("0.25");
    }

    @Test
    @DisplayName("나누어떨어지지 않아도 예외 없이 반올림된다")
    void roundsInsteadOfThrowing() {
        // divide(b) 만 쓰면 여기서 ArithmeticException: Non-terminating decimal expansion 이 난다.
        // 1 / 3 = 0.333... → 소수 2자리 HALF_UP → 0.33
        Optional<BigDecimal> result = converter.toDurationSec(BigDecimal.ONE, new BigDecimal("3"));

        assertThat(result).isPresent();
        assertThat(result.get()).isEqualByComparingTo("0.33");
    }

    @Test
    @DisplayName("기본 급여량은 0.5g 이다 — 근거 없는 임의값이며 HW 실측이 오면 교체한다")
    void defaultAmountIsHalfGram() {
        assertThat(converter.defaultAmountG()).isEqualByComparingTo("0.5");
    }
}
