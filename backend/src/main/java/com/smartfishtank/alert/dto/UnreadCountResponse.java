package com.smartfishtank.alert.dto;

/**
 * {@code GET /api/v1/tanks/{tankId}/alerts/unread-count} 응답.
 *
 * <p>홈 화면 종 아이콘 배지 전용이다. <b>홈은 목록을 부르지 않는다.</b>
 * 그래서 목록 DTO 를 재사용하지 않고 숫자 하나만 담는다 — 이 경로는 주기적으로 불릴 수 있다.
 *
 * <p>객체로 감싸는 이유는 나중에 필드가 늘어도 계약이 깨지지 않게 하기 위해서다.
 * 숫자만 내보내면 그때 응답 타입 자체가 바뀐다.
 *
 * <h2>🔴 필드 이름은 {@code count} 다. {@code unreadCount} 가 아니다</h2>
 *
 * <p>FE 요청서({@code FE-요청-알림조회API-0802.md} §1-3)가 명시한 모양이
 * {@code { success: true, data: { count: 3 } }} 다. 클래스 이름이 {@code Unread…} 라
 * 필드까지 {@code unreadCount} 로 맞추고 싶어지지만, <b>"안 읽은" 이라는 한정은 이미
 * 경로({@code /alerts/unread-count})와 타입 이름이 말하고 있다.</b> 필드에서 한 번 더
 * 반복하면 계약만 어긋나고 얻는 것이 없다.
 *
 * <p>어긋났을 때 조용하다는 점이 위험하다 — FE 는 {@code data.count} 가 {@code undefined}
 * 라 배지를 그냥 안 그린다. 에러도 로그도 없고 <b>"알림이 하나도 없다" 와 구별되지 않는다.</b>
 * 그래서 테스트가 {@code count} 존재와 {@code unreadCount} 부재를 <b>둘 다</b> 단언한다.
 */
public record UnreadCountResponse(long count) {
}
