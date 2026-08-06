package com.smartfishtank.control.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.control.dto.FeedCommandStatusResponse;
import com.smartfishtank.control.dto.FeedResponse;
import com.smartfishtank.control.dto.FeedResult;
import com.smartfishtank.control.service.FeederCommandService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 수동 급여 — {@code POST /api/v1/tanks/{tankId}/feed}.
 *
 * <p>예약과 무관하게 <b>지금</b> 사료를 내보낸다. 예약 설정은
 * {@link FeedingSettingController}({@code /feeding}) 가 담당한다.
 *
 * <h2>🔴 요청 본문이 없어졌다 (S15P11E205-257)</h2>
 *
 * <p>이전에는 {@code {"amountG":0.5}} 를 받아 폴백 사슬(본문 → 저장된 설정 → 서버 기본값 0.5g)로
 * 급여량을 정하고 초로 환산해 발행했다. 계약서({@code FEEDER_MQTT_CONTRACT.md} 3장)가
 * 그 구조를 없앴다 — <b>명령 페이로드에 급여량이 없고</b> 기기가
 * {@code config/feeder/schedules} 로 저장해 둔 {@code targetPellets} 로 급여한다.
 *
 * <p>그래서 급여량의 원천은 <b>{@code tank_setting.feed_amount_g} 하나</b>다.
 * 본문을 계속 받으면 <b>화면이 보낸 값이 반영되지 않는데 반영된 것처럼 보인다</b> —
 * 조용히 무시되는 파라미터는 폴백보다 나쁘다. 그래서 받지 않는다.
 *
 * <p>급여량을 바꾸려면 {@code PUT /feeding} 으로 저장해야 한다. 그 저장이
 * {@code config/feeder/schedules} 재발행을 유발하고, 그때 기기의 값이 갱신된다.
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
     */
    @PostMapping("/feed")
    public ApiResponse<FeedResponse> feedNow(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {

        FeedResult result = feederCommandService.feedNow(tankId, userId);
        return ApiResponse.ok(FeedResponse.from(result));
    }

    /**
     * 급여 명령 1건의 현재 상태 — {@code GET /feed/commands/{commandId}}
     * ({@code S15P11E205-271}). <b>급여 버튼을 누른 모달이 이걸 폴링한다.</b>
     *
     * <h4>왜 폴링인가</h4>
     *
     * <p>실행 결과는 기기가 <b>몇 초 뒤</b> {@code commands/result} 로 알려 준다. 그때까지
     * {@code POST /feed} 를 붙잡아 두면(롱폴링) 기기가 꺼져 있을 때 요청이 통째로 매달리고,
     * 그 커넥션이 급여 횟수만큼 쌓인다. 앱이 1초마다 물어보는 쪽이 실패를 다루기 쉽다 —
     * <b>언제 포기할지를 앱이 정할 수 있다.</b>
     *
     * <p>푸시로 알려 주는 방법도 있지만 수동 급여는 <b>일부러 푸시를 끈다</b>
     * ({@code FeederInboundService}) — 방금 자기가 누른 것을 배너로 또 알릴 이유가 없다.
     *
     * <p>🔴 {@code executionResult} 가 {@code null} 인 것은 <b>실패가 아니라 "아직"</b> 이다.
     * 기기가 꺼져 있으면 영영 채워지지 않는다 — 서버는 없는 사실을 지어내지 않고,
     * 기다림의 한계는 앱의 폴링 타임아웃이 정한다.
     *
     * <p>⚠️ 발행 전에 거부된 명령({@code rejectReason} 이 있는 경우)은 기기까지 가지도
     * 않았으므로 결과가 <b>영원히 오지 않는다.</b> 앱은 그걸 {@code POST} 응답에서 이미
     * 알기 때문에 폴링을 시작하지 않는다.
     *
     * <p>⚠️ <b>{@code X-User-Id} 를 받지 않는다.</b> 위 {@code POST} 와 다른 점이다 —
     * 그쪽은 {@code device_command.issued_by} 를 채워야 해서 필요하지만, 조회는 넣을 곳이
     * 없다. 어항을 함께 쓰는 사람이 누른 급여의 결과도 볼 수 있어야 하므로 대조 기준은
     * {@code tankId} 다({@code FeederCommandService.findCommandStatus}).
     * 앱은 어차피 모든 요청에 이 헤더를 실어 보내고, 여기서는 무시된다.
     */
    @GetMapping("/feed/commands/{commandId}")
    public ApiResponse<FeedCommandStatusResponse> findCommandStatus(
            @PathVariable Long tankId,
            @PathVariable Long commandId) {

        return ApiResponse.ok(feederCommandService.findCommandStatus(tankId, commandId));
    }
}
