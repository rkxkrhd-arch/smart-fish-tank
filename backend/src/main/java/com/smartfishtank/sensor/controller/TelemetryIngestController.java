package com.smartfishtank.sensor.controller;

import com.smartfishtank.common.response.ApiResponse;
import com.smartfishtank.sensor.service.TelemetryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * telemetry 를 HTTP 로 주입한다. MQTT 를 거치지 않고 판정 → 알림 → 푸시 전 경로를 시험하기 위한 것이다.
 *
 * <h2>왜 필요한가</h2>
 *
 * 푸시를 쏘는 지점은 {@code AlertPipeline} 하나뿐이고, 거기에 값을 넣는 길은
 * MQTT {@code telemetry} 구독 하나뿐이었다. 그래서 알림 문구 하나를 확인하려면
 * 운영 브로커에 발행하는 수밖에 없었는데, 그건 실물 어항의 데이터를 오염시킨다.
 * 이 엔드포인트는 그 사이에 끼어 같은 {@link TelemetryService#handle} 을 부른다.
 *
 * <p>인증은 {@code SecurityConfig.deviceFilterChain}(@Order 1) 이 맡는다.
 * {@code /api/v1/ingest/**} 는 이미 {@code X-Device-Key} 를 요구하는 체인에 잡혀 있었다 —
 * 체인만 있고 컨트롤러가 없던 자리다. 앱용 JWT 체인(@Order 2)에는 걸리지 않으므로
 * {@code X-User-Id} 는 필요 없다.
 *
 * <p>🔴 본문을 {@code TelemetryPayload} 로 받지 않고 원문 {@code String} 으로 받는다.
 * {@code handle()} 이 자기 안에서 파싱하고 실패를 로그로 남기는데, 여기서 한 번 더 파싱하면
 * MQTT 경로와 HTTP 경로의 해석이 갈라진다. 시험 도구가 실물과 다르게 동작하면 시험이 무의미하다.
 * 파싱 실패를 {@code handle()} 이 조용히 삼키므로 이 엔드포인트는 그래도 200 을 돌려준다 —
 * 저장 여부는 응답이 아니라 {@code /sensors/latest} 로 확인해야 한다.
 *
 * <p>⚠️ 어항은 {@code TelemetryService} 안의 상수로 고정돼 있다. 경로나 본문으로 고를 수 없다.
 *
 * <p>⚠️ {@code retained=false} 로 넘긴다. {@code true} 면 판정을 건너뛰어 알림이 나가지 않는다.
 * 브로커 보관 메시지의 재생을 판정에서 빼려고 만든 분기인데, 주입은 언제나 새 값이다.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/ingest")
@RequiredArgsConstructor
public class TelemetryIngestController {

    private final TelemetryService telemetryService;

    @PostMapping(value = "/telemetry", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<Void> telemetry(@RequestBody String rawJson) {
        log.info("[ingest] telemetry 주입 {}자", rawJson.length());
        telemetryService.handle(rawJson, false);
        return ApiResponse.ok();
    }
}
