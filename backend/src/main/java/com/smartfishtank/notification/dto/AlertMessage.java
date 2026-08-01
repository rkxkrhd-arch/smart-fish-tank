package com.smartfishtank.notification.dto;

/**
 * 사용자가 읽는 알림 문장. FCM 의 {@code notification.title} / {@code notification.body} 가 된다.
 *
 * <p>{@code data} 와 역할이 다르다 — <b>{@code data} 는 앱이 쓰는 기계값이고 이건 사람이
 * 읽는 문장이다.</b> 둘을 모두 보내면 FE 는 이 문장을 그대로 띄울 수도 있고, {@code data} 로
 * 직접 문장을 조립할 수도 있다. 앱이 꺼져 있을 때 OS 가 띄우는 알림에는 이 문장이 쓰인다.
 */
public record AlertMessage(String title, String body) {
}
