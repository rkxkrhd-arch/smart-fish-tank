package com.smartfishtank.ai.controller;

import com.smartfishtank.ai.dto.CohabitAiResponse;
import com.smartfishtank.ai.service.CohabitAiService;
import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 합사 AI 해설 API. {@code GET /api/v1/tanks/{tankId}/cohabitation/ai-summary}
 *
 * <h2>🔴 판정 API 와 다른 요청이어야 한다</h2>
 *
 * {@code /cohabitation} 에 해설을 끼워넣지 않는다. LLM 이 느릴 때 <b>배지도 점수도 안 뜬다.</b>
 * 판정은 즉시 그려지고 이 해설만 나중에 채워진다.
 *
 * <h2>왜 {@code CohabitationController} 에 메서드를 더하지 않았나</h2>
 *
 * 의존 방향 때문이다. {@code ai} 패키지가 {@code cohabitation} 을 참조한다
 * ({@code CohabitationService}·{@code CohabitationFacts}). {@code CohabitationController}
 * 가 {@code ai.service} 를 부르면 <b>두 패키지가 서로를 참조</b>하게 된다.
 * {@code GraphAiSummaryController} 가 {@code graph} 에 대해 내린 것과 같은 결정이고,
 * "별도 요청" 이라는 설계가 파일 단위로도 보인다.
 *
 * <p>경로 prefix 가 {@code CohabitationController} 와 같지만 그쪽은 {@code @GetMapping} 이
 * 빈 경로라 매핑이 겹치지 않는다.
 *
 * <h2>SecurityConfig 를 고치지 않는다</h2>
 *
 * {@code PUBLIC_PATHS} 에 {@code "/api/v1/tanks/**"} 가 <b>이미 있어</b> 필터를 그대로
 * 통과한다. 바꿔 말하면 <b>체인이 지켜주지 않으므로</b> 인가는 {@code CohabitationService}
 * 가 직접 한다.
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 {@code X-User-Id} 헤더로 식별한다.
 * 헤더는 {@code required} 기본값(필수)이다 — {@code required=false} 를 쓰면 헤더를 빠뜨린
 * 요청이 <b>남의 어항 해설을 읽는다.</b>
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/cohabitation")
@RequiredArgsConstructor
public class CohabitAiController {

    /** {@code CohabitationController} 와 같은 상한. 두 엔드포인트가 다르게 굴면 안 된다. */
    private static final int MAX_QUANTITY = 999;

    private final CohabitAiService cohabitAiService;

    /**
     * 해설 한 문단. {@code ?speciesId=36&quantity=2}
     *
     * <p>🔴 <b>이 엔드포인트는 모델을 못 불러도 200 이다.</b> 500 을 주면 해설 칸이 비고,
     * 빈 칸은 실패가 성공처럼 보인다. 실패 여부는 응답의 {@code source} 로 구분한다.
     * 400·403·404 는 그대로 나간다 — 그건 해설의 실패가 아니라 <b>요청 자체가 잘못된 것</b>이다.
     *
     * @throws BusinessException quantity 가 1 미만이거나 상한을 넘으면 INVALID_INPUT_VALUE(400)
     */
    @GetMapping("/ai-summary")
    public ApiResponse<CohabitAiResponse> aiSummary(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam Long speciesId,
            @RequestParam(required = false, defaultValue = "1") int quantity) {

        if (quantity < 1 || quantity > MAX_QUANTITY) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return ApiResponse.ok(cohabitAiService.explain(tankId, userId, speciesId, quantity));
    }
}
