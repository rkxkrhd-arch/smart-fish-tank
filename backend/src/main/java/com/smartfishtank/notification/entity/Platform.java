package com.smartfishtank.notification.entity;

/**
 * 푸시 토큰의 기기 플랫폼. {@code push_token.platform} ENUM 과 값이 일치해야 한다.
 *
 * <p>iOS 는 이번 범위에서 제외했다(APNs 인증키 발급에 Apple Developer Program 이 필요).
 * 추가할 때는 Flyway 마이그레이션으로 DB ENUM 을 먼저 늘린 뒤 여기에 상수를 넣는다 —
 * 순서가 바뀌면 {@code ddl-auto: validate} 가 부팅을 막는다.
 *
 * <p><b>{@code IOS} 추가는 "더하기" 마이그레이션이다</b>(ENUM 값 추가). 기존 코드를 깨지
 * 않으므로 iOS 기능 완성을 기다릴 필요가 없고, <b>작은 MR 로 먼저 흘려보내는 것이 맞다</b> —
 * 마이그레이션은 기능의 일부가 아니라 선행 조건이다. 번호는 <b>관제탑에 확인</b>하고 받는다
 * (V1~V4 는 이미 배정됐다).
 */
public enum Platform {
    ANDROID
}
