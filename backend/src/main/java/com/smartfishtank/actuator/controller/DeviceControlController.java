package com.smartfishtank.actuator.controller;

import com.smartfishtank.actuator.dto.DeviceControlResponse;
import com.smartfishtank.actuator.dto.DeviceControlUpdateRequest;
import com.smartfishtank.actuator.service.DeviceControlService;
import com.smartfishtank.common.response.ApiResponse;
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
 * 장치 제어 화면 — <b>자동제어 토글 + 실제 전원 상태를 한 번에</b>.
 *
 * <p>모바일 "수동 제어" 화면이 쓰는 엔드포인트다. 기존 두 API 를 대체하지 않고 합성한다.
 *
 * <pre>
 * GET/PUT /tanks/{id}/settings    센서 축 어휘 (temperature·phAmmonia·waterLevel)
 * GET     /tanks/{id}/actuators   장치 5칸의 전원만
 * GET/PUT /tanks/{id}/devices     ← 이 컨트롤러. 장치 어휘 + 전원 + 갱신시각
 * </pre>
 *
 * <p>FE 가 앞의 둘을 각각 부르고 짝지으면 <b>센서 축 → 장치 매핑이 화면에 생긴다.</b>
 * 그 매핑은 펌웨어 사실({@code auto_control.py:71-74})이므로 백엔드가 소유해야 한다.
 *
 * <h2>🔴 응답의 두 값은 다른 것이다</h2>
 *
 * <pre>
 * autoEnabled  "조건이 되면 켜라" 는 규칙이 켜져 있나   ← 사용자가 정한다
 * power        지금 실제로 전기가 나가고 있나            ← 온도·pH 가 정한다
 * </pre>
 *
 * <p>{@code autoEnabled=true} · {@code power=OFF} 는 <b>정상</b>이다 — 냉각팬은
 * 수온이 26.2 ℃(펌웨어 상수)를 넘어야 돈다. 이 둘을 한 스위치로 합치면
 * "켰는데 왜 안 돌아?" 가 나온다.
 *
 * <h2>🔴 {@code updatedAt} 을 반드시 화면에 반영할 것</h2>
 *
 * <p>장치 상태는 {@code retain=true} 로 오고 브로커에 마지막 값이 남는다.
 * 라즈베리파이가 죽어도 그 값은 그대로 살아 있어서 <b>죽은 값이 최신값처럼</b> 보인다.
 * 시각을 함께 보지 않으면 구분할 방법이 없다.
 *
 * <h2>화면에 없는 장치</h2>
 *
 * <p>{@code HEATER} — 하드웨어에 히터가 없다({@code device_controller.py:23}).
 * {@code FEEDER} — 자동제어 축이 아니라 예약이다. {@code /tanks/{id}/feeding} 이 담당한다.
 */
@RestController
@RequestMapping("/api/v1/tanks/{tankId}/devices")
@RequiredArgsConstructor
public class DeviceControlController {

    private final DeviceControlService deviceControlService;

    /** 장치 3칸. 항상 고정 길이·고정 순서(냉각팬 · 에어펌프 · 물펌프)다. */
    @GetMapping
    public ApiResponse<DeviceControlResponse> get(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(deviceControlService.get(tankId, userId));
    }

    /**
     * 토글 저장. 전체 교체다 — 세 값을 모두 보내야 한다.
     *
     * <p>저장 후 {@code control/config} 를 {@code retain=true} 로 발행한다
     * (플래그 {@code mqtt.control-config.enabled} 가 켜져 있을 때).
     *
     * <p>⚠️ 응답의 {@code power} 는 <b>아직 안 바뀐다.</b> 실제 전원은 기기가
     * {@code device/*} 로 알려 줄 때까지 이전 값이다. 화면이 즉시 반영을 원하면
     * {@code autoEnabled} 만 낙관적으로 갱신하고 {@code power} 는 다음 조회를 기다려야 한다.
     */
    @PutMapping
    public ApiResponse<DeviceControlResponse> update(
            @PathVariable Long tankId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody @Valid DeviceControlUpdateRequest request) {
        return ApiResponse.ok(deviceControlService.update(tankId, userId, request));
    }
}
