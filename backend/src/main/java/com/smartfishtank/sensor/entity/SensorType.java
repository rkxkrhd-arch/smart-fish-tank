package com.smartfishtank.sensor.entity;

/**
 * {@code sensor_reading.sensor_type} 의 값. DB 에는 {@code EnumType.STRING} 으로 저장된다.
 *
 * <p>🔴 <b>같은 이름의 enum 이 {@code notification} 패키지에도 있다.</b> 두 enum 을 잇는
 * 유일한 지점은 {@code alert.service.SensorTypeBridge} 다. 선언 순서를 그쪽과 맞춰 두는 것은
 * 취향이 아니다 — 판정 구간표가 {@code EnumMap} 이라 <b>선언 순서가 곧 FE 화면의 항목 순서</b>다
 * ({@code ThresholdQueryService}).
 *
 * <h2>{@code SALINITY} 는 측정이 아니라 파생값이다</h2>
 *
 * <p>어항에 염도 센서가 없고 {@code TelemetryPayload} 에도 필드가 없다. 이 값은 수위 접점
 * 두 개에서 증발 보존으로 역산한다({@code sensor.domain.SalinityCalculator}). 그래서 성격이
 * 다르다 — <b>추정치이고, 연속값이 아니라 3단 계단이다.</b> 행에는 {@code status='ESTIMATED'}
 * 가 붙어 측정과 구별된다.
 *
 * <p>단위는 <b>ppt</b> 다. 판정 구간이 {@code marine_species.salinity_min/max} 에서 오고
 * 그게 ppt(흰동가리 26.60~33.20)이기 때문이다. SG 변환은 FE 로 나가는 경계에서만 한다 —
 * 근거는 {@code sensor.domain.SalinityUnits} 에 적혀 있다.
 */
public enum SensorType {
    TEMPERATURE, PH, AMMONIA, WATER_LEVEL, SALINITY, FRESHWATER_LEVEL
}
