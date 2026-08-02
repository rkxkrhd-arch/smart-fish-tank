package com.smartfishtank.sensor.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * 염도 단위 환산 — 비중(SG) ↔ ppt.
 *
 * <h2>우리 안에 단위가 셋 있다</h2>
 *
 * <pre>
 * SG    온보딩 입력 → tank_setting.baseline_salinity   OnboardingCreateRequest:19 "비중(SG). 예: 1.023"
 * ppt   marine_species.salinity_min/max                V1__init.sql:285-286 · V3 시드 주석
 * SG    FE 대시보드 표시                                mobile/app/(tabs)/home.tsx:108-110
 * psu   푸시 payload 표시 단위 (≈ ppt)                  notification/entity/SensorType.java:35
 * </pre>
 *
 * <h2>🔴 내부 계산·저장은 전부 ppt 다</h2>
 *
 * <p>SG 로 저장하면 <b>조용히 전부 오판한다.</b> 판정 구간은 {@code marine_species} 에서
 * 오고 그건 ppt(26.60~33.20)인데 값이 SG(1.023)면 {@code ThresholdBand.classify} 가
 * <b>영원히 {@code CRITICAL} + {@code BELOW}</b> 를 돌려준다. 예외도 로그도 없다.
 *
 * <p>푸시 문장도 깨진다. {@code AlertMessageFactory} 가
 * {@code notification SensorType.SALINITY} 의 {@code scale=1} 로 자리수를 고정하는데,
 * 거기에 SG 를 넣으면 <b>1.023 이 "1.0" 으로 반올림돼 값이 문장에서 사라진다.</b>
 *
 * <p>SG 변환은 FE 에 내보내는 경계에서만 한다.
 *
 * <h2>환산 근거</h2>
 *
 * <p>{@code V3__seed_marine_species.sql:14} — "25C 기준: SG 1.020 = 26.60 ppt, 1.025 = 33.20 ppt".
 * 이 두 점을 잇는 직선을 정본으로 삼는다. 앵커가 바뀌면 아래 네 상수만 고치면 되고
 * 기울기는 자동으로 따라온다.
 *
 * <p>온도 보정은 하지 않는다 — 앵커가 25 ℃ 기준이고 도감 범위도 같은 기준이다.
 */
public final class SalinityUnits {

    /** 환산 앵커 하단. {@code V3__seed_marine_species.sql:14} */
    public static final BigDecimal ANCHOR_LOW_SG = new BigDecimal("1.020");
    public static final BigDecimal ANCHOR_LOW_PPT = new BigDecimal("26.60");

    /** 환산 앵커 상단. {@code V3__seed_marine_species.sql:14} */
    public static final BigDecimal ANCHOR_HIGH_SG = new BigDecimal("1.025");
    public static final BigDecimal ANCHOR_HIGH_PPT = new BigDecimal("33.20");

    /**
     * 두 앵커를 잇는 직선의 기울기. 현재 앵커로는 {@code 6.60 / 0.005 = 1320} 이다.
     *
     * <p>상수로 박지 않고 유도한다 — 앵커를 고칠 때 기울기를 함께 고치는 것을 잊으면
     * 두 값이 어긋나고, 그건 테스트가 앵커만 검증하면 잡히지 않는 종류의 사고다.
     */
    private static final BigDecimal PPT_PER_SG = ANCHOR_HIGH_PPT.subtract(ANCHOR_LOW_PPT)
            .divide(ANCHOR_HIGH_SG.subtract(ANCHOR_LOW_SG), MathContext.DECIMAL64);

    /** {@code sensor_reading.value} 가 {@code DECIMAL(10,4)} 라 거기 맞춘다. */
    private static final int PPT_SCALE = 4;

    /**
     * SG 는 1.020~1.025 전 구간이 4자리에서 50 ULP 안에 들어간다. 표시용으로 한 자리 더 준다.
     * (내부 계산에는 SG 를 쓰지 않으므로 이 자리수는 표시 경계에서만 의미가 있다)
     */
    private static final int SG_SCALE = 5;

    private SalinityUnits() {
    }

    /** 비중 → ppt. 온보딩이 저장한 {@code baseline_salinity} 를 계산에 쓰기 전에 통과시킨다. */
    public static BigDecimal toPpt(BigDecimal sg) {
        return ANCHOR_LOW_PPT
                .add(sg.subtract(ANCHOR_LOW_SG).multiply(PPT_PER_SG))
                .setScale(PPT_SCALE, RoundingMode.HALF_UP);
    }

    /** ppt → 비중. FE 표시 경계에서만 쓴다. */
    public static BigDecimal toSg(BigDecimal ppt) {
        return ANCHOR_LOW_SG
                .add(ppt.subtract(ANCHOR_LOW_PPT).divide(PPT_PER_SG, MathContext.DECIMAL64))
                .setScale(SG_SCALE, RoundingMode.HALF_UP);
    }
}
