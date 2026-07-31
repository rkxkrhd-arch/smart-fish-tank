package com.smartfishtank.sensor.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.sensor.dto.Period;
import com.smartfishtank.sensor.dto.SensorHistoryResponse;
import com.smartfishtank.sensor.dto.SensorLatestResponse;
import com.smartfishtank.sensor.entity.SensorType;
import com.smartfishtank.sensor.service.SensorQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 센서 조회 API.
 *
 * <p>FE 가 MQTT 를 직접 구독하는 대신 이 경로를 쓰게 하는 것이 목적이다 —
 * 공유 브로커 계정을 노출하지 않고, 판정 결과({@code stale} 등)를 같이 내려보낼 수 있다.
 *
 * <p>SSE({@code /stream}, S15P11E205-92)는 이 MR 범위가 아니다. 5초 주기 데이터에 5초 폴링이면
 * 체감 차이가 없고, emitter 생명주기·스레드 관리 부담이 크다는 판단이다.
 * nginx 에 {@code proxy_buffering off}·{@code proxy_read_timeout 3600s} 가 이미 있어
 * 나중에 붙일 때 인프라 걸림돌은 없다.
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/sensors")
@RequiredArgsConstructor
public class SensorQueryController {

    private final SensorQueryService sensorQueryService;

    /** 센서별 최신 1건씩. 응답의 {@code stale}·{@code ageSeconds} 를 반드시 화면에 반영할 것. */
    @GetMapping("/latest")
    public ApiResponse<SensorLatestResponse> latest(@PathVariable Long tankId) {
        return ApiResponse.ok(sensorQueryService.getLatest(tankId));
    }

    /**
     * 시계열 이력. {@code ?sensorType=TEMPERATURE&period=24h}
     *
     * <p>{@code period} 를 생략하면 {@code 24h} 다. 잘못된 값은 400 이다 —
     * 조용히 기본값으로 떨어뜨리면 오타 난 요청이 "왜 그래프가 다르지" 로 돌아온다.
     */
    @GetMapping("/history")
    public ApiResponse<SensorHistoryResponse> history(
            @PathVariable Long tankId,
            @RequestParam SensorType sensorType,
            @RequestParam(required = false) String period) {
        return ApiResponse.ok(
                sensorQueryService.getHistory(tankId, sensorType, Period.from(period)));
    }
}
