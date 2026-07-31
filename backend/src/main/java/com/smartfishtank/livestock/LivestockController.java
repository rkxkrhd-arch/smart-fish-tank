package com.smartfishtank.livestock;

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
 * 사육 생물 CRUD API.
 *
 * <ul>
 *   <li>GET    /api/v1/tanks/{tankId}/livestock — 목록</li>
 *   <li>POST   /api/v1/tanks/{tankId}/livestock — 등록</li>
 *   <li>PATCH  /api/v1/tanks/{tankId}/livestock/{livestockId} — 수정</li>
 *   <li>DELETE /api/v1/tanks/{tankId}/livestock/{livestockId} — 삭제</li>
 * </ul>
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 X-User-Id 헤더로 사용자를 식별한다.
 * -58 이후에는 SecurityContext 에서 꺼내도록 교체할 것.
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/livestock")
@RequiredArgsConstructor
public class LivestockController {

    private final LivestockService livestockService;

    /** GET /api/v1/tanks/1/livestock */
    @GetMapping
    public ApiResponse<List<LivestockResponse>> list(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(livestockService.getLivestock(tankId, userId));
    }

    /** POST /api/v1/tanks/1/livestock */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)      // 생성 성공은 201
    public ApiResponse<LivestockResponse> create(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody @Valid LivestockCreateRequest request) {
        return ApiResponse.ok(livestockService.addLivestock(tankId, userId, request));
    }

    /** PATCH /api/v1/tanks/1/livestock/1 */
    @PatchMapping("/{livestockId}")
    public ApiResponse<LivestockResponse> update(
            @PathVariable Long tankId,
            @PathVariable Long livestockId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody @Valid LivestockUpdateRequest request) {
        return ApiResponse.ok(livestockService.updateLivestock(tankId, livestockId, userId, request));
    }

    /** DELETE /api/v1/tanks/1/livestock/1 */
    @DeleteMapping("/{livestockId}")
    public ApiResponse<Void> delete(
            @PathVariable Long tankId,
            @PathVariable Long livestockId,
            @RequestHeader("X-User-Id") Long userId) {
        livestockService.deleteLivestock(tankId, livestockId, userId);
        return ApiResponse.ok();
    }
}
