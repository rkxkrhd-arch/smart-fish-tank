package com.smartfishtank.ai.dto;

/**
 * {@code smartfishtank/e205/ai} 페이로드 (Jetson → BE, 5초 주기).
 *
 * <pre>
 * {"tankId":1,"detectedAt":"2026-07-27T06:30:00.000Z","activityLevel":42,
 *  "abnormalBehavior":"NORMAL","model":"yolo26n-clownfish-v2",
 *  "correlationId":"79574a64-0545-4d12-b98e-d31467f179d5"}
 * </pre>
 *
 * <h2>🔴 {@code abnormalBehavior} 는 2026-08-05 에 되살렸다 — 다시 빼지 마라</h2>
 *
 * 2026-07-30({@code S15P11E205-107})에 <b>일부러 뺐던</b> 필드다. AI 는 계속 발행하는데
 * "무엇을 이상으로 볼지" 판단 기준이 없어 담을 컬럼조차 지웠었다. 그 사이 이 자리에는
 * <i>"다시 추가하지 마라"</i> 는 주석이 있었다.
 *
 * <p>2026-08-05 관제탑과 AI 파트가 계약을 확정했다 — <b>판정 주체는 AI 파트</b>이고
 * 백엔드는 결과를 받는 쪽이다. 전제가 사라졌으므로 필드·컬럼·{@code AlertType.BEHAVIOR} 를
 * 함께 되살렸다({@code S15P11E205-259}).
 *
 * <p>🔴 <b>지우기 전에 판정 주체가 어디로 옮겨갔는지 확인해라.</b> -107 이 지웠을 때는
 * 판정 주체가 없었다. 지금은 있다.
 *
 * <h2>🔴 모르는 필드는 조용히 버려진다 — 이 클래스가 곧 "듣기로 약속한 목록" 이다</h2>
 *
 * Spring Boot 가 자동 구성하는 {@code ObjectMapper} 에 {@code FAIL_ON_UNKNOWN_PROPERTIES=false}
 * 가 걸려 있다({@code TelemetryPayload} 도 같은 가정에 의존한다). 그래서 <b>여기 없는 키는
 * 예외도 로그도 없이 사라진다</b> — {@code abnormalBehavior} 가 2026-07-30 부터 5개월 가까이
 * 그 상태였다.
 *
 * <p>뒤집어 말하면 <b>AI 가 필드를 먼저 추가해도 우리가 깨지지 않는다.</b> 배포 순서를 맞출
 * 필요가 없다. 대신 <b>키 이름이 바뀌면 우리가 알아채지 못한다</b> — 값이 안 들어와도 에러가
 * 나지 않으므로, 계약 변경은 반드시 사람이 확인해야 한다.
 *
 * <p>🚫 <b>여기서 {@code new ObjectMapper()} 를 직접 만들어 쓰면 안 된다.</b> 순정 Jackson 기본값은
 * 그 반대라 모르는 필드 하나 때문에 메시지 전체가 유실된다.
 * 이 가정은 {@code JetsonPayloadParsingTest} 가 고정한다.
 *
 * <h2>모든 필드가 래퍼 타입이다</h2>
 *
 * {@code int} 를 쓰면 {@code activityLevel} 이 빠졌을 때 {@code 0} 이 채워져 <b>"활동량 0"</b> 이라는
 * 가짜 측정값이 된다. 없는 것과 0 은 다르다.
 *
 * @param tankId           어항 식별자. telemetry 와 달리 <b>페이로드에 들어 있다</b> — 상수로 덮어쓰지 말 것
 * @param detectedAt       ISO-8601 UTC({@code ...Z}). <b>Pico 와 달리 시계가 정확해 보정이 필요 없다</b>
 * @param activityLevel    활동량 지표. <b>🔴 범위를 전제한 코드·테스트를 쓰지 마라.</b>
 *                         <pre>
 *                         의도된 범위   0~100   (ai/README.md "분석 정책")
 *                         변환 기준     <b>미정</b>  "실제 어항 영상을 수집한 후 조정" — 같은 문단
 *                         계약 예시     42
 *                         DB 옛 행      0~9     옛 모델이 남긴 값이다. 척도가 아니다
 *                         </pre>
 *                         즉 상한이 100 으로 <b>확정된 것이 아니라 목표</b>다. 산출식이 바뀌면
 *                         실제 분포도 바뀐다. 그래서 판정도 표시도 절대값에 기대지 않는다 —
 *                         화면에는 그 어항의 최근 관측 범위와 나란히 보여준다
 * @param abnormalBehavior AI 파트의 행동 판정. {@code "LOW"}·{@code "NORMAL"}·{@code "HIGH"} 다
 *                         ({@link com.smartfishtank.ai.entity.BehaviorLevel}).
 *                         <p>🔴 <b>{@code String} 이다.</b> {@code Boolean} 이 아니다 — 2026-08-05 계약에서
 *                         방향(저활동/과활동)을 담기로 하면서 3값 문자열이 됐다. 저활동과 과활동은
 *                         사용자가 할 조치가 정반대라 boolean 으로는 알림을 만들 수 없었다.
 *                         <p>모르는 값·{@code null} 은 <b>"모른다"</b> 이지 "이상 없음" 이 아니다.
 *                         해석은 {@code BehaviorLevel.parse} 한 곳에서만 한다
 * @param model            추론 모델명. {@code model VARCHAR(50)} 이라 넘치면 매퍼가 잘라낸다
 * @param correlationId    저장하지 않는다. <b>로그 추적용으로만</b> 받는다 — 무엇을 상관시키는 ID 인지
 *                         AI 팀 답을 받기 전에는 컬럼을 만들지 않기로 했다(2026-07-30 사용자 결정).
 *                         답이 오면 그때 {@code correlation_id VARCHAR(36)} 을 추가한다
 */
public record AiVisionPayload(
        Long tankId,
        String detectedAt,
        Integer activityLevel,
        String abnormalBehavior,
        String model,
        String correlationId
) {
}
