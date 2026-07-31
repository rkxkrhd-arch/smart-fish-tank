package com.smartfishtank.ai.dto;

/**
 * {@code smartfishtank/e205/heartbeat} 페이로드 (Jetson → BE, 30초 주기).
 *
 * <pre>
 * {"tankId":1,"deviceType":"JETSON","sentAt":"2026-07-30T04:51:54.309Z"}
 * </pre>
 *
 * <p>저장 대상은 {@code device.last_seen_at} 한 컬럼뿐이다. 이력 테이블을 만들지 않는다 —
 * 30초 주기면 하루 2,880행이고, "마지막으로 살아 있던 시각" 외에는 쓸 데가 없다.
 *
 * <p>{@code deviceType} 을 <b>enum 이 아니라 {@code String} 으로 받는다.</b> enum 으로 직접 바인딩하면
 * 계약에 없는 값이 왔을 때 Jackson 이 예외를 던져 <b>메시지 전체가 유실</b>되고, 그 예외가 MQTT
 * 콜백 밖으로 새면 Paho 가 연결을 끊는다({@code TelemetryPayload.ammonia} 와 같은 이유).
 * 문자열로 받으면 모르는 값은 {@code UPDATE} 가 0행 매칭으로 끝나 조용히 지나간다.
 *
 * <p>DB 의 {@code device.device_type} 은 {@code ENUM('RPI5','JETSON')} 이고 페이로드 값과 문자열이
 * 그대로 일치한다 — 매핑 테이블이 필요 없다. 다만 <b>대소문자까지 정확해야 한다</b>
 * ({@code 'jetson'} 은 매칭되지 않는다).
 *
 * @param tankId     어항 식별자
 * @param deviceType {@code 'RPI5'} 또는 {@code 'JETSON'}. DB ENUM 값과 대소문자까지 같아야 한다
 * @param sentAt     ISO-8601 UTC({@code ...Z}). 정확한 값이라 보정하지 않는다
 */
public record HeartbeatPayload(
        Long tankId,
        String deviceType,
        String sentAt
) {
}
