package com.smartfishtank.alert.controller;

import com.smartfishtank.alert.dto.AlertActionResponse;
import com.smartfishtank.alert.dto.AlertDetailResponse;
import com.smartfishtank.alert.dto.AlertListResponse;
import com.smartfishtank.alert.dto.UnreadCountResponse;
import com.smartfishtank.alert.service.AlertQueryService;
import com.smartfishtank.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 알림 조회·알림함 관리 API.
 *
 * <ul>
 *   <li>GET    /api/v1/tanks/{tankId}/alerts?page&amp;size&amp;type — 목록(페이지)</li>
 *   <li>GET    /api/v1/tanks/{tankId}/alerts/unread-count?type — 배지용 개수</li>
 *   <li>GET    /api/v1/alerts/{alertId} — 상세</li>
 *   <li>POST   /api/v1/alerts/{alertId}/read — 읽음</li>
 *   <li>POST   /api/v1/tanks/{tankId}/alerts/read-all?type — 전체 확인</li>
 *   <li>DELETE /api/v1/alerts/{alertId} — 개별 삭제</li>
 *   <li>DELETE /api/v1/tanks/{tankId}/alerts?type — 전체 삭제</li>
 * </ul>
 *
 * <h2>🔴 {@code type} 은 FE 필터 탭이고 <b>응답의 {@code type} 필드와 같은 어휘</b>다</h2>
 *
 * FE 가 목록에서 받은 값을 그대로 되돌려 보내는 것이 이 파라미터의 정의다. 생략하면 전체이고,
 * <b>모르는 값은 400</b> 이다 — 조용히 전체로 떨어뜨리면 오타 하나로 "수온만 지우기" 가
 * "전부 지우기" 가 된다. 해석은 {@code AlertTypeResolver.filterOf} 한 곳에서만 한다.
 *
 * <h2>삭제는 물리 삭제가 아니다</h2>
 *
 * {@code DELETE} 지만 {@code alert} 행은 남는다. <b>부른 사용자에게만</b> 숨긴다 —
 * 한 어항을 여러 사람이 보기 때문이다. 근거는 {@code V20260803_244__alert_hidden.sql} 에 있다.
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
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(alertQueryService.getAlerts(tankId, userId, type, page, size));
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
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam(required = false) String type) {
        return ApiResponse.ok(alertQueryService.getUnreadCount(tankId, userId, type));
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

    // ---------------------------------------------------------------- 알림함 관리

    /**
     * 전체 확인. <b>지금 고른 탭만</b> 읽음으로 표시한다({@code type} 생략 시 전체).
     *
     * <p>{@code POST} 다. 상태를 바꾸고 경로가 자원이 아니라 동작({@code read-all})이라
     * {@code PUT}·{@code PATCH} 둘 다 어울리지 않는다. 개별 읽음
     * ({@code POST /api/v1/alerts/{alertId}/read})과 같은 모양이기도 하다.
     *
     * <p>응답 {@code count} 는 <b>새로</b> 읽음 처리된 건수다. 두 번 눌러도 200 이고
     * 두 번째는 {@code 0} 이다.
     */
    @PostMapping("/api/v1/tanks/{tankId}/alerts/read-all")
    public ApiResponse<AlertActionResponse> readAll(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam(required = false) String type) {
        return ApiResponse.ok(alertQueryService.markAllAsRead(tankId, userId, type));
    }

    /**
     * 개별 삭제 — <b>부른 사용자의 알림함에서만</b> 사라진다. 행은 남는다.
     *
     * <p>같은 어항을 보는 다른 구성원에게는 그대로 남아 있다. 이게 이 티켓의 핵심 계약이다.
     *
     * <p>{@code type} 을 받지 않는다. 알림 하나를 지목하는 동작이라 카테고리가 낄 자리가 없다.
     *
     * <p>응답 {@code count} 는 새로 지웠으면 {@code 1}, 이미 지운 것이면 {@code 0} 이다.
     * 둘 다 200 이다 — 이미 지운 걸 또 지우는 건 오류가 아니다.
     * ⚠️ 이 값을 배지에서 그대로 빼면 안 된다. 이미 <b>읽은</b> 알림을 지워도 1 이지만
     * 안 읽은 개수는 그대로다. 자세한 것은 {@code AlertActionResponse} 에 적어 두었다.
     */
    @DeleteMapping("/api/v1/alerts/{alertId}")
    public ApiResponse<AlertActionResponse> delete(
            @PathVariable Long alertId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(alertQueryService.hideAlert(alertId, userId));
    }

    /**
     * 전체 삭제. <b>지금 고른 탭만</b> 지운다({@code type} 생략 시 전체).
     *
     * <p>🔴 탭 범위인 것이 사용자 결정이다. 화면에는 최신 20건만 떠 있고 탭 필터가 지금은
     * 클라이언트 필터라, 3건을 보고 누른 사용자에게 어항 전체 200건을 지워주면
     * 되돌릴 수 없는 데이터가 조용히 사라진다.
     *
     * <p>목록({@code GET})과 경로가 같고 메서드만 다르다. 대상 집합을 고르는 문법
     * ({@code ?type})이 완전히 같아야 하는 동작이라, 경로를 따로 파면 두 문법이 갈라진다.
     */
    @DeleteMapping("/api/v1/tanks/{tankId}/alerts")
    public ApiResponse<AlertActionResponse> deleteAll(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam(required = false) String type) {
        return ApiResponse.ok(alertQueryService.hideAllAlerts(tankId, userId, type));
    }
}
