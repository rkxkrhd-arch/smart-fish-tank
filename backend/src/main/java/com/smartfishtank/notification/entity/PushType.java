package com.smartfishtank.notification.entity;

/**
 * 푸시 payload 의 {@code data.type} — <b>FE 와의 계약이다.</b>
 * (2026-08-01 FE 알림 요청서로 확정)
 *
 * <p>FE 는 이 값 하나로 세 가지를 정한다.
 * <pre>
 * 아이콘 모양 · 상단 필터 탭 · 상세 진입 여부
 * </pre>
 *
 * <h2>🔴 {@link NotificationType} 과 다른 축이다</h2>
 *
 * 예전에는 {@code data.type} 에 {@code NotificationType} 값({@code SENSOR_ABNORMAL} 같은
 * <b>사건명</b>)을 그대로 실었다. FE 가 그 자리에 기대하는 것은 <b>센서명</b>이다.
 *
 * <pre>
 * NotificationType   무슨 일이 일어났는가   이상 · 회복 · 고장 · 급여     ← 백엔드 내부 축
 * PushType           어느 대상에 대한 것인가  수온 · pH · 급여 · 기기      ← FE 화면 축
 * </pre>
 *
 * <p>둘을 섞지 마라. 내부 축을 그대로 내보내면 백엔드가 사건 종류를 하나 늘리는 순간
 * FE 의 {@code switch} 가 깨진다. 그걸 끊으려고 변환 지점을 하나 둔다.
 *
 * <h2>접어도 정보가 사라지지 않는다</h2>
 *
 * <pre>
 * FRESHWATER_LEVEL → WATER_LEVEL    FE 목록에 보충통 수위가 없다(사용자 결정)
 * FEEDING_DONE     → FEEDING        성패는 severity·stage 가 말한다
 * FEEDING_FAILED   → FEEDING
 * SENSOR_ABNORMAL  → 센서명          이상/회복 구분은 stage 가 말한다 —
 * SENSOR_RECOVERED → 센서명          <b>NORMAL 이면 복귀, 나머지면 이상</b>
 * </pre>
 */
public enum PushType {

    /** 수온 */
    TEMPERATURE,

    /** 염도 */
    SALINITY,

    /** 산성도 */
    PH,

    /** 암모니아 */
    AMMONIA,

    /** 어항 수위. 보충통 잔량({@code FRESHWATER_LEVEL})도 여기로 접힌다. */
    WATER_LEVEL,

    /** 급여. 완료·실패가 모두 여기로 접힌다. */
    FEEDING,

    /**
     * 이상 행동.
     *
     * <p>지금 이 값을 만드는 코드는 없다 — 판정 주체가 AI vision({@code S15P11E205-194})이고
     * 트리거였던 {@code vision_result.abnormal_behavior} 는 제거된 상태다.
     * FE 계약 목록에 있어서 <b>자리만 열어 둔다.</b>
     */
    BEHAVIOR,

    /** 센서 고장 · 값 미수신 */
    SENSOR_FAULT,

    /** 기기 연결 끊김 */
    DEVICE_OFFLINE;

    /**
     * 내부 축 두 개 → FE 축 하나.
     *
     * <p>{@code sensorType} 이 있으면 <b>그쪽이 이긴다.</b> 센서가 붙은 알림은 무슨 일이
     * 일어났든 FE 에서 그 센서의 항목이기 때문이다.
     *
     * @param sensorType 센서와 무관한 알림(급여·기기 연결)은 {@code null}
     * @return 대응하는 FE 계약값. 정할 수 없으면 {@code null} — 아래 설명 참조
     */
    public static PushType of(NotificationType type, SensorType sensorType) {
        if (sensorType != null) {
            return switch (sensorType) {
                case TEMPERATURE -> TEMPERATURE;
                case PH -> PH;
                case AMMONIA -> AMMONIA;
                case SALINITY -> SALINITY;
                // 보충통 잔량은 FE 목록에 없다. 어항 수위로 접는다(사용자 결정).
                case WATER_LEVEL, FRESHWATER_LEVEL -> WATER_LEVEL;
            };
        }

        return switch (type) {
            case FEEDING_DONE, FEEDING_FAILED -> FEEDING;
            case DEVICE_OFFLINE -> DEVICE_OFFLINE;
            case SENSOR_FAULT -> SENSOR_FAULT;

            // 센서 경보인데 어느 센서인지 모른다 = 호출자의 버그다.
            // 여기서 아무 값이나 고르면 FE 가 엉뚱한 화면으로 보낸다 — 그건 조용히 틀리는 쪽이고,
            // 발송 로그만 봐서는 절대 찾을 수 없다. 정하지 못했다는 사실을 그대로 돌려준다.
            case SENSOR_ABNORMAL, SENSOR_RECOVERED -> null;
        };
    }
}
