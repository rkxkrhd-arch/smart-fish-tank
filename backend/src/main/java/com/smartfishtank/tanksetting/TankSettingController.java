package com.smartfishtank.tanksetting;

import com.smartfishtank.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 어항 설정 API.
 *
 * <ul>
 *   <li>GET /api/v1/tanks/{tankId}/settings — 조회</li>
 *   <li>PUT /api/v1/tanks/{tankId}/settings — 변경</li>
 * </ul>
 *
 * <p>이번 범위는 <b>DB 저장·조회까지</b>다. 저장만으로는 하드웨어에 전달되지 않는다 —
 * 이유는 {@link TankSettingPublisher} 에 전부 적어 두었다.
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 X-User-Id 헤더로 사용자를 식별한다.
 * LivestockController 와 같은 방식이다. -58 이후에는 SecurityContext 에서 꺼내도록 교체할 것.
 *
 * <p>헤더는 {@code required} 기본값(필수)으로 둔다. {@code required=false} 나
 * {@code defaultValue} 를 쓰면 헤더를 빠뜨린 요청이 <b>남의 어항 설정을 바꾼다.</b>
 * 헤더가 없으면 ServletRequestBindingException → GlobalExceptionHandler 가 400 으로 답한다.
 *
 * <p><b>⚠️ 기록</b> — SecurityConfig 의 {@code PUBLIC_PATHS} 에 {@code /api/v1/tanks/**} 가
 * 열려 있어(-58 전까지의 임시 상태) 지금은 X-User-Id 값만 바꾸면 남의 어항을 조작할 수 있다.
 * 프로젝트 전역 상태라 이 MR 에서 고치지 않지만, 기존 공개 API 대부분이 읽기인 데 비해
 * <b>이건 하드웨어 동작을 바꾸는 쓰기</b>다. -58 우선순위 근거로 쓸 것.
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/settings")
@RequiredArgsConstructor
public class TankSettingController {

    private final TankSettingService tankSettingService;

    /**
     * GET /api/v1/tanks/1/settings
     *
     * <p>설정한 적이 없는 어항도 200 이고 자동제어가 전부 {@code false} 로 나온다.
     */
    @GetMapping
    public ApiResponse<TankSettingResponse> get(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(tankSettingService.getSettings(tankId, userId));
    }

    /**
     * PUT /api/v1/tanks/1/settings
     *
     * <p>전체 교체다 — {@code autoControl} 의 네 키가 모두 있어야 한다. 하나라도 빠지면 400.
     * 부분 갱신을 허용하면 {@code false} 와 "안 보냄" 이 구분되지 않아, FE 버그로 키가 빠진
     * 요청이 켜 둔 자동제어를 조용히 끈다({@link AutoControlSettings} javadoc 참조).
     */
    @PutMapping
    public ApiResponse<TankSettingResponse> update(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody @Valid TankSettingUpdateRequest request) {
        return ApiResponse.ok(tankSettingService.updateSettings(tankId, userId, request));
    }
}
