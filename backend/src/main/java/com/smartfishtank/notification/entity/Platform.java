package com.smartfishtank.notification.entity;

/**
 * 푸시 토큰의 기기 플랫폼. {@code push_token.platform} ENUM 과 값이 일치해야 한다.
 *
 * <p>iOS 는 이번 범위에서 제외했다(APNs 인증키 발급에 Apple Developer Program 이 필요).
 * 추가할 때는 Flyway 마이그레이션으로 DB ENUM 을 먼저 늘린 뒤 여기에 상수를 넣는다 —
 * 순서가 바뀌면 {@code ddl-auto: validate} 가 부팅을 막는다.
 *
 * <p>마이그레이션 번호는 <b>V4 부터</b> 쓴다. V2 는 MQTT 브랜치, V3 는 어종 시드가 가져갔다.
 */
public enum Platform {
    ANDROID
}
