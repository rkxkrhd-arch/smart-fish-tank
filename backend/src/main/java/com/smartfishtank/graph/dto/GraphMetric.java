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
     * 염도만 {@link ValueKind#STEP} 이다 (S15P11E205-258).
     *
     * <p>염분 센서가 없다. 이 값은 수위 접점 <b>두 개</b>에서 증발 보존으로 역산한 추정치이고
     * ({@code SalinityCalculator}), 그래서 관측 가능한 값이 <b>셋뿐</b>이다. 두 상태 사이의
     * 숫자는 존재하지 않는다 — 물이 두 접점 사이에 있으면 아래만 잠긴 그 상태고, 그 상태의
     * 염도는 하나다.
     *
     * <p>그래서 <b>버킷 대표값이 평균이 아니다.</b> 26.39(과수위)와 36.29(저수위)의 평균
     * 31.34 는 <b>한 번도 관측된 적 없는 값</b>이고, 그걸 점으로 찍으면 그래프가 관측하지 않은
     * 수위를 그린다. 암모니아가 같은 이유로 평균을 금지하고 최댓값만 쓰는 것과 같은 판단이다.
     *
     * <p>단위는 {@code "ppt"} 다 — {@code TelemetryMapper.UNIT_PPT} 와 같은 문자열이어야 한다.
     * SG(1.023)로 바꾸지 마라. 저장·판정 축이 ppt 이고 SG 변환은 FE 경계에서만 한다
     * ({@code SalinityUnits}).
     */
    SALINITY(Source.SENSOR_READING, SensorType.SALINITY, Unit.PPT, ValueKind.STEP),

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
        private static final String PPT = "ppt";

        private Unit() {
        }
    }

    /** 어느 테이블에서 읽는가. */
    public enum Source {
        SENSOR_READING,
        VISION_RESULT
    }

    /**
     * 버킷을 어떻게 대표시키는가. <b>응답에 그대로 실려 나가는 FE 계약이다</b>
     * ({@code GraphHistoryResponse.valueKind}) — FE 가 지표 이름 목록을 하드코딩하지 않고
     * 이 값으로 렌더링을 고르게 하려는 것이다. 렌더링 규칙의 정본도 서버여야 한다.
     */
    public enum ValueKind {
        /** 평균·최소·최대가 모두 의미 있다. 선으로 잇는다. */
        CONTINUOUS,
        /** 등급이라 최댓값만 의미 있다. 평균 금지. */
        LEVEL,
        /**
         * 값이 유한개의 계단이다. <b>평균 금지 · 보간 금지.</b>
         *
         * <p>{@link #CONTINUOUS} 와 다른 점은 두 가지다.
         * <pre>
         * 집계   avg 를 채우지 않는다. min·max 는 실제로 관측된 계단값이라 그대로 준다
         * 렌더   점 사이를 직선으로 잇지 않는다 — 그 선분 위의 값은 관측된 적이 없다
         * </pre>
         *
         * <p>한 버킷 안에서 {@code min != max} 면 <b>그 구간에 상태가 바뀌었다</b>는 뜻이다.
         * 그 사실을 평균 하나로 접으면 사라진다. 지금 염도가 유일한 {@code STEP} 지표다.
         */
        STEP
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

    /**
     * 계단형(염도)인가. <b>평균을 싣지 않을지</b> 판단하는 데 쓴다.
     *
     * <p>{@link #isLevel()} 과 함께 쓸 때 순서가 중요하지 않도록 두 조건은 서로 배타적이다 —
     * 한 지표가 {@code LEVEL} 이면서 {@code STEP} 일 수는 없다.
     */
    public boolean isStep() {
        return valueKind == ValueKind.STEP;
    }
}
