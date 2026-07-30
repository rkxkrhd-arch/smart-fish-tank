package com.smartfishtank.notification.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.notification.dto.PushTokenRegisterRequest;
import com.smartfishtank.notification.service.PushTokenService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 푸시 토큰 등록/해제 API.
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 X-User-Id 헤더로 사용자를 식별한다.
 * LivestockController 와 같은 방식이다. -58 이후에는 SecurityContext 에서 꺼내도록 교체할 것.
 *
 * <p>헤더는 {@code required} 기본값(필수)으로 둔다. {@code required=false} 나
 * {@code defaultValue} 를 쓰면 헤더를 빠뜨린 요청이 <b>남의 계정에 토큰을 심는다.</b>
 * 헤더가 없으면 ServletRequestBindingException → GlobalExceptionHandler 가 400 으로 답한다.
 *
 * <p>어항 소유권 검사는 없다. push_token 은 tank 가 아니라 user 에 매인 자원이고,
 * 삭제는 {@code deleteByFcmTokenAndUserId} 로 이미 호출자 범위에 갇혀 있다.
 */
@RestController
@RequestMapping("/api/v1/push-tokens")
public class PushTokenController {

    private final PushTokenService service;

    public PushTokenController(PushTokenService service) {
        this.service = service;
    }

    /** POST /api/v1/push-tokens */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Void> register(
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody @Valid PushTokenRegisterRequest request) {
        service.register(userId, request.token(), request.platform());
        return ApiResponse.ok();
    }

    /** DELETE /api/v1/push-tokens/{token} — 로그아웃 등. 없는 토큰이어도 204(멱등). */
    @DeleteMapping("/{token}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unregister(
            @PathVariable String token,
            @RequestHeader("X-User-Id") Long userId) {
        service.unregister(userId, token);
    }
}
