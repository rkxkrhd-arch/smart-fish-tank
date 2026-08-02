package com.smartfishtank.sensor.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * 증발 보존으로 염도를 산출한다. <b>순수 함수다</b> — DB·Redis·시계를 건드리지 않는다.
 *
 * <h2>원리</h2>
 *
 * <p>물이 증발해도 소금은 남는다. 그래서 부피가 줄면 염도가 올라간다.
 *
 * <pre>
 * S0 × V0 = S1 × V1        소금의 양은 보존된다
 * V = A × h                단면적이 균일하면
 * S1 = S0 × h0 / h1        A 가 소거된다 — 필요한 것은 높이의 비뿐이다
 * </pre>
 *
 * <h2>결과는 연속값이 아니라 3단 계단이다</h2>
 *
 * <p>수위 센서가 높이가 다른 접점 두 개라 관측 가능한 상태가 셋뿐이다
 * ({@link TankLevelState}). 그래서 염도도 세 값만 가진다.
 *
 * <p>🚫 <b>상태 사이를 보간하지 마라.</b> 시간에 따라 증발률을 가정해 계단을 부드럽게
 * 잇고 싶어지지만, 우리는 증발률을 관측한 적이 없다. 보간하면 <b>관측하지 않은 값을
 * 관측한 것처럼 저장하게 된다.</b> 계단은 계단으로 둔다.
 *
 * <h2>도달 가능한 판정 구간</h2>
 *
 * <p>{@code ThresholdBand} 는 5구간(위험·주의·정상·주의·위험)인데 염도는 3값뿐이라
 * <b>어떤 baseline 에서도 최대 3개까지만 점등된다.</b> 계약 위반이 아니라 희소 도달이다.
 * 나머지 2구간이 영영 안 켜지는 것은 버그가 아니다.
 */
public final class SalinityCalculator {

    /** {@code sensor_reading.value} 가 {@code DECIMAL(10,4)} 라 거기 맞춘다. */
    private static final int SCALE = 4;

    private SalinityCalculator() {
    }

    /**
     * 수위 상태로 현재 염도를 추정한다. 높이는 {@link WaterLevelGeometry} 에서 가져온다.
     *
     * @param baselinePpt 온보딩에서 사용자가 입력한 초기 염도(ppt 로 환산된 값)
     * @return 산출할 수 없으면 {@code Optional.empty()} — 호출자는 <b>행을 만들지 않는다</b>
     */
    public static Optional<BigDecimal> estimatePpt(BigDecimal baselinePpt, TankLevelState state) {
        if (state == null) {
            return Optional.empty();
        }
        return WaterLevelGeometry.representativeHeightCm(state)
                .flatMap(currentHeight -> estimatePpt(
                        baselinePpt, WaterLevelGeometry.BASELINE_LEVEL_CM, currentHeight));
    }

    /**
     * 높이를 직접 받는 형태. 계산의 본체이고, 상수가 바뀌어도 흔들리지 않는 테스트의 대상이다.
     *
     * <p>0 이하 높이를 막는 이유는 두 가지다 — 물리적으로 말이 안 되고,
     * {@code currentHeightCm} 이 0 이면 {@code ArithmeticException} 이 난다.
     * 그 예외가 MQTT 콜백 스레드까지 올라가면 Paho 가 연결을 끊어 <b>그 뒤로 아무 센서값도
     * 들어오지 않는다.</b> 염도 하나 때문에 파이프라인 전체가 죽는 것은 균형이 맞지 않는다.
     *
     * @return 입력이 성립하지 않으면 {@code Optional.empty()}
     */
    public static Optional<BigDecimal> estimatePpt(BigDecimal baselinePpt,
                                                   BigDecimal baselineHeightCm,
                                                   BigDecimal currentHeightCm) {
        if (baselinePpt == null || baselineHeightCm == null || currentHeightCm == null) {
            return Optional.empty();
        }
        if (baselinePpt.signum() <= 0
                || baselineHeightCm.signum() <= 0
                || currentHeightCm.signum() <= 0) {
            return Optional.empty();
        }

        return Optional.of(baselinePpt
                .multiply(baselineHeightCm)
                .divide(currentHeightCm, SCALE, RoundingMode.HALF_UP));
    }
}
