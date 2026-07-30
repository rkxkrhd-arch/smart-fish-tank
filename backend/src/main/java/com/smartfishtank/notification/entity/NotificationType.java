package com.smartfishtank.notification.entity;

/**
 * 푸시 payload 의 {@code data.type} — <b>FE 와의 계약</b>이다.
 *
 * <p>FE 는 이 값을 보고 탭했을 때 어느 화면으로 보낼지 결정한다. 상수명을 바꾸면
 * 앱이 조용히 분기에 실패하므로, 값 변경·삭제는 반드시 FE 와 합의한 뒤에 한다.
 */
public enum NotificationType {

    /** 급여 완료 */
    FEEDING_DONE,

    /** 급여 실패 (사료 걸림, 기기 오류 등) */
    FEEDING_FAILED,

    /** 기기 연결 끊김 */
    DEVICE_OFFLINE,

    /** 수질 경고 — 주의 범위 */
    WATER_QUALITY_WARNING,

    /** 수질 위험 — 즉시 조치 필요 */
    WATER_QUALITY_CRITICAL
}
