package com.smartfishtank.alert.domain;

/**
 * {@code alert.alert_type} ENUM 과 값·순서가 일치한다.
 *
 * <pre>
 * V1__init.sql                 WATER_QUALITY · LEAK · SENSOR · DEVICE · BEHAVIOR
 * V20260730_1 (S15P11E205-107) BEHAVIOR 제거
 * V20260801_1 (S15P11E205-186) FEEDING 추가 → <b>현재 5값</b>
 * </pre>
 *
 * <p>🔴 값은 반드시 <b>끝에</b> 붙인다. ENUM 은 내부적으로 1부터의 정수로 저장돼 순서가 곧 값이다.
 *
 * <p>🔴 {@code BEHAVIOR} 를 되살리지 마라. 트리거 소스였던 {@code vision_result.abnormal_behavior}
 * 컬럼이 사라져 영원히 만들어질 수 없는 값이다.
 *
 * <p>⚠️ {@code ddl-auto: validate} 는 <b>ENUM 의 값 목록을 검사하지 않는다</b>(Hibernate 는
 * enum 과 varchar 를 동등하게 본다). 여기에 DB 에 없는 값을 추가해도 부팅은 통과하고,
 * 그 값을 INSERT 하는 순간에야 {@code Data truncated for column} 으로 터진다.
 * 값을 늘리려면 반드시 마이그레이션을 먼저 넣어라.
 *
 * <h2>수온·pH·암모니아가 전부 {@code WATER_QUALITY} 인 이유</h2>
 *
 * 어느 센서인지는 {@code sensor_type} 축이 말한다. 두 축에 같은 정보를 넣으면
 * 불일치할 때 무엇을 믿을지 FE 가 분기해야 한다.
 *
 * <p>수위에 {@code LEAK} 을 쓰면 안 된다 — 증발일 수도 있어 거짓말이 된다.
 */
public enum AlertType {

    /** 수질·환경 센서값 이상. 수온·pH·암모니아가 전부 여기 해당한다. */
    WATER_QUALITY,

    /** 누수. 지금은 판정 주체가 없다. */
    LEAK,

    /** 센서 자체의 고장·미수신. */
    SENSOR,

    /** 기기 연결 문제. */
    DEVICE,

    /**
     * 급여. FE 알림 요청서로 추가됐다.
     *
     * <p>지금 이 값을 쓰는 코드는 없다 — 급여 사건의 원천은 {@code actuator_event} 이고
     * 그쪽은 {@code S15P11E205-195} 소유다. 스키마를 먼저 열어 두는 것이다.
     */
    FEEDING
}
