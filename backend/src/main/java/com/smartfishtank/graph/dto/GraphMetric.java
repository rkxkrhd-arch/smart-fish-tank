package com.smartfishtank.graph.dto;

import com.smartfishtank.sensor.entity.SensorType;

/**
 * 그래프 화면이 그릴 수 있는 지표. {@code ?metric=TEMPERATURE} 로 들어온다.
 *
 * <p><b>{@link SensorType} 을 그대로 쓰지 않는 이유가 있다.</b> 둘은 집합이 다르다.
 * <ul>
 *   <li>{@code ACTIVITY} 는 {@code SensorType} 이 아니다 — {@code vision_result} 에서 온다.
 *       {@code sensor_reading.sensor_type} ENUM 에 그런 값이 없다.</li>
 *   <li>{@code WATER_LEVEL}·{@code FRESHWATER_LEVEL} 은 {@code SensorType} 이지만 그래프 탭이 아니다.
 *       수위는 상태값(NORMAL/EMPTY)이라 추이 선을 그릴 대상이 아니다.</li>
 *   <li>{@code SALINITY} 는 DB ENUM 에만 있고 {@code SensorType} 에는 아예 없다.</li>
 * </ul>
 * {@code SensorType} 을 파라미터로 받으면 <b>비그래프 값은 받아들이고 {@code ACTIVITY} 는 못 받는</b>
 * 어긋난 계약이 된다. 별도 enum 으로 두면 지원하지 않는 값이 자동으로 <b>400</b> 이 된다 —
 * Spring 이 enum 변환에 실패해 {@code MethodArgumentTypeMismatchException} 을 던지고
 * {@code GlobalExceptionHandler} 가 그것을 {@code INVALID_INPUT_VALUE}(C001) 로 처리한다.
 *
 * <p><b>임계값(도감 범위)은 여기 없다.</b> 이 API 는 판정을 하지 않는다 — 원시 집계만 낸다.
 * 정상/주의 구간 판정은 알림 계열의 {@code SpeciesThresholdResolver} 몫이고, 그래프에
 * "정상 범위 밴드" 를 그리는 것은 이번 범위가 아니다(설계서 §1.7).
 */
public enum GraphMetric {

    TEMPERATURE(Source.SENSOR_READING, SensorType.TEMPERATURE, Unit.CELSIUS, ValueKind.CONTINUOUS),
    PH(Source.SENSOR_READING, SensorType.PH, Unit.PH, ValueKind.CONTINUOUS),

    /**
     * 암모니아만 {@link ValueKind#LEVEL} 이다.
     *
     * <p>TCS34725 색상 센서는 농도를 재지 않고 <b>등급만</b> 판정한다({@link com.smartfishtank.sensor.entity.AmmoniaLevel}).
     * 그래서 버킷 대표값이 평균이 아니라 <b>최댓값</b>이다 — SAFE 와 ALARM 의 평균이 ALERT 라는 것은
     * 물리적 의미가 없고, 사용자가 알고 싶은 것은 "그 구간에 가장 위험했던 단계" 다.
     */
    AMMONIA(Source.SENSOR_READING, SensorType.AMMONIA, Unit.LEVEL, ValueKind.LEVEL),

    /**
     * 활동량만 소스가 다르다 — {@code vision_result.activity_level}, 시간축은 {@code detected_at}.
     *
     * <p>롤업 테이블({@code sensor_reading_1h})의 {@code sensor_type} ENUM 에 {@code ACTIVITY} 가 없어
     * 구조적으로 롤업에 못 들어간다. 그래서 이것만 원본 직접 집계다(설계서 §2.6·V7).
     * 단위는 없다 — 활동량은 무차원 수치다.
     */
    ACTIVITY(Source.VISION_RESULT, null, null, ValueKind.CONTINUOUS);

    /**
     * 단위 문자열. <b>{@code TelemetryMapper} 가 {@code sensor_reading.unit} 에 실제로 넣는 값과
     * 일치시킨다.</b> 여기서 새로 지어내면 {@code /sensors/latest} 응답과 {@code /graph} 응답의
     * 단위가 갈라진다.
     *
     * <p>enum 본문이 아니라 중첩 클래스에 두는 이유 — enum 상수는 static 필드보다 먼저
     * 초기화되므로 같은 클래스의 static 필드를 생성자 인자로 쓰면
     * {@code illegal forward reference} 로 컴파일이 막힌다(실측 확인).
     */
    private static final class Unit {
        private static final String CELSIUS = "C";
        private static final String PH = "pH";
        private static final String LEVEL = "LEVEL";

        private Unit() {
        }
    }

    /** 어느 테이블에서 읽는가. */
    public enum Source {
        SENSOR_READING,
        VISION_RESULT
    }

    /** 버킷을 어떻게 대표시키는가. */
    public enum ValueKind {
        /** 평균·최소·최대가 모두 의미 있다. */
        CONTINUOUS,
        /** 등급이라 최댓값만 의미 있다. 평균 금지. */
        LEVEL
    }

    private final Source source;
    private final SensorType sensorType;
    private final String unit;
    private final ValueKind valueKind;

    GraphMetric(Source source, SensorType sensorType, String unit, ValueKind valueKind) {
        this.source = source;
        this.sensorType = sensorType;
        this.unit = unit;
        this.valueKind = valueKind;
    }

    public Source source() {
        return source;
    }

    /**
     * {@code sensor_reading.sensor_type} 에 넣을 값. {@link #ACTIVITY} 는 {@code null} 이다.
     *
     * <p>호출 전에 {@link #source()} 로 갈라라. {@code null} 을 그대로 쿼리에 바인딩하면
     * 조건이 조용히 안 걸려 전 센서를 집계하게 된다.
     */
    public SensorType sensorType() {
        return sensorType;
    }

    /** 표시 단위. {@link #ACTIVITY} 는 {@code null}(무차원). */
    public String unit() {
        return unit;
    }

    public ValueKind valueKind() {
        return valueKind;
    }

    /** 등급형(암모니아)인가. 버킷 대표값을 MAX 로 잡을지 판단하는 데 쓴다. */
    public boolean isLevel() {
        return valueKind == ValueKind.LEVEL;
    }
}
