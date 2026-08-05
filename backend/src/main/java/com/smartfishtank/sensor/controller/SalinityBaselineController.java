package com.smartfishtank.sensor.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.sensor.dto.SalinityBaselineResponse;
import com.smartfishtank.sensor.dto.SalinityBaselineUpdateRequest;
import com.smartfishtank.sensor.service.SalinityBaselineService;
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
 * 기준 염도 API — {@code /api/v1/tanks/{tankId}/salinity} ({@code S15P11E205-252}).
 *
 * <pre>
 * GET  → {"sg":1.023,"ppt":30.5600,"baselineAt":"2026-08-04T05:40:00"}
 *        설정된 적 없으면 세 값이 모두 null 이다 (404 가 아니다)
 * PUT  {"sg":1.026}  → 같은 모양으로 저장된 값을 돌려준다
 * </pre>
 *
 * <h2>🔴 {@code tankId} 는 센서 어항이다</h2>
 *
 * FE 는 {@code POST /api/v1/users} 응답의 {@code sensorTankId} 를 넘긴다.
 * 개인 어항({@code myTankId})을 넘기면 <b>200 으로 저장되고 염분 추정에는 반영되지 않는다</b> —
 * 근거는 {@link com.smartfishtank.sensor.service.SalinityBaselineService} 주석에 있다.
 *
 * <h2>왜 {@code /settings} 에 넣지 않았나</h2>
 *
 * {@code PUT /tanks/{id}/settings} 는 <b>자동제어 세 축의 전체 교체</b>이고
 * 그 요청 record 가 {@code control/config} MQTT payload 의 원본이다. 염도를 그 안에 넣으면
 * 펌웨어가 모르는 키를 받아 <b>메시지 전체를 거부</b>한다(정확히 네 키만 받는다).
 * 축이 다르고 보내는 곳이 달라서 엔드포인트를 나눈다 — 급여({@code /feeding})와 같은 이유다.
 *
 * <p>단위 키를 {@code salinity} 가 아니라 {@code sg}·{@code ppt} 로 나눈 근거는
 * {@link SalinityBaselineResponse} 주석에 있다 — 이 프로젝트에서 염도 단위가 세 갈래다.
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/salinity")
@RequiredArgsConstructor
public class SalinityBaselineController {

    private final SalinityBaselineService salinityBaselineService;

    @GetMapping
    public ApiResponse<SalinityBaselineResponse> get(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(salinityBaselineService.get(tankId, userId));
    }

    @PutMapping
    public ApiResponse<SalinityBaselineResponse> update(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody @Valid SalinityBaselineUpdateRequest request) {
        return ApiResponse.ok(salinityBaselineService.update(tankId, userId, request));
    }
}
