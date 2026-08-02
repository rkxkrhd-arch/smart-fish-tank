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
 * <p>🔴 <b>{@code TelemetryMapper.tankWaterRow} 의 진리표를 근거로 삼지 마라.</b>
 * 그 표는 네 조합 중 둘이 뒤집혀 있다 — {@code (잠김,잠김)} 을 {@code SENSOR_FAULT} 로,
 * 물리적으로 불가능한 {@code (노출,잠김)} 을 {@code HIGH} 로 저장한다. 염도 산출이
 * payload 의 원시 불리언에서 직접 시작하는 것은 그 오류를 물려받지 않기 위해서다.
 * (매퍼 수정은 별도 티켓 — WATER_LEVEL 알림 문구와 HW 자동제어 해석까지 걸린다)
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
}
