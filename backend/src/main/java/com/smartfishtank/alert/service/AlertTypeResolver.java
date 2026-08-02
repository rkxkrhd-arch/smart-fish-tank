package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.AlertType;
import com.smartfishtank.notification.entity.SensorType;

/**
 * 우리 축({@code alert_type} · {@code sensor_type}) → <b>FE 의 {@code type}</b>.
 *
 * <h2>🔴 FE 의 {@code type} 은 우리 {@code alertType} 이 아니다</h2>
 *
 * 가장 틀리기 쉬운 지점이다. 이름이 같아서 그대로 내보내기 쉬운데 축이 다르다.
 *
 * <pre>
 * 우리 alertType   WATER_QUALITY · LEAK · SENSOR · DEVICE · FEEDING       사건의 종류
 * FE 의 type       TEMPERATURE · PH · AMMONIA · WATER_LEVEL · SALINITY
 *                  FEEDING · BEHAVIOR · SENSOR_FAULT · DEVICE_OFFLINE     센서·사건 혼합
 * </pre>
 *
 * FE 는 이 값으로 <b>아이콘 모양 · 상단 필터 탭 · 상세 진입 여부</b> 세 가지를 정한다.
 * 우리 값을 그대로 보내면 수온·pH·암모니아가 전부 {@code WATER_QUALITY} 한 칸에 뭉쳐
 * 필터 탭이 무너진다.
 *
 * <h2>변환</h2>
 *
 * <pre>
 * sensorType 이 있으면        그 이름 그대로
 * FRESHWATER_LEVEL            → WATER_LEVEL 로 접는다   FE 목록에 없는 값이다(사용자 결정)
 * sensorType 이 없으면        alertType 으로 정한다
 *   SENSOR                    → SENSOR_FAULT
 *   DEVICE                    → DEVICE_OFFLINE
 * </pre>
 *
 * <p><b>정보 손실이 없다.</b> {@code SENSOR_ABNORMAL}/{@code SENSOR_RECOVERED} 구분은
 * {@code stage} 가 한다({@code NORMAL} 이면 복귀). {@code sensorType} 키도 응답에 그대로 남긴다 —
 * 중복이지만 FE 가 둘 중 무엇으로 분기하든 맞게 된다.
 *
 * <p>⚠️ 운영에서 실제로 만들어지는 값은 지금 {@code TEMPERATURE} 하나뿐이다.
 * 판정 대상은 수온·pH·암모니아인데 pH·암모니아 센서 데이터가 들어오지 않고,
 * 값이 들어오는 수위는 판정 대상이 아니다(2026-08-01 실측).
 * <b>FE 의 필터 탭 대부분이 비는 것이 정상이다.</b>
 */
public final class AlertTypeResolver {

    private AlertTypeResolver() {
    }

    /** @param sensorType {@code null} 이면 센서와 무관한 알림이다 */
    public static String resolve(AlertType alertType, SensorType sensorType) {
        if (sensorType != null) {
            // 보충통 잔량은 FE 목록에 없는 값이라 어항 수위로 접는다.
            // 화면에서 둘을 구분할 방법이 없어 접는 편이 모르는 값을 보내는 것보다 낫다.
            return sensorType == SensorType.FRESHWATER_LEVEL
                    ? SensorType.WATER_LEVEL.name()
                    : sensorType.name();
        }

        if (alertType == null) {
            return "UNKNOWN";
        }

        // default 를 두지 않는다. alert_type 에 값이 늘면 컴파일이 깨져 여기를 고치도록 강제된다.
        return switch (alertType) {
            case SENSOR -> "SENSOR_FAULT";
            case DEVICE -> "DEVICE_OFFLINE";
            case WATER_QUALITY, LEAK, FEEDING -> alertType.name();
        };
    }
}
