package com.smartfishtank.ai.dto;

/**
 * {@code smartfishtank/e205/ai} 페이로드 (Jetson → BE, 5초 주기).
 *
 * <pre>
 * {"tankId":1,"detectedAt":"2026-07-30T04:51:54.584Z","activityLevel":0,
 *  "abnormalBehavior":false,"model":"yolo26n-clownfish-v2",
 *  "correlationId":"e92a6a5f-320e-4527-acf0-328c8b97961e"}
 * </pre>
 *
 * <p><b>{@code abnormalBehavior} 가 여기 없는 것은 실수가 아니다.</b> AI 는 실제로 발행하고 있지만
 * 백엔드는 무시하기로 했다(2026-07-30 사용자 결정, {@code S15P11E205-107}).
 * {@code vision_result.abnormal_behavior}·{@code behavior_note} 는 V20260730_1 에서 DROP 했고
 * {@code alert.alert_type} 의 {@code BEHAVIOR} 도 제거했다. <b>다시 추가하지 마라</b> —
 * 담을 컬럼이 없어서 필드만 늘고 저장되지 않는다.
 *
 * <p>필드를 빼도 파싱이 통과하는 것은 Spring Boot 가 자동 구성하는 {@code ObjectMapper} 에
 * {@code FAIL_ON_UNKNOWN_PROPERTIES=false} 가 걸려 있기 때문이다({@code TelemetryPayload} 도 같은 가정에
 * 의존한다). 🚫 <b>여기서 {@code new ObjectMapper()} 를 직접 만들어 쓰면 안 된다</b> —
 * 순정 Jackson 기본값은 그 반대라 {@code abnormalBehavior} 하나 때문에 메시지 전체가 유실된다.
 * 이 가정은 {@code JetsonPayloadParsingTest} 가 고정한다.
 *
 * <p><b>모든 필드가 래퍼 타입이다.</b> {@code int} 를 쓰면 {@code activityLevel} 이 빠졌을 때 {@code 0} 이
 * 채워져 <b>"활동량 0"</b> 이라는 가짜 측정값이 된다 — 지금 실제 값이 계속 {@code 0} 이라 더더욱
 * 구분이 안 된다. 없는 것과 0 은 다르다.
 *
 * <p>{@code detectedAt} 은 {@code String} 으로 받는다. {@code Z} 오프셋이 붙어 있어
 * {@code LocalDateTime} 으로 직접 바인딩하면 파싱이 깨진다. 변환은 {@code VisionMapper} 가 한다.
 *
 * @param tankId        어항 식별자. telemetry 와 달리 <b>페이로드에 들어 있다</b> — 상수로 덮어쓰지 말 것
 * @param detectedAt    ISO-8601 UTC({@code ...Z}). <b>Pico 와 달리 시계가 정확해 보정이 필요 없다</b>
 * @param activityLevel 활동량 지표. 실측상 계속 {@code 0} 이다
 * @param model         추론 모델명. {@code model VARCHAR(50)} 이라 넘치면 매퍼가 잘라낸다
 * @param correlationId 저장하지 않는다. <b>로그 추적용으로만</b> 받는다 — 무엇을 상관시키는 ID 인지
 *                      AI 팀 답을 받기 전에는 컬럼을 만들지 않기로 했다(2026-07-30 사용자 결정).
 *                      답이 오면 그때 {@code correlation_id VARCHAR(36)} 을 추가한다
 */
public record AiVisionPayload(
        Long tankId,
        String detectedAt,
        Integer activityLevel,
        String model,
        String correlationId
) {
}
