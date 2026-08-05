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
     * 위 접점(GP8 · {@code tankNormal})의 바닥 기준 높이. ⚠️ HW 실측 대기 중인 임시값.
     *
     * <p>🔴 <b>{@code tankNormal} 이 위다.</b> 이름이 위치를 반대로 말한다 —
     * 근거는 {@link TankLevelState} 에 있다.
     *
     * <h2>🔴 16.0 → 16.5 (2026-08-04 · S15P11E205-248) 의 근거는 2026-08-05 에 무효가 됐다</h2>
     *
     * <p>그때는 <b>판정 도달 범위</b> 때문에 올렸다. 염도 등급을 도감 범위로 재던 시절이라
     * 접점 비 {@code r = UPPER/LOWER} 가 1.35 미만이면 세 등급이 두 단계로 뭉개졌고,
     * 1.333 은 그 아래로 0.017 모자랐다.
     *
     * <p><b>지금은 등급이 도감에서 오지 않는다.</b> 접점 조합이 곧 등급이므로
     * ({@link TankLevelState}) 접점 높이는 <b>등급을 바꾸지 않는다</b> — 염도 값의 크기만 바꾼다.
     * 그래서 이 상수를 "판정이 갈라지게" 조정할 이유가 사라졌다.
     *
     * <p>그렇다고 16.0 으로 되돌리지도 않는다. 둘 다 우리가 지어낸 임시값이고, 되돌리는 것도
     * 근거 없는 변경이다. <b>HW 실측이 오면 그 값으로 교체한다.</b> 그때는 여유폭
     * ({@code AlertProperties.margin.salinity})을 함께 조정할 필요도 없다 — 등급과 무관해졌으니
     * 실측값을 그대로 넣으면 된다.
     *
     * <h2>세 등급의 염도 배수</h2>
     *
     * <p>{@link #BASELINE_LEVEL_CM} 이 이 값과 같으므로 배수가 {@code r} 하나로 정리된다.
     *
     * <pre>
     * NORMAL   × 1                    = 기준 염도
     * CAUTION  × 2r/(1+r) = 1.1579
     * DANGER   × r        = 1.375
     *
     * 기준 30.56 ppt →  30.5600 · 35.3853 · 42.0200
     * </pre>
     */
    public static final BigDecimal UPPER_CONTACT_CM = new BigDecimal("16.5");

    /**
     * {@code baseline_at} 시점의 수위. ⚠️ HW 실측 대기 중인 임시값.
     *
     * <p>사용자가 비중계로 염도를 잰 그 순간의 수위다. {@code tank_setting.baseline_water_level}
     * 컬럼이 있지만 <b>아무도 채우지 않는다</b>({@code TankBaselineRepository.upsertBaselineFromSg} 은
     * {@code baseline_salinity}·{@code baseline_at}·{@code updated_at} 만 쓴다). 관측할 방법이
     * 없어서 당분간 이 상수가 대신한다.
     *
     * <h2>🔴 2026-08-05 불변식 교체 — 중점이 아니라 위 접점이다</h2>
     *
     * <p>이 값은 <b>{@link #UPPER_CONTACT_CM} 과 같아야 한다.</b> 그래야
     * {@link TankLevelState#NORMAL} 의 추정 염도가 정확히 baseline 이 된다 —
     * "정상이면 기준 염도" 는 이 계층이 지켜야 하는 계약이다.
     *
     * <p>그전에는 두 접점의 <b>중점</b>이어야 한다고 적혀 있었다. 접점 순서가 뒤집힌 상태에서는
     * 중점이 정상 상태의 대표 높이였기 때문인데, 순서를 바로잡으니 <b>모순이 드러났다</b> —
     * {@code NORMAL} 은 물이 위 접점(16.5)까지 닿은 상태인데 기준 수위가 14.25 라면
     * 정상 상태의 염도가 baseline 보다 낮게 나온다. 실제로 그래서 <b>정상에 26.3927(세 값 중
     * 가장 낮은 값)이 들어가고 있었다.</b> 방향이 통째로 뒤집혀 있었던 것이다.
     *
     * <p>숫자는 바꾸지 않고 <b>의미만</b> 옮긴다. 12.0·16.5 는 여전히 HW 실측 대기 중이고,
     * 계산은 높이의 <b>비</b>만 쓰므로 실측이 오면 세 줄을 함께 고치면 된다.
     *
     * <p>식({@code UPPER_CONTACT_CM} 참조) 대신 상수로 두는 이유는 그대로다 — 이 값의 의미는
     * "baseline 시점의 실제 수위" 이고 위 접점과 같다는 것은 <b>그것을 모를 때의 대체값</b>일
     * 뿐이다. 식으로 두면 {@code tank_setting.baseline_water_level} 을 실제로 채우는 날
     * "왜 위 접점이어야 하지" 라는 잘못된 제약이 남는다.
     */
    public static final BigDecimal BASELINE_LEVEL_CM = new BigDecimal("16.5");

    /** 나눗셈 결과 자리수. {@code sensor_reading.value} 가 {@code DECIMAL(10,4)} 라 맞춘다. */
    private static final int SCALE = 4;

    private static final BigDecimal TWO = new BigDecimal("2");

    private WaterLevelGeometry() {
    }

    /**
     * 등급 → 그 등급을 대표하는 수위. <b>물이 줄수록 낮아진다 — 곧 염도가 올라간다.</b>
     *
     * <p>등급은 구간인데 염도는 점이라 대표값을 골라야 하고, 그 선택이 곧 <b>오차의 방향</b>을 정한다.
     *
     * <pre>
     * NORMAL   h ≥ UPPER          → UPPER   = 기준 수위. 염도가 정확히 baseline 이 된다
     * CAUTION  LOWER ≤ h < UPPER  → 중점    양쪽 유계 — 유일한 진짜 점추정
     * DANGER   h < LOWER          → LOWER   염도는 하한. 실제는 이보다 <b>더 높다</b>
     * </pre>
     *
     * <p>💡 이 비대칭이 판정을 읽는 방법을 정한다. {@code NORMAL} 은 물이 더 차 있을 수도 있어
     * 염도가 <b>실제보다 높게</b> 추정되고, {@code DANGER} 는 더 말랐을 수 있어 <b>낮게</b>
     * 추정된다. 즉 <b>위험 판정은 과소 추정인데도 걸린 것이라 확실하다.</b> 반대로 위험 등급에서
     * 염도가 정상 범위로 나오면 그건 "정상" 이 아니라 "모른다" 에 가깝다.
     *
     * <p>🔴 페일세이프로 {@code DANGER} 가 된 조합(위는 닿았다는데 아래가 마름)도 여기서
     * {@code LOWER} 를 받는다. 센서 하나가 고장난 상태라 실제 수위를 모르지만, 염도를 <b>높게</b>
     * 추정하는 쪽이 경보 방향과 같다 — {@link TankLevelState} 의 페일세이프 판단과 일관된다.
     *
     * <p>{@code Optional} 을 유지하는 이유는 {@code null} 등급 하나뿐이다. 등급마다 대표 높이가
     * 항상 있어서 값이 비는 경우는 이제 없다 — 예전의 {@code FAULT} 가 사라졌다.
     */
    public static Optional<BigDecimal> representativeHeightCm(TankLevelState state) {
        if (state == null) {
            return Optional.empty();
        }
        return switch (state) {
            case NORMAL -> Optional.of(BASELINE_LEVEL_CM);
            case CAUTION -> Optional.of(
                    LOWER_CONTACT_CM.add(UPPER_CONTACT_CM).divide(TWO, SCALE, RoundingMode.HALF_UP));
            case DANGER -> Optional.of(LOWER_CONTACT_CM);
        };
    }
}
