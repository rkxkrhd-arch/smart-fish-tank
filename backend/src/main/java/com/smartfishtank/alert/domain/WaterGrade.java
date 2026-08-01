package com.smartfishtank.alert.domain;

import com.smartfishtank.notification.entity.Severity;

/**
 * 연속값 센서(수온·pH)의 판정 등급. Redis 판정 상태의 {@code sev} 칸에 이름 그대로 들어간다.
 *
 * <p>암모니아는 이 축을 쓰지 않는다 — 값이 아니라 단계로 오므로
 * {@code AmmoniaLevel}(SAFE/ALERT/ALARM/TOXIC) 4단계를 그대로 {@code sev} 에 넣는다.
 * 3단계로 접으면 {@code ALARM → TOXIC} 악화가 "변화 없음" 으로 보여 알림이 사라진다.
 *
 * <p>{@code ordinal()} 로 비교하지 않는다. 전이 판정은 <b>같은가 다른가</b>만 보고
 * 방향을 따지지 않는다(2026-08-01 팀 결정 — 악화든 완화든 등급이 바뀌면 즉시 발송).
 */
public enum WaterGrade {

    /** 도감 범위 안 */
    NORMAL,

    /** 도감 밖, 여유폭 이내 */
    WARNING,

    /** 여유폭도 벗어남 */
    CRITICAL;

    /** 알림을 보낼 등급인가. {@code NORMAL} 은 이상치가 아니다. */
    public boolean abnormal() {
        return this != NORMAL;
    }

    /**
     * {@code alert.severity} 와 푸시 payload 의 {@code data.severity}.
     *
     * <p>{@code NORMAL} 이 {@code INFO} 인 것은 회복 알림 때문이다 — 회복도 사건이라
     * 자기 행과 자기 푸시를 갖는데, 그 심각도는 "알려주기만 하면 되는 것" 이다.
     */
    public Severity severity() {
        return switch (this) {
            case NORMAL -> Severity.INFO;
            case WARNING -> Severity.WARNING;
            case CRITICAL -> Severity.CRITICAL;
        };
    }
}
