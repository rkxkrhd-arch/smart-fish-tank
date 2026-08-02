package com.smartfishtank.alert.dto;

/**
 * {@code GET /api/v1/tanks/{tankId}/alerts/unread-count} 응답.
 *
 * <p>홈 화면 종 아이콘 배지 전용이다. <b>홈은 목록을 부르지 않는다.</b>
 * 그래서 목록 DTO 를 재사용하지 않고 숫자 하나만 담는다 — 이 경로는 주기적으로 불릴 수 있다.
 *
 * <p>객체로 감싸는 이유는 나중에 필드가 늘어도 계약이 깨지지 않게 하기 위해서다.
 * 숫자만 내보내면 그때 응답 타입 자체가 바뀐다.
 */
public record UnreadCountResponse(long unreadCount) {
}
