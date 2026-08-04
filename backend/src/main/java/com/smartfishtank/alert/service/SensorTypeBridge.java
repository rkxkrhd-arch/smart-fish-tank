package com.smartfishtank.alert.service;

/**
 * 🔴 <b>같은 이름의 enum 이 두 개다.</b> 그 둘을 잇는 유일한 지점이다.
 *
 * <pre>
 * com.smartfishtank.sensor.entity.SensorType         6값   TEMPERATURE PH AMMONIA WATER_LEVEL SALINITY FRESHWATER_LEVEL
 * com.smartfishtank.notification.entity.SensorType   6값   같은 여섯 값
 * </pre>
 *
 * <p>판정 파이프라인이 정확히 이 경계에 선다 — 입력은 {@code SensorReading.sensorType}
 * (sensor 쪽), 출력은 {@code alert.sensor_type} 과 푸시 payload(notification 쪽)다.
 *
 * <h2>왜 위험한가</h2>
 *
 * 여섯 값이 <b>양쪽에 똑같은 이름으로</b> 있다. 그래서 import 를 잘못 써도 컴파일이
 * 통과하고 의미만 조용히 틀린다. 컴파일러가 잡아주지 않는 종류의 실수다.
 *
 * <p>🔴 <b>2026-08-03(S15P11E205-234)부터 더 위험해졌다.</b> 전에는 sensor 쪽에 없는
 * {@code SALINITY} 가 안전망이었다 — 잘못 import 하면 그 값에서 컴파일이 깨졌다.
 * 염도 판정을 연결하면서 양쪽이 6값으로 같아져 <b>그 안전망이 사라졌다.</b>
 *
 * <h2>규칙</h2>
 *
 * <ul>
 *   <li>{@code alert} 패키지는 <b>sensor 쪽만</b> import 한다</li>
 *   <li>notification 쪽으로의 변환은 <b>여기서만</b> 한다</li>
 *   <li>두 이름을 한 파일에서 쓰므로 이 클래스 안에서는 <b>전부 완전한 이름</b>으로 적는다 —
 *       Java 에는 import alias 가 없어서 이게 유일하게 안전한 형태다</li>
 * </ul>
 *
 * <p>방향은 sensor → notification 뿐이다. 이제 6 → 6 전단사라 값이 빠지지도 겹치지도 않는다.
 * 반대 방향은 <b>필요한 곳이 없어서</b> 만들지 않는다 — 판정의 입력은 언제나 sensor 쪽이다.
 */
public final class SensorTypeBridge {

    private SensorTypeBridge() {
    }

    /**
     * {@code switch} 에 {@code default} 를 두지 않는다. sensor 쪽에 값이 하나 늘면
     * <b>컴파일이 깨져</b> 여기를 고치도록 강제된다. {@code default} 를 두면 새 센서가
     * 조용히 잘못된 값으로 매핑되거나 런타임에 터진다.
     */
    public static com.smartfishtank.notification.entity.SensorType toNotification(
            com.smartfishtank.sensor.entity.SensorType sensorType) {

        return switch (sensorType) {
            case TEMPERATURE -> com.smartfishtank.notification.entity.SensorType.TEMPERATURE;
            case PH -> com.smartfishtank.notification.entity.SensorType.PH;
            case AMMONIA -> com.smartfishtank.notification.entity.SensorType.AMMONIA;
            case WATER_LEVEL -> com.smartfishtank.notification.entity.SensorType.WATER_LEVEL;
            case SALINITY -> com.smartfishtank.notification.entity.SensorType.SALINITY;
            case FRESHWATER_LEVEL -> com.smartfishtank.notification.entity.SensorType.FRESHWATER_LEVEL;
        };
    }
}
