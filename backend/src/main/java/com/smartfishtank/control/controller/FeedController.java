package com.smartfishtank.control.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.control.dto.FeedResponse;
import com.smartfishtank.control.dto.FeedResult;
import com.smartfishtank.control.service.FeederCommandService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 수동 급여 — {@code POST /api/v1/tanks/{tankId}/feed}.
 *
 * <p><b>요청 본문이 없다.</b> FE 화면에 급여량 입력칸이 없고 "지금 급여" 버튼 하나뿐이라
 * ({@code mobile/constants/manual-control-mock.ts:14} — {@code momentary: true})
 * 보낼 값이 없다. 급여량은 서버 기본값(0.5g — <b>임의값</b>)을 쓴다.
 * 나중에 입력칸이 생기면 {@code @RequestBody(required = false)} 를 더하면 되고,
 * 기존 호출은 그대로 동작한다.
 *
 * <p>⚠️ 본문은 없지만 {@code X-User-Id} 헤더는 필요하다 —
 * {@code device_command.issued_by} 가 {@code NOT NULL} + user FK 라
 * 누가 눌렀는지 없이는 행을 만들 수 없다. 헤더 방식은 이 저장소의 현행 규약이다
 * ({@code LivestockController.java:44} — "-58 이후에는 SecurityContext 에서 꺼내도록 교체할 것").
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}")
@RequiredArgsConstructor
public class FeedController {

    private final FeederCommandService feederCommandService;

    /**
     * 지금 급여한다.
     *
     * <p><b>발행에 실패해도 200 이다.</b> 명령 기록은 정상적으로 남았기 때문이다.
     * FE 는 {@code dispatchStatus} 와 {@code rejectReason} 을 보고 화면을 정한다.
     * 여기서 4xx/5xx 를 돌려주면 "요청이 잘못됐다" 는 뜻이 되어 사용자가 재시도하고,
     * 그러면 <b>사료가 두 번 나갈 수 있다.</b>
     */
    @PostMapping("/feed")
    public ApiResponse<FeedResponse> feedNow(@PathVariable Long tankId,
                                             @RequestHeader("X-User-Id") Long userId) {
        FeedResult result = feederCommandService.feedNow(tankId, userId, null);
        return ApiResponse.ok(FeedResponse.from(result));
    }
}
