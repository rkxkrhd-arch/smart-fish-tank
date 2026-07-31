package com.smartfishtank.sensor.entity;

import java.util.Arrays;
import java.util.Optional;

/**
 * 암모니아 등급 (HW 확정 2026-07-29).
 *
 * <p>TCS34725 색상 센서는 색을 비교해 <b>등급만</b> 판정한다. 농도를 재지 않는다.
 *
 * <p>그런데 {@code sensor_reading.value} 는 {@code DECIMAL(10,4) NOT NULL} 이라 문자열을 담을 수 없다.
 * 그래서 <b>{@code value} 에는 서수를, {@code status} 에는 등급명</b>을 넣는다.
 *
 * <pre>
 * "SAFE"  → value=0  status='SAFE'
 * "TOXIC" → value=3  status='TOXIC'
 * </pre>
 *
 * <p><b>ppm 을 {@code value} 에 넣으면 안 된다.</b> {@code 0.05} 는 그 등급이 대응하는
 * <b>기준 농도</b>지 측정값이 아니다. 넣으면 없는 정밀도를 지어내는 것이고,
 * {@code sensor_reading_1m} 의 avg 가 물리적 의미를 잃는다. ppm 은 알림 문구용으로만 들고 있는다.
 */
public enum AmmoniaLevel {

    SAFE(0, "0.02"),
    ALERT(1, "0.05"),
    ALARM(2, "0.2"),
    TOXIC(3, "0.5");

    private final int level;
    private final String thresholdPpm;

    AmmoniaLevel(int level, String thresholdPpm) {
        this.level = level;
        this.thresholdPpm = thresholdPpm;
    }

    /** {@code sensor_reading.value} 에 넣을 서수. 위험도 오름차순이라 비교·정렬에 쓸 수 있다. */
    public int level() {
        return level;
    }

    /** 이 등급에 대응하는 기준 농도(ppm). 측정값이 아니라 표시·알림 문구용이다. */
    public String thresholdPpm() {
        return thresholdPpm;
    }

    /**
     * 즉시 알림이 필요한 등급인가.
     *
     * <p>암모니아 독성은 <b>어종과 무관</b>하다. 수온·pH 는 어종 기준({@code marine_species})으로
     * 판정하지만 이것만은 고정이다. {@code TOXIC} 은 물고기를 빠르게 죽인다.
     */
    public boolean isCritical() {
        return this == TOXIC;
    }

    /**
     * 문자열 → 등급. <b>모르는 값이 와도 예외를 던지지 않는다.</b>
     *
     * <p>HW 가 등급을 하나 추가했다는 이유로 telemetry 메시지 전체가 유실되면 안 된다.
     * 빈 {@code Optional} 을 돌려주면 호출부가 <b>암모니아 행만 건너뛰고</b> 나머지 센서는 저장한다.
     *
     * <p>대소문자를 구분한다. {@code "safe"} 를 받아주면 계약이 어긋난 것을 조용히 덮게 되고,
     * 그러면 HW 쪽 변경을 알아챌 기회를 잃는다.
     */
    public static Optional<AmmoniaLevel> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(v -> v.name().equals(raw))
                .findFirst();
    }
}
