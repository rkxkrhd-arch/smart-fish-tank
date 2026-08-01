package com.smartfishtank.alert.domain;

import com.smartfishtank.notification.entity.Direction;
import java.math.BigDecimal;

/**
 * 한 센서의 판정 구간. 도감 교집합에 여유폭을 더해 만든다.
 *
 * <pre>
 *        warnMin      normalMin        normalMax      warnMax
 *   ────────┼─────────────┼════════════════┼─────────────┼────────
 *   위험    │    주의     │      정상      │    주의     │   위험
 * </pre>
 *
 * <p>흰동가리 한 마리 + 여유폭 1.0 이면 {@code (23.0, 24.0, 26.0, 27.0)} 이다.
 * 도감 상한 26.0 은 HW 급여 재개선과, 여유폭 상한 27.0 은 HW 급여 잠금선과 정확히 맞는다.
 *
 * <p><b>비교는 전부 {@link BigDecimal#compareTo} 다.</b> {@code equals} 를 쓰면
 * {@code 26.0} 과 {@code 26.00} 이 다른 값이 되어 스케일에 따라 조용히 틀린다 —
 * DB 는 {@code DECIMAL(5,2)}(도감), 센서값은 {@code DECIMAL(10,4)} 라 스케일이 실제로 다르다.
 *
 * @param normalMin 도감 교집합 하한
 * @param normalMax 도감 교집합 상한
 * @param warnMin   {@code normalMin - margin}
 * @param warnMax   {@code normalMax + margin}
 */
public record ThresholdBand(BigDecimal normalMin,
                            BigDecimal normalMax,
                            BigDecimal warnMin,
                            BigDecimal warnMax) {

    /** 도감 범위와 여유폭으로 구간을 만든다. */
    public static ThresholdBand of(BigDecimal normalMin, BigDecimal normalMax, BigDecimal margin) {
        return new ThresholdBand(
                normalMin,
                normalMax,
                normalMin.subtract(margin),
                normalMax.add(margin));
    }

    /** 경계는 <b>정상 쪽에 포함</b>한다. 26.0 은 정상이고 26.01 부터 주의다. */
    public WaterGrade classify(BigDecimal value) {
        if (value.compareTo(normalMin) >= 0 && value.compareTo(normalMax) <= 0) {
            return WaterGrade.NORMAL;
        }
        if (value.compareTo(warnMin) >= 0 && value.compareTo(warnMax) <= 0) {
            return WaterGrade.WARNING;
        }
        return WaterGrade.CRITICAL;
    }

    /**
     * 어느 쪽으로 벗어났나. 정상값에 대해서는 의미가 없으므로 호출하지 않는다.
     *
     * <p>기준을 {@code normalMax} 하나로 잡는다 — 정상 구간 위쪽이면 {@code ABOVE},
     * 그 밖은 전부 아래쪽이다. 두 경계를 각각 비교하면 어느 쪽에도 안 걸리는 틈이 생긴다.
     */
    public Direction directionOf(BigDecimal value) {
        return value.compareTo(normalMax) > 0 ? Direction.ABOVE : Direction.BELOW;
    }
}
