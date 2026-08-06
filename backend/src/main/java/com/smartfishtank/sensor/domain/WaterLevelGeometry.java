package com.smartfishtank.sensor.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * 수위 접점의 물리적 높이. <b>이 파일이 유일한 출처다.</b>
 *
 * <h2>HW 실측 (2026-08-06 · S15P11E205-277)</h2>
 *
 * <p>세 값 모두 실측이다. 그전까지는 우리가 지어낸 임시값이었다.
 *
 * <pre>
 * 바닥에서 염도 측정 시점 수위까지   29.0 cm      → BASELINE_LEVEL_CM
 * 현재 수위 −3.0 → tankNormal false   26.0 cm      → UPPER_CONTACT_CM
 * 현재 수위 −7.5 → tankAbnormal false  21.5 cm      → LOWER_CONTACT_CM
 * 측정 시점 염도                     SG 1.023 = 30.5600 ppt
 * </pre>
 *
 * <p>⚠️ <b>HW 가 준 값은 차이(Δ)였다.</b> 우리 식은 바닥 기준 <b>절대 높이</b>를 쓴다 —
 * 부피가 바닥부터의 높이에 비례하기 때문이다. 그래서 {@code h0} 없이는 비가 정해지지 않는다.
 * 같은 Δ 라도 {@code h0} 가 15.0 이면 CAUTION 배수가 1.5385, 29.0 이면 1.2211 로 벌어진다.
 *
 * <p>임시값은 접점 <b>간격</b> 4.5cm 만 맞았고 절대 위치가 9.5cm 어긋나 있었다
 * ({@code h0 = 19.5} 를 함의했다). 그래서 등급은 한 번도 틀리지 않았고
 * (등급은 접점 조합에서만 나온다 — {@link TankLevelState}) 염도 <b>숫자만</b> 틀려 있었다.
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

    /**
     * 아래 접점(GP9 · {@code tankAbnormal})의 바닥 기준 높이. {@code 29.0 − 7.5} (2026-08-06 HW 실측).
     *
     * <p>🔴 <b>{@code tankAbnormal} 이 아래다.</b> 이름이 위치를 반대로 말하므로 항상 GP 번호로
     * 확인해라 — 근거는 {@link TankLevelState} 에 있다. 2026-08-06 이전의 이 주석은 아래 접점을
     * {@code GP8 · tankNormal} 이라고 적어 <b>두 상수가 같은 핀을 가리키고 있었다.</b>
     */
    public static final BigDecimal LOWER_CONTACT_CM = new BigDecimal("21.5");

    /**
     * 위 접점(GP8 · {@code tankNormal})의 바닥 기준 높이. {@code 29.0 − 3.0} (2026-08-06 HW 실측).
     *
     * <p>🔴 <b>{@code tankNormal} 이 위다.</b> 이름이 위치를 반대로 말한다 —
     * 근거는 {@link TankLevelState} 에 있다.
     *
     * <h2>세 등급의 염도 배수</h2>
     *
     * <p>{@link #BASELINE_LEVEL_CM} 이 이 값보다 3.0cm 높으므로 배수는 접점 비 하나로 정리되지
     * <b>않는다.</b> {@code h0} 를 분자로 두고 등급별 대표 높이로 나눈다
     * ({@link #representativeHeightCm}).
     *
     * <pre>
     * NORMAL   × 29.00/29.00 = 1.0000
     * CAUTION  × 29.00/23.75 = 1.2211
     * DANGER   × 29.00/21.50 = 1.3488
     *
     * 기준 30.5600 ppt →  30.5600 · 37.3154 · 41.2205
     * </pre>
     *
     * <p>⚠️ 예전에는 {@code BASELINE_LEVEL_CM} 이 이 값과 같아서 배수가 {@code r = UPPER/LOWER}
     * 하나로 떨어졌다({@code CAUTION = 2r/(1+r)}). 그 공식을 다른 곳에 복사해 뒀다면 지금은
     * 틀린다 — 물리는 {@link SalinityCalculator} 에만 둔다.
     */
    public static final BigDecimal UPPER_CONTACT_CM = new BigDecimal("26.0");

    /**
     * {@code baseline_at} 시점의 수위. 29.0 cm (2026-08-06 HW 실측).
     *
     * <p>사용자가 비중계로 염도를 잰 그 순간의 수위다. {@code tank_setting.baseline_water_level}
     * 컬럼이 있지만 <b>아무도 채우지 않는다</b>({@code TankBaselineRepository.upsertBaselineFromSg} 은
     * {@code baseline_salinity}·{@code baseline_at}·{@code updated_at} 만 쓴다). 관측할 방법이
     * 없어서 이 상수가 대신한다.
     *
     * <h2>🔴 이 값은 {@link #UPPER_CONTACT_CM} 과 같지 않다 — 3.0cm 높다</h2>
     *
     * <p><b>다시 같게 맞추지 마라.</b> 2026-08-06 실측 이전에는 이 자리에 "이 값은 위 접점과
     * <b>같아야 한다</b>" 고 적혀 있었다. 관측이 없어서 위 접점을 대체값으로 썼던 것인데,
     * 그 문장이 근거처럼 읽혀 왔다. 실측은 baseline 이 위 접점보다 <b>3.0cm 높다</b>고 말한다 —
     * 염도를 잰 시점에 물은 두 접점 위에 있었다.
     *
     * <p>"정상이면 기준 염도" 계약은 <b>그대로 지켜진다.</b> 다만 근거가 바뀌었다 — 예전에는
     * 두 값이 같아서 자동으로 성립했고, 지금은 {@code NORMAL} 의 대표 높이를 {@code h0} 로
     * 고르기 때문에 성립한다({@link #representativeHeightCm} 의 A안). 계약을 지키는 곳이
     * 상수에서 대표 높이 선택으로 옮겨간 것이다.
     *
     * <h2>🟢 {@code NORMAL} 구간이 닫혔다 — 이번 실측의 부수 이득</h2>
     *
     * <p>증발은 한 방향이다. <b>물이 baseline(29.0) 을 넘을 수 없다.</b> 그래서 {@code h0} 를
     * 아는 순간 {@code NORMAL} 에 상한이 생긴다.
     *
     * <pre>
     * NORMAL    26.0 ≤ w ≤ 29.0    ✅ 닫혔다  ({@code h0} 를 알기 전에는 위로 열려 있었다)
     * CAUTION   21.5 ≤ w &lt; 26.0    ✅ 닫혔다
     * DANGER    w &lt; 21.5           열려 있다
     * </pre>
     *
     * <p><b>접점을 3개로 늘리지 않고 열린 구간이 2개 → 1개로 줄었다.</b> "접점을 더 달까" 를
     * 검토하는 사람이 알아야 한다 — 세 번째 접점이 사 오는 것은 이제 {@code DANGER} 의 하한과
     * baseline 의 <b>관측</b>뿐이다({@code baseline_water_level} 을 실제로 채우게 된다).
     *
     * <p>식으로 두지 않고 상수로 두는 이유는 그대로다 — 이 값의 의미는 "baseline 시점의 실제
     * 수위" 다. 식으로 두면 {@code baseline_water_level} 을 실제로 채우는 날 접점과의 관계가
     * 잘못된 제약으로 남는다. ⚠️ 어항이 2대가 되면 상수 하나로는 부족해진다.
     */
    public static final BigDecimal BASELINE_LEVEL_CM = new BigDecimal("29.0");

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
     * NORMAL   UPPER ≤ h ≤ BASELINE  → BASELINE 29.00  구간의 상한 = {@code h0}. A안 — 아래 참조
     * CAUTION  LOWER ≤ h &lt; UPPER     → 중점     23.75  양쪽 유계 — 유일한 진짜 점추정
     * DANGER   h &lt; LOWER              → LOWER    21.50  열린 구간의 상한
     * </pre>
     *
     * <p><b>양 끝은 구간의 상한을 쓴다</b> — 물을 가장 높게 잡으면 염도가 가장 낮게 나오므로
     * <b>염도를 과대평가하지 않는다.</b>
     *
     * <p>💡 그래서 오차의 방향이 세 등급에서 <b>한쪽으로 통일된다.</b> {@code NORMAL} 도
     * {@code DANGER} 도 물이 그보다 줄어 있을 수 있어 실제 염도는 <b>추정치 이상</b>이다
     * (양쪽이 유계인 {@code CAUTION} 만 진짜 점추정이다). 즉 <b>위험 판정은 과소 추정인데도
     * 걸린 것이라 확실하다.</b> 반대로 위험 등급에서 염도가 정상 범위로 나오면 그건 "정상" 이
     * 아니라 "모른다" 에 가깝다.
     *
     * <p>⚠️ 2026-08-06 실측 전에는 {@code NORMAL} 의 방향이 반대였다 — 구간이 위로 열려 있고
     * 대표값이 그 하한이라 염도를 <b>높게</b> 추정했다. {@code h0} 가 상한이 되면서 뒤집혔다.
     *
     * <h2>🔴 {@code NORMAL} 대표 높이 — A안 채택 (2026-08-06)</h2>
     *
     * <pre>
     * A안(채택)  대표 = {@code h0} = 29.00   배수 1.0000  → 30.5600 ppt
     * B안(기각)  대표 = 중점 27.50           배수 1.0545  → 32.2269 ppt
     * </pre>
     *
     * <p>{@code NORMAL} 도 이제 양쪽이 유계라 중점(B안)이 <b>더 정확한 점추정</b>이다.
     * 그런데도 A안을 고른다 — <b>B안이면 사용자가 30.56 을 입력했는데 정상 상태에서 32.23 이
     * 보인다.</b> 화면에서 설명할 수 없고, "정상이면 기준 염도" 계약이 깨진다.
     *
     * <p>잃는 것이 적어서 고를 수 있는 선택이다. {@code CAUTION}·{@code DANGER} 는 두 안이
     * <b>값이 같고</b>, {@code NORMAL} 은 조치가 필요 없는 구간이라 숫자의 정확도가 의미가 적다.
     * 대가는 하나다 — <b>물이 29.0 → 26.0 으로 줄어도 30.5600 에서 움직이지 않는다.</b>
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
