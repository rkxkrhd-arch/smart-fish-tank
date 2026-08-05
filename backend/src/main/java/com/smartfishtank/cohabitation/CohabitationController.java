package com.smartfishtank.cohabitation;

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
 * 합사 판정 API.
 *
 * <ul>
 *   <li>GET /api/v1/tanks/{tankId}/cohabitation?speciesId=36&amp;quantity=2</li>
 * </ul>
 *
 * <p>앱은 {@code /tanks/{tankId}/cohabitation} 으로 알고 있다
 * (mobile/app/cohabit.tsx 78행 TODO). <b>우리 prefix 는 /api/v1 이 붙는다</b> —
 * FE 에 알려야 한다.
 *
 * <h2>한 번에 한 종만 판정한다</h2>
 *
 * 앱이 여러 종을 고를 수 있지만 <b>종마다 따로 부르는 구조</b>다.
 * {@code cohabit.tsx} 가 {@code selectedSpecies.map(...)} 으로 종별 결과를 목록으로
 * 만들고, 주석에 이유가 적혀 있다 — "종마다 판정이 따로 나온다.
 * 어떤 종이 걸리는지 알아야 넣을지 말지 정할 수 있다."
 *
 * <p><b>임시:</b> 사용자 인증(-58) 구현 전까지 X-User-Id 헤더로 사용자를 식별한다.
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/cohabitation")
@RequiredArgsConstructor
public class CohabitationController {

    /** 한 종을 이 이상 넣겠다는 요청은 입력 실수로 본다. 어항 하나에 현실적인 상한이다. */
    private static final int MAX_QUANTITY = 999;

    private final CohabitationService cohabitationService;

    /**
     * GET /api/v1/tanks/1/cohabitation?speciesId=36&amp;quantity=2
     *
     * @param quantity 넣으려는 마리 수. 앱이 종별로 갖고 있는 값이다
     *                 ({@code cohabit.tsx} 의 {@code counts}). 생략하면 1.
     *                 <b>마리 수가 있어야 {@code max_per_tank} 규칙이 온전히 돈다</b> —
     *                 빈 어항에 "1마리만 권장" 종을 3마리 넣겠다는 경우를 잡으려면 필요하다.
     * @throws BusinessException quantity 가 1 미만이거나 상한을 넘으면 INVALID_INPUT_VALUE(400)
     */
    @GetMapping
    public ApiResponse<CohabitationResult> judge(
            @PathVariable Long tankId,
            @RequestParam Long speciesId,
            @RequestParam(required = false, defaultValue = "1") int quantity,
            @RequestHeader("X-User-Id") Long userId) {
        if (quantity < 1 || quantity > MAX_QUANTITY) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return ApiResponse.ok(cohabitationService.judge(tankId, userId, speciesId, quantity));
    }
}
