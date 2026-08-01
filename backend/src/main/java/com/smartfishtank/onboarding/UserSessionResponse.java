package com.smartfishtank.onboarding;

/**
 * 앱이 스플래시에서 받는 값. {@code POST /users} 와 {@code GET /users/{id}} 가 같은 본문을 준다.
 *
 * <p><b>어항 번호가 둘인 이유</b> — 앱이 보는 어항이 두 개다.
 *
 * <pre>
 * 홈 · 그래프 · 알림      하드웨어가 달린 어항      sensorTankId
 * 내 어항 정보 · 합사      온보딩에서 만든 어항      myTankId
 * </pre>
 *
 * <p>기존 조회 API 가 {@code /api/v1/tanks/{tankId}/livestock} 라 앱이 번호를 알아야 한다.
 * 두 값을 안 주면 <b>두 번째 실행부터 자기 어항 번호를 영영 알 수 없다</b> —
 * 앱은 {@code userId} 만 저장하기 때문이다.
 *
 * <p>앱이 {@code 1} 을 박아 두지 않게 하려는 목적도 있다. 재배포나 DB 초기화로
 * 번호가 바뀌면 앱을 다시 빌드해야 한다.
 */
public record UserSessionResponse(
        Long userId,
        Long myTankId,
        Long sensorTankId
) {
}
