package com.smartfishtank.tank;

import com.smartfishtank.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 어항 API.
 *
 * <ul>
 *   <li>GET  /api/v1/tanks — 내 어항 목록</li>
 *   <li>GET  /api/v1/tanks/{tankId} — 어항 1건</li>
 *   <li>POST /api/v1/tanks — 등록</li>
 *   <li>PATCH /api/v1/tanks/{tankId} — 수정 (보낸 항목만)</li>
 *   <li>DELETE /api/v1/tanks/{tankId} — 삭제 (연결 데이터 없을 때만)</li>
 * </ul>
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 X-User-Id 헤더로 사용자를 식별한다.
 * LivestockController · PushTokenController 와 같은 방식이며, -192 에서 셋을
 * 한 번에 SecurityContext 방식으로 교체한다.
 */
@RestController
@RequestMapping("/api/v1/tanks")
@RequiredArgsConstructor
public class TankController {

    private final TankService tankService;

    /** GET /api/v1/tanks */
    @GetMapping
    public ApiResponse<List<TankResponse>> list(
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(tankService.getMyTanks(userId));
    }

    /** GET /api/v1/tanks/1 */
    @GetMapping("/{tankId}")
    public ApiResponse<TankResponse> get(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(tankService.getTank(tankId, userId));
    }

    /** POST /api/v1/tanks */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)      // 생성 성공은 201
    public ApiResponse<TankResponse> create(
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody @Valid TankCreateRequest request) {
        return ApiResponse.ok(tankService.create(userId, request));
    }

    /** PATCH /api/v1/tanks/1 */
    @PatchMapping("/{tankId}")
    public ApiResponse<TankResponse> update(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody @Valid TankUpdateRequest request) {
        return ApiResponse.ok(tankService.update(tankId, userId, request));
    }

    /** DELETE /api/v1/tanks/1 */
    @DeleteMapping("/{tankId}")
    public ApiResponse<Void> delete(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        tankService.delete(tankId, userId);
        return ApiResponse.ok();
    }
}
