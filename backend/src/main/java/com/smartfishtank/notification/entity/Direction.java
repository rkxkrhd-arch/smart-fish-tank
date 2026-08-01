package com.smartfishtank.notification.entity;

/**
 * 이상치가 임계 범위의 <b>어느 쪽</b>을 벗어났는지. 푸시 payload 의 {@code data.direction}.
 *
 * <p>FE 는 이 값으로 문구의 방향(↑ / ↓)과 화살표 아이콘을 고른다.
 *
 * <p><b>{@code FAULT} 를 여기 넣지 않는다.</b> 센서 고장은 {@code type} 축의
 * {@link NotificationType#SENSOR_FAULT} 로 표현한다. 같은 정보를 두 축에 두면
 * "둘이 불일치하면 무엇을 믿나"를 FE 가 분기해야 하고, 그게 바로 직교 분해로
 * 없애려던 {@code switch} 다. 이 축의 의미는 <b>"높음/낮음" 하나로만</b> 유지한다.
 * 센서와 무관한 알림이나 고장 알림에는 {@code direction} 을 아예 넣지 않는다.
 */
public enum Direction {

    /** 상한을 넘었다 */
    ABOVE,

    /** 하한 아래로 떨어졌다 */
    BELOW
}
