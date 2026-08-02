package com.smartfishtank.notification.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.notification.dto.NotificationSettingResponse;
import com.smartfishtank.notification.dto.NotificationSettingUpdateRequest;
import com.smartfishtank.notification.service.NotificationSettingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 알림 설정 화면({@code app/notification-settings.tsx})이 쓰는 두 동작.
 *
 * <pre>
 * GET  /api/v1/users/{userId}/notification-settings   화면을 열 때
 * PUT  /api/v1/users/{userId}/notification-settings   토글을 바꿀 때 (전체 교체)
 * </pre>
 *
 * <p><b>경로가 사용자 하위인 것이 이 티켓의 요점이다.</b> 어항 하위가 아니다 —
 * "알림이 시끄러워서 껐다" 는 개인 취향이지 어항의 속성이 아니라서 사용자 단위로 정했다.
 *
 * <p>{@code SecurityConfig.PUBLIC_PATHS} 에 {@code "/api/v1/users/**"} 가 이미 있어
 * 따로 등록하지 않아도 된다. 등록이 빠지면 {@code anyRequest().authenticated()} 에 걸려
 * <b>컨트롤러가 아예 호출되지 않고 로그도 남지 않는다</b> — 확인하고 넘어간 사항이다.
 *
 * <p>숫자가 아닌 {@code userId}({@code /users/abc/notification-settings})는 404 가 아니라
 * <b>400</b> 이 나간다. {@code GlobalExceptionHandler} 가 타입 불일치를 입력값 오류로 처리한다.
 */
@RestController
@RequestMapping("/api/v1/users/{userId}/notification-settings")
@RequiredArgsConstructor
public class NotificationSettingController {

    private final NotificationSettingService notificationSettingService;

    /** 현재 설정. 아직 저장한 적이 없으면 전부 켜진 값이 온다. */
    @GetMapping
    public ApiResponse<NotificationSettingResponse> find(@PathVariable Long userId) {
        return ApiResponse.ok(notificationSettingService.find(userId));
    }

    /**
     * 설정 저장. 일곱 개를 전부 보내야 한다 — 하나라도 빠지면 400 이다.
     *
     * <p>부분 갱신을 허용하지 않는 이유는 {@link NotificationSettingUpdateRequest} 참고.
     */
    @PutMapping
    public ApiResponse<NotificationSettingResponse> update(
            @PathVariable Long userId,
            @RequestBody @Valid NotificationSettingUpdateRequest request) {
        return ApiResponse.ok(notificationSettingService.update(userId, request));
    }
}
