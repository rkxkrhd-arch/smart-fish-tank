package com.smartfishtank.sensor.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * 수위 접점의 물리적 높이. <b>이 파일이 유일한 출처다.</b>
 *
 * <h2>🔴 실측 미회신 (2026-08-02)</h2>
 *
 * <p>아래 세 값은 <b>임시값</b>이다. HW 에 "바닥에서 각 접점까지 몇 cm 인가" 를 물었고
 * 아직 답이 없다. <b>회신이 오면 이 세 줄만 바꾸면 된다</b> — 높이가 다른 곳에 흩어져
 * 있지 않고, 계산식은 높이의 <b>비</b>만 쓰므로 다른 상수를 함께 고칠 일이 없다.
 *
 * <h2>왜 수조 용량·단면적이 필요 없나</h2>
 *
 * <p>증발 보존은 {@code S0 × V0 = S1 × V1} 이고 단면적이 균일하면 {@code V = A × h} 라
 * <b>A 가 소거된다.</b> 남는 것은 {@code S1 = S0 × h0 / h1} 뿐이다.
 * {@code tank.volume_liter} 를 끌어오면 오차원만 하나 늘 뿐 정확도는 나아지지 않는다.
 *
 * <p>균일 단면 가정은 {@code tank.tank_size} 가 {@code CUBE_30}·{@code JA2_*} 같은
 * 정형 규격이라 무리가 없다. 아래가 좁아지는 형상이면 이 가정이 깨진다.
 */
public final class WaterLevelGeometry {

    /** 아래 접점(GP8 · {@code tankNormal})의 바닥 기준 높이. ⚠️ HW 실측 대기 중인 임시값. */
    public static final BigDecimal LOWER_CONTACT_CM = new BigDecimal("12.0");

    /**
     * 위 접점(GP9 · {@code tankAbnormal})의 바닥 기준 높이. ⚠️ HW 실측 대기 중인 임시값.
     *
     * <h2>🔴 16.0 → 16.5 (2026-08-04 · S15P11E205-248)</h2>
     *
     * <p><b>물리적 근거로 바꾼 것이 아니다.</b> 판정 도달 범위 때문이다 — 이 사실을 지우지 마라.
     *
     * <p>16.0 이면 세 수위 상태가 <b>두 단계</b>로 뭉개진다. 기준 염도 30.56 ppt(SG 1.023) 기준:
     * <pre>
     * UPPER 16.0 (r=1.333)          UPPER 16.5 (r=1.375)
     *   OVERFILL  26.74  정상  ←      OVERFILL  26.39  주의(낮음) ✅
     *   NORMAL    30.56  정상          NORMAL    30.56  정상       ✅
     *   LOW       35.65  위험          LOW       36.29  위험(높음) ✅
     * </pre>
     * 과수위가 정상 하한(26.60)에서 <b>0.14 ppt</b> 밖에 안 떨어져 정상 수위와 같은 단계로 나왔다.
     * 그러면 화면에서 두 상태를 구분할 수 없고, baseline 이 조금만 흔들려도 판정이 뒤집힌다.
     *
     * <p>결과를 정하는 것은 절대 높이가 아니라 <b>두 접점의 비 {@code r = UPPER/LOWER}</b> 하나다
     * ({@link #BASELINE_LEVEL_CM} 이 중점이므로 배수가 {@code (1+r)/2} 와 {@code (1+1/r)/2} 로 정리된다).
     * {@code r} 이 1.35~1.64 면 세 단계가 모두 점등된다. 1.333 은 그 아래로 0.017 모자랐다.
     *
     * <p><b>HW 실측이 오면 그 값으로 교체한다.</b> 그때 {@code r} 이 1.35 미만이면 이 상수를
     * 다시 만지지 말고 여유폭({@code AlertProperties.margin.salinity}, 현재 2.0 ppt) 쪽을 조정할 것 —
     * 그쪽은 원래 우리가 소유한 판정 파라미터고, 접점 높이는 하드웨어 사실이다.
     */
    public static final BigDecimal UPPER_CONTACT_CM = new BigDecimal("16.5");

    /**
     * {@code baseline_at} 시점의 수위. ⚠️ HW 실측 대기 중인 임시값.
     *
     * <p>사용자가 비중계로 염도를 잰 그 순간의 수위다. {@code tank_setting.baseline_water_level}
     * 컬럼이 있지만 <b>아무도 채우지 않는다</b>({@code TankBaselineRepository.upsertBaselineFromSg} 은
     * {@code baseline_salinity}·{@code baseline_at}·{@code updated_at} 만 쓴다). 27시간째
     * 무수신이라 baseline 시점의 수위를 관측할 방법도 없어서, 당분간 이 상수가 대신한다.
     *
     * <p>임시값을 두 접점의 중점으로 잡았다. 그래서 {@link TankLevelState#NORMAL} 상태의
     * 추정 염도가 정확히 baseline 과 같아진다 — 임시값이 결과를 왜곡하지 않는 가장 중립적인 선택이다.
     *
     * <p>🔴 <b>이 값은 {@link #LOWER_CONTACT_CM}·{@link #UPPER_CONTACT_CM} 의 중점이어야 한다.</b>
     * 둘 중 하나를 고치면 여기도 함께 고쳐야 한다. 안 그러면 정상 수위에서 추정 염도가
     * baseline 과 어긋나고, 그건 <b>"관측한 값을 관측한 그대로 돌려주지 않는"</b> 상태다.
     * 14.0 → 14.25 (2026-08-04, {@code UPPER} 16.0 → 16.5 에 맞춤 · {@code S15P11E205-248}).
     *
     * <p>중점 계산을 상수 대신 식으로 두지 않은 이유 — 이 값의 의미는
     * "baseline 시점의 실제 수위" 이고 중점은 <b>그것을 모를 때의 대체값</b>일 뿐이다.
     * 식으로 두면 {@code tank_setting.baseline_water_level} 을 실제로 채우는 날
     * "왜 중점이어야 하지" 라는 잘못된 제약이 남는다.
     */
    public static final BigDecimal BASELINE_LEVEL_CM = new BigDecimal("14.25");

    /** 나눗셈 결과 자리수. {@code sensor_reading.value} 가 {@code DECIMAL(10,4)} 라 맞춘다. */
    private static final int SCALE = 4;

    private static final BigDecimal TWO = new BigDecimal("2");

    private WaterLevelGeometry() {
    }

    /**
     * 상태 → 그 상태를 대표하는 수위.
     *
     * <p><b>세 상태 중 양쪽이 막힌 것은 하나뿐이다.</b> 상태는 구간인데 염도는 점이라
     * 대표값을 골라야 하고, 그 선택이 곧 <b>오차의 방향</b>을 정한다.
     *
     * <pre>
     * OVERFILL  h ≥ UPPER          → UPPER   추정 염도는 상한. 실제는 이보다 낮거나 같다
     * NORMAL    LOWER ≤ h < UPPER  → 중점    양쪽 유계 — 유일한 진짜 점추정
     * LOW       h < LOWER          → LOWER   추정 염도는 하한. 실제는 이보다 높거나 같다
     * </pre>
     *
     * <p>💡 이 비대칭이 판정을 읽는 방법을 정한다. <b>저수위에서 위험 판정이 나오면 그것은
     * 확실히 위험이다</b> — 과소 추정인데도 걸렸기 때문이다. 반대로 저수위인데 정상 판정이
     * 나오면 그건 "정상" 이 아니라 "모른다" 에 가깝다.
     *
     * @return 고장 조합이면 {@code Optional.empty()}
     */
    public static Optional<BigDecimal> representativeHeightCm(TankLevelState state) {
        return switch (state) {
            case OVERFILL -> Optional.of(UPPER_CONTACT_CM);
            case NORMAL -> Optional.of(
                    LOWER_CONTACT_CM.add(UPPER_CONTACT_CM).divide(TWO, SCALE, RoundingMode.HALF_UP));
            case LOW -> Optional.of(LOWER_CONTACT_CM);
            case FAULT -> Optional.empty();
        };
    }
}
