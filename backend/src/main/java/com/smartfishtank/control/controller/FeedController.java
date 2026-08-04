package com.smartfishtank.control.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.control.dto.FeedRequest;
import com.smartfishtank.control.dto.FeedResponse;
import com.smartfishtank.control.dto.FeedResult;
import com.smartfishtank.control.dto.FeedingSettings;
import com.smartfishtank.control.repository.FeedingSettingRepository;
import com.smartfishtank.control.service.FeederCommandService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * 수동 급여 — {@code POST /api/v1/tanks/{tankId}/feed}.
 *
 * <p>예약과 무관하게 <b>지금</b> 사료를 내보낸다. 예약 설정은
 * {@link FeedingSettingController}({@code /feeding}) 가 담당한다.
 *
 * <h2>급여량 폴백 사슬 (S15P11E205-249)</h2>
 *
 * <pre>
 * ① 요청 본문 amountG            FE 가 화면에서 입력한 값 (2026-08-04 결정)
 * ② tank_setting.feed_amount_g   저장된 급여 설정
 * ③ 서버 기본값 0.5g              feeder.default-amount-g — 임의값
 * </pre>
 *
 * <p>세 단계가 필요한 이유 — 급여기는 <b>초</b> 단위로만 받는다. 양이 없으면 명령을 만들 수 없고,
 * 0초를 보낼지 무한을 보낼지 알 수 없다. 그래서 어디서든 값을 얻어야 한다.
 *
 * <p>②를 넣은 덕에 <b>본문 없이 부르던 기존 호출이 "임의값 0.5g" 대신 사용자가 정한 값을 쓴다.</b>
 *
 * <p>⚠️ {@code X-User-Id} 헤더는 필요하다 — {@code device_command.issued_by} 가
 * {@code NOT NULL} + user FK 라 누가 눌렀는지 없이는 행을 만들 수 없다.
 * 헤더 방식은 이 저장소의 현행 규약이다({@code LivestockController} —
 * "-58 이후에는 SecurityContext 에서 꺼내도록 교체할 것").
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}")
@RequiredArgsConstructor
public class FeedController {

    private final FeederCommandService feederCommandService;
    private final FeedingSettingRepository feedingSettingRepository;

    /**
     * 지금 급여한다.
     *
     * <p><b>발행에 실패해도 200 이다.</b> 명령 기록은 정상적으로 남았기 때문이다.
     * FE 는 {@code dispatchStatus} 와 {@code rejectReason} 을 보고 화면을 정한다.
     * 여기서 4xx/5xx 를 돌려주면 "요청이 잘못됐다" 는 뜻이 되어 사용자가 재시도하고,
     * 그러면 <b>사료가 두 번 나갈 수 있다.</b>
     *
     * <p>🔴 FE 는 {@code dispatchStatus=PENDING} 을 <b>실패로 표시하면 안 된다.</b>
     * QoS 1 이라 예외가 났어도 브로커에는 도착했을 수 있다 — "모른다" 를 정직하게 표현한 값이다.
     * 실패로 보이면 사용자가 다시 눌러 사료가 두 번 나간다.
     *
     * <p>본문은 선택이다. 없으면 저장된 설정 → 서버 기본값 순으로 대체한다(클래스 javadoc).
     */
    @PostMapping("/feed")
    public ApiResponse<FeedResponse> feedNow(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody(required = false) @Valid FeedRequest request) {

        BigDecimal amountG = resolveAmountG(tankId, request);

        FeedResult result = feederCommandService.feedNow(tankId, userId, amountG);
        return ApiResponse.ok(FeedResponse.from(result));
    }

    /**
     * 요청 → 저장된 설정 순으로 급여량을 정한다.
     *
     * <p>{@code null} 을 돌려줘도 된다 — {@code FeederCommandService.feedNow} 가 서버 기본값으로 받는다.
     * 여기서 기본값까지 결정하면 그 규칙이 두 곳에 생긴다.
     */
    private BigDecimal resolveAmountG(Long tankId, FeedRequest request) {
        if (request != null && request.amountG() != null) {
            return request.amountG();
        }
        return feedingSettingRepository.find(tankId)
                .map(FeedingSettings::amountG)
                .orElse(null);
    }
}
