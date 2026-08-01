package com.smartfishtank.notification.entity;

/**
 * 알림의 심각도. 푸시 payload 의 {@code data.severity} 이며 DB {@code alert.severity}
 * ENUM 과 값이 일치한다.
 *
 * <p><b>심각도를 {@code type} 에 섞지 않는 이유</b> — 예전의
 * {@code WATER_QUALITY_WARNING} / {@code WATER_QUALITY_CRITICAL} 처럼 타입에 심각도를
 * 붙이면 센서 N종 × 방향 2 × 심각도 3 으로 타입이 조합 폭발한다. 센서가 하나 늘 때마다
 * FE 의 분기문을 고쳐야 한다. 독립 축으로 떼어두면 <b>센서가 늘어도 FE 코드가 안 바뀐다.</b>
 */
public enum Severity {

    /** 알려주기만 하면 되는 것 — 급여 완료, 정상 회복 */
    INFO,

    /** 주의 범위 — 지켜봐야 한다 */
    WARNING,

    /** 즉시 조치가 필요하다 */
    CRITICAL
}
