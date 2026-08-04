package com.smartfishtank.control.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.control.dto.FeedingSettingResponse;
import com.smartfishtank.control.dto.FeedingSettingUpdateRequest;
import com.smartfishtank.control.service.FeedingSettingService;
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
 * 급여 설정 — 시각 · 급여량 · 자동 급여 사용 여부.
 *
 * <h2>왜 {@code /settings} 에 끼워넣지 않았나</h2>
 *
 * <p>{@code PUT /tanks/{id}/settings} 는 <b>자동제어 전체 교체</b>이고 FE 가 이미 배선했다.
 * 거기에 급여를 필수로 더하면 <b>토글 하나를 눌러도 급여값까지 보내야 한다.</b>
 * 선택으로 더하면 전체 교체 엔드포인트에 부분 갱신이 섞여 의미가 흐려진다.
 *
 * <p>FE 가 항목별 저장 버튼을 만들어 두었으므로({@code S15P11E205-227}) 관심사별로 나누는 편이
 * 화면 구조와도 맞는다. 염도 수정 경로도 나중에 같은 패턴을 따르면 된다.
 *
 * <h2>즉시 급여는 여기 없다</h2>
 *
 * <p>{@code POST /tanks/{id}/feed}({@link FeedController})가 담당한다. 저장된 설정과 무관하게
 * 지금 사료를 내보내는 명령이고, 급여량은 <b>요청 본문으로 받는다</b> — 화면에서 입력한 값을
 * 그대로 쓰기로 했다(2026-08-04 결정).
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/feeding")
@RequiredArgsConstructor
public class FeedingSettingController {

    private final FeedingSettingService feedingSettingService;

    /**
     * 저장된 급여 설정.
     *
     * <p>설정한 적 없으면 {@code feedTime}·{@code amountG} 가 {@code null} 이고
     * {@code active}·{@code publishable} 이 {@code false} 다. <b>서버가 기본값을 지어내지 않는다.</b>
     */
    @GetMapping
    public ApiResponse<FeedingSettingResponse> get(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(feedingSettingService.get(tankId, userId));
    }

    /**
     * 급여 설정 저장. 전체 교체다 — 세 값을 모두 보내야 한다.
     *
     * <p>커밋 후 {@code config/feeder/schedules} 를 {@code retain=true} 로 재발행한다.
     * {@code active=false} 면 <b>빈 배열</b>이 나가 기기가 예약을 잊는다 — 그게 자동 급여 OFF 다.
     *
     * <p>⚠️ 응답의 {@code publishable} 이 {@code false} 면 저장은 됐지만 기기로 나갈 수 없다.
     * {@code actuator.feed_g_per_sec}(HW 실측 대기)가 없으면 발행 목록에서도 제외되는데,
     * 그건 여기서 알 수 없어 로그로만 드러난다.
     */
    @PutMapping
    public ApiResponse<FeedingSettingResponse> update(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody @Valid FeedingSettingUpdateRequest request) {
        return ApiResponse.ok(feedingSettingService.update(tankId, userId, request));
    }
}
