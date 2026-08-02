package com.smartfishtank.alert.controller;

import com.smartfishtank.alert.dto.ThresholdResponse;
import com.smartfishtank.alert.service.ThresholdQueryService;
import com.smartfishtank.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 임계값 조회 API.
 *
 * <p>FE 가 하드코딩한 숫자 대신 <b>서버가 실제로 판정에 쓰는 기준</b>을 내려준다.
 * 그러지 않으면 어종이 바뀔 때 앱 화면과 알림이 갈라진다 — 발표 중에 앱은 초록불인데
 * 알림은 빨간불이 뜨는 상황이 바로 그것이다.
 *
 * <p>경로가 {@code /api/v1/tanks/**} 아래라 {@code SecurityConfig.PUBLIC_PATHS} 에
 * 이미 걸려 있다. 별도 등록이 필요 없다(알림 상세·읽음과 다른 점이다).
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/thresholds")
@RequiredArgsConstructor
public class ThresholdQueryController {

    private final ThresholdQueryService thresholdQueryService;

    /**
     * 어항의 센서별 판정 기준.
     *
     * <p>어종이 없으면 <b>수온·pH 가 빠지고 암모니아만 남는다.</b> 오류가 아니라
     * "그 센서는 판정하지 않는다" 는 정상 상태다 — 온보딩으로 만든 어항은 어종이 0행일 수 있다.
     * 암모니아가 남는 이유는 그 기준이 도감이 아니라 <b>고정값</b>이라서다(어종과 무관하다).
     */
    @GetMapping
    public ApiResponse<ThresholdResponse> thresholds(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(thresholdQueryService.getThresholds(tankId, userId));
    }
}
