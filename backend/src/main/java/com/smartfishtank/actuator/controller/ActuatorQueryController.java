package com.smartfishtank.actuator.controller;

import com.smartfishtank.actuator.dto.ActuatorStatusResponse;
import com.smartfishtank.actuator.service.ActuatorQueryService;
import com.smartfishtank.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 액추에이터 상태 조회 API.
 *
 * <p>{@code GET /api/v1/tanks/{tankId}/actuators} — 홈 화면 하단 장치 칸 전용.
 * 경로는 계약서에 이미 정의돼 있다({@code docs/api-spec/endpoint-draft.md} 15행, FE-002).
 * "device" 가 아니라 "actuator" 인 이유는 {@code device} 가 RPI5 게이트웨이를 가리키기 때문이다.
 *
 * <p><b>{@code SecurityConfig} 에 아무것도 추가하지 않는다.</b> {@code PUBLIC_PATHS} 에
 * {@code "/api/v1/tanks/**"} 가 이미 있어 이 경로는 필터를 그대로 통과한다.
 * 바꿔 말하면 <b>체인이 지켜주지 않으므로</b> 인가는 서비스에서 직접 한다.
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 {@code X-User-Id} 헤더로 식별한다.
 * {@code AlertQueryController}·{@code LivestockController} 와 같은 방식이다.
 * -58 이후 {@code SecurityContext} 에서 꺼내도록 교체할 것.
 *
 * <p>헤더는 {@code required} 기본값(필수)이다. {@code required=false} 나 {@code defaultValue} 를
 * 쓰면 헤더를 빠뜨린 요청이 <b>남의 어항 상태를 읽는다.</b> 없으면
 * {@code ServletRequestBindingException} → {@code GlobalExceptionHandler} 가 400 이다.
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/actuators")
@RequiredArgsConstructor
public class ActuatorQueryController {

    private final ActuatorQueryService actuatorQueryService;

    /**
     * 장치 상태 목록.
     *
     * <p>응답 배열은 <b>항상 고정 길이·고정 순서</b>다. 데이터가 없는 장치는 {@code UNKNOWN} 이고,
     * {@code updatedAt} 이 {@code null} 이면 아직 한 번도 상태를 받은 적이 없다는 뜻이다.
     *
     * <p>🔴 <b>{@code updatedAt} 을 화면에 반영할 것.</b> 장치 상태는 {@code retain=true} 로 오고
     * 브로커에 마지막 값이 남는다. 라즈베리파이가 죽어도 그 값은 그대로 살아 있어서
     * <b>죽은 값이 최신값처럼</b> 보인다. 시각을 함께 보지 않으면 구분할 방법이 없다.
     */
    @GetMapping
    public ApiResponse<ActuatorStatusResponse> statuses(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(actuatorQueryService.getStatuses(tankId, userId));
    }
}
