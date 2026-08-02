package com.smartfishtank.alert.controller;

import com.smartfishtank.alert.dto.AlertDetailResponse;
import com.smartfishtank.alert.dto.AlertListResponse;
import com.smartfishtank.alert.dto.UnreadCountResponse;
import com.smartfishtank.alert.service.AlertQueryService;
import com.smartfishtank.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 알림 조회 API.
 *
 * <ul>
 *   <li>GET  /api/v1/tanks/{tankId}/alerts — 목록(페이지)</li>
 *   <li>GET  /api/v1/tanks/{tankId}/alerts/unread-count — 배지용 개수</li>
 *   <li>GET  /api/v1/alerts/{alertId} — 상세</li>
 *   <li>POST /api/v1/alerts/{alertId}/read — 읽음</li>
 * </ul>
 *
 * <h2>🔴 경로가 두 갈래인 만큼 {@code SecurityConfig} 도 두 줄이다</h2>
 *
 * 목록·개수는 {@code "/api/v1/tanks/**"} 로 통과하지만 상세와 읽음은 그 아래가 아니다.
 * {@code PUBLIC_PATHS} 에 {@code "/api/v1/alerts"} 와 {@code "/api/v1/alerts/**"} 를
 * <b>둘 다</b> 넣어야 한다 — 와일드카드는 자기 자신을 매칭하지 않는다.
 * 빠지면 {@code anyRequest().authenticated()} 에 걸려 <b>이 클래스가 아예 호출되지 않는다.</b>
 * 로그도 남지 않아 원인을 찾기 어렵다.
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 {@code X-User-Id} 헤더로 식별한다.
 * {@code LivestockController}·{@code PushTokenController} 와 같은 방식이다.
 * -58 이후에는 {@code SecurityContext} 에서 꺼내도록 교체할 것.
 *
 * <p>헤더는 {@code required} 기본값(필수)이다. {@code required=false} 나 {@code defaultValue} 를
 * 쓰면 헤더를 빠뜨린 요청이 <b>남의 알림을 읽거나 남의 이름으로 읽음 처리를 한다.</b>
 * 없으면 {@code ServletRequestBindingException} → {@code GlobalExceptionHandler} 가 400 이다.
 */
@RestController
@RequiredArgsConstructor
public class AlertQueryController {

    private final AlertQueryService alertQueryService;

    /**
     * 알림 목록. {@code ?page=0&size=20}
     *
     * <p>{@code page} 는 <b>0-based</b> 다. 응답에 적용된 {@code page}·{@code size} 를 되돌려 싣는다 —
     * FE 가 1 을 보내고 두 번째 페이지를 받는 상황을 알아챌 수 있는 유일한 방법이다.
     * 범위를 벗어난 값은 400 이 아니라 보정한다(알림 화면은 안 보이는 것이 가장 나쁘다).
     */
    @GetMapping("/api/v1/tanks/{tankId}/alerts")
    public ApiResponse<AlertListResponse> list(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(alertQueryService.getAlerts(tankId, userId, page, size));
    }

    /**
     * 안 읽은 개수. 홈 화면 종 아이콘 배지 전용이다.
     *
     * <p>홈은 목록을 부르지 않는다. 그래서 응답이 숫자 하나뿐이다 —
     * 이 경로는 주기적으로 불릴 수 있어 가벼워야 한다.
     */
    @GetMapping("/api/v1/tanks/{tankId}/alerts/unread-count")
    public ApiResponse<UnreadCountResponse> unreadCount(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(alertQueryService.getUnreadCount(tankId, userId));
    }

    /** 알림 상세. 응답은 목록 항목의 상위 집합이라 FE 가 렌더링 코드를 재사용할 수 있다. */
    @GetMapping("/api/v1/alerts/{alertId}")
    public ApiResponse<AlertDetailResponse> detail(
            @PathVariable Long alertId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(alertQueryService.getAlert(alertId, userId));
    }

    /**
     * 읽음 처리. <b>멱등이다</b> — 두 번 불러도 200 이고 처음 읽은 시각이 보존된다.
     *
     * <p>상세 조회(GET)에서 자동으로 읽음 처리하지 않는다. GET 이 상태를 바꾸면
     * 프리페치나 재시도만으로 배지가 사라진다. 읽음은 이 명시적 호출만이다.
     */
    @PostMapping("/api/v1/alerts/{alertId}/read")
    public ApiResponse<Void> markAsRead(
            @PathVariable Long alertId,
            @RequestHeader("X-User-Id") Long userId) {
        alertQueryService.markAsRead(alertId, userId);
        return ApiResponse.ok();
    }
}
