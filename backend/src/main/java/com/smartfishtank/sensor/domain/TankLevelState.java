package com.smartfishtank.sensor.domain;

/**
 * 수위 접점 두 개의 조합 → 어항 수위 상태.
 *
 * <h2>어느 접점이 위인가</h2>
 *
 * <p>{@code tankAbnormal}(GP9) 이 <b>위</b>고 {@code tankNormal}(GP8) 이 <b>아래</b>다.
 * 짐작이 아니라 HW 소스 세 곳이 같은 말을 한다.
 *
 * <pre>
 * config.py:25-27          PIN_LEVEL_TANK_NORMAL=8 · PIN_LEVEL_TANK_ABNORMAL=9
 * docs/pico-pinmap.md:23   GP9 = "비정상·과수위 감지"
 * auto_control.py:344-356  tank_normal 이 참일 때만 tank_abnormal 참을 과수위로 인정하고
 *                          배수 펌프를 돌린다 — 아래가 잠긴 상태에서 위까지 잠겨야 넘침이다
 * </pre>
 *
 * <h2>가능한 상태는 셋뿐이다</h2>
 *
 * <p>물이 줄면 중력 때문에 <b>위쪽이 먼저</b> 물 밖으로 나온다. 그래서
 * "위는 잠겼는데 아래가 노출" 은 물리적으로 만들 수 없는 조합이고, 관측되면 고장이다.
 * 접점이 두 개뿐이라 <b>염도가 연속값이 아니라 3단 계단</b>이 되는 근본 이유가 여기 있다.
 *
 * <pre>
 * 아래   위    상태        부피      염도
 * ────────────────────────────────────────────
 * 잠김  잠김   OVERFILL   가장 큼   가장 낮음
 * 잠김  노출   NORMAL     중간      기준
 * 노출  노출   LOW        가장 작음  가장 높음
 * 노출  잠김   FAULT      —         산출하지 않는다
 * </pre>
 *
 * <h2>이 enum 이 저장 코드(0·1·2·9)의 정본이다</h2>
 *
 * <p>{@code sensor_reading.value} 에 들어가는 숫자와 이 enum 을 잇는 곳은
 * {@link #levelCode()}·{@link #ofLevelCode(java.math.BigDecimal)} 뿐이다.
 * {@code TelemetryMapper} 가 그 변환을 자기 안에 한 벌 더 갖고 있었고, 그래서
 * 2026-08-02 에 네 조합 중 둘이 뒤집힌 사고가 났다(S15P11E205-232). 규칙이 두 벌이면
 * 반드시 한쪽만 고친다 — 그 사고의 재발을 막으려고 인코딩까지 여기로 모았다.
 *
 * <p>🔴 <b>이 왕복이 알림 전이 판정의 유일한 입력 경로다.</b> 염도 알림은 값이 아니라
 * <b>상태</b>가 바뀔 때 나가는데({@code AlertPipeline}), 염도 행에는 상태가 안 적혀 있고
 * 같은 telemetry 가 만든 WATER_LEVEL 행에만 코드로 남는다. 저 두 메서드를 지우거나
 * 코드값을 바꾸면 <b>물이 넘쳤다가 마르는 전이가 조용히 사라진다.</b>
 */
public enum TankLevelState {

    /** 위 접점까지 잠겼다. 정상 수위선을 넘은 과수위다. */
    OVERFILL,

    /** 아래만 잠겼다. 두 접점 사이 = 정상 구간. */
    NORMAL,

    /** 아래도 노출됐다. 증발이 진행된 저수위. */
    LOW,

    /** 위는 잠겼는데 아래가 노출 — 물리적으로 불가능하다. 센서 고장. */
    FAULT;

    /**
     * @param lowerSubmerged 아래 접점이 잠겼나 — payload 의 {@code waterLevel.tankNormal}
     * @param upperSubmerged 위 접점이 잠겼나 — payload 의 {@code waterLevel.tankAbnormal}
     */
    public static TankLevelState of(boolean lowerSubmerged, boolean upperSubmerged) {
        if (!lowerSubmerged) {
            // 아래가 노출됐는데 위가 잠겨 있을 수는 없다.
            return upperSubmerged ? FAULT : LOW;
        }
        return upperSubmerged ? OVERFILL : NORMAL;
    }

    /** 이 상태로 염도를 산출해도 되는가. 고장난 센서로 만든 값은 값이 아니다. */
    public boolean usableForSalinity() {
        return this != FAULT;
    }

    /**
     * {@code sensor_reading.value} 에 저장하는 코드.
     *
     * <p>값이 <b>수위 오름차순이 아니다</b> — {@code FAULT} 가 9 다. 정렬이나 대소 비교에
     * 쓰지 마라. 고장을 9 로 둔 것은 {@code sensor_reading} 다른 상태 코드들의 관례이고,
     * 나중에 상태가 하나 늘어도 3 을 쓸 수 있게 자리를 비워 둔 것이다.
     *
     * <p>이 숫자는 <b>이미 DB 에 쌓여 있는 값</b>이라 바꿀 수 없다. 바꾸면 지난 행들이
     * 다른 상태로 읽힌다(2026-08-05 기준 tank 1 에 923행).
     */
    public int levelCode() {
        return switch (this) {
            case LOW -> 0;
            case NORMAL -> 1;
            case OVERFILL -> 2;
            case FAULT -> 9;
        };
    }

    /**
     * 저장된 코드 → 상태. {@link #levelCode()} 의 역이다.
     *
     * <p>{@code BigDecimal} 을 받는 이유는 호출자가 {@code sensor_reading.value}
     * ({@code DECIMAL(10,4)})를 그대로 넘기기 때문이다. {@code 1.0000} 과 {@code 1} 이
     * 같은 상태여야 하므로 스케일을 없애고 정수로 본다.
     *
     * @return 모르는 코드거나 {@code null} 이면 {@code null}. <b>예외를 던지지 않는다</b> —
     *         이 값은 MQTT 콜백 스레드에서 판정 도중에 읽히고, 거기서 던지면
     *         Paho 가 연결을 끊어 그 뒤로 아무 센서값도 들어오지 않는다.
     *         호출자는 {@code null} 을 "상태를 모른다" 로 다룬다
     */
    public static TankLevelState ofLevelCode(java.math.BigDecimal value) {
        if (value == null) {
            return null;
        }
        int code = value.setScale(0, java.math.RoundingMode.HALF_UP).intValue();
        for (TankLevelState state : values()) {
            if (state.levelCode() == code) {
                return state;
            }
        }
        return null;
    }
}
