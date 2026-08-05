package com.smartfishtank.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.ai.dto.AiVisionPayload;
import com.smartfishtank.ai.dto.HeartbeatPayload;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Jetson 페이로드 파싱 계약 고정.
 *
 * <p>고정하는 것이 둘이다.
 *
 * <pre>
 * ① abnormalBehavior 가 DTO 에 <b>들어와 파싱된다</b>   (S15P11E205-259)
 * ② 모르는 필드가 와도 메시지 전체가 유실되지 않는다
 * </pre>
 *
 * <p>①은 2026-08-05 에 뒤집힌 단언이다. 그 전까지 이 테스트는 <i>"abnormalBehavior 가 DTO 에
 * 없어도 파싱이 통과한다"</i> 를 지켰다 — AI 는 계속 발행하는데 판단 기준이 없어 우리가
 * 무시하기로 했었다({@code S15P11E205-107}). 판정 주체가 AI 파트로 확정되면서 되살렸고,
 * <b>값도 boolean 이 아니라 {@code "LOW"}·{@code "NORMAL"}·{@code "HIGH"} 문자열이다.</b>
 *
 * <p>②는 {@code FAIL_ON_UNKNOWN_PROPERTIES=false} 에 의존하고, 그건
 * <b>Spring Boot 가 자동 구성한 {@code ObjectMapper} 에만 걸려 있다.</b>
 * 누군가 서비스에서 {@code new ObjectMapper()} 를 직접 만들면 5초마다 메시지가 통째로 유실된다 —
 * 그 사고를 이 테스트가 문서화한다({@link #순정_ObjectMapper_는_모르는_필드에_깨진다()}).
 *
 * <p>⚠️ ②는 <b>양날이다.</b> 모르는 키를 조용히 버리므로, AI 가 키 이름을 바꾸면 값이 안 들어와도
 * 에러가 나지 않는다. {@code abnormalBehavior} 가 다섯 달 가까이 버려지고 있었던 이유가 이것이다.
 * 계약 변경은 반드시 사람이 확인해야 한다.
 *
 * <p>{@link Jackson2ObjectMapperBuilder} 로 만드는 이유: Boot 의 {@code JacksonAutoConfiguration} 이
 * 쓰는 것과 같은 빌더라 <b>실제 주입되는 매퍼와 같은 설정</b>이면서 스프링 컨텍스트가 필요 없다.
 */
class JetsonPayloadParsingTest {

    /** 실제 주입되는 것과 같은 설정의 매퍼. */
    private final ObjectMapper bootMapper = Jackson2ObjectMapperBuilder.json().build();

    /**
     * 2026-08-05 관제탑이 AI 파트와 확정한 계약 원문.
     *
     * <p>{@code activityLevel} 이 42 다. 의도된 범위는 0~100 이고 <b>변환 기준은 아직 미정</b>이다
     * ({@code ai/README.md} 분석 정책). DB 에 쌓인 0~9 는 옛 모델이 남긴 값이지 척도가 아니다 —
     * 그 범위를 전제한 코드나 테스트를 쓰면 새 모델 값에서 조용히 깨진다.
     */
    private static final String AI_PAYLOAD = """
            {"tankId":1,"detectedAt":"2026-07-27T06:30:00.000Z","activityLevel":42,
             "abnormalBehavior":"NORMAL","model":"yolo26n-clownfish-v2",
             "correlationId":"79574a64-0545-4d12-b98e-d31467f179d5"}
            """;

    private static final String HEARTBEAT_PAYLOAD =
            """
            {"tankId":1,"deviceType":"JETSON","sentAt":"2026-07-30T04:51:54.309Z"}
            """;

    @Test
    @DisplayName("ai 계약 페이로드 파싱 — abnormalBehavior 가 실제로 들어온다")
    void ai_계약_페이로드_파싱() throws Exception {
        AiVisionPayload p = bootMapper.readValue(AI_PAYLOAD, AiVisionPayload.class);

        assertThat(p.tankId()).isEqualTo(1L);
        assertThat(p.detectedAt()).isEqualTo("2026-07-27T06:30:00.000Z");
        assertThat(p.activityLevel()).isEqualTo(42);
        // 🔴 이 줄이 이 티켓의 핵심이다. 2026-08-05 이전에는 DTO 에 필드가 없어 조용히 버려졌다.
        assertThat(p.abnormalBehavior()).isEqualTo("NORMAL");
        assertThat(p.model()).isEqualTo("yolo26n-clownfish-v2");
        assertThat(p.correlationId()).isEqualTo("79574a64-0545-4d12-b98e-d31467f179d5");
    }

    @Test
    @DisplayName("abnormalBehavior 는 LOW·HIGH 도 문자열로 받는다 — boolean 이 아니다")
    void abnormalBehavior_3값() throws Exception {
        String low = """
                {"tankId":1,"detectedAt":"2026-07-27T06:30:05.000Z",
                 "activityLevel":3,"abnormalBehavior":"LOW","model":"m","correlationId":"x"}
                """;

        assertThat(bootMapper.readValue(low, AiVisionPayload.class).abnormalBehavior())
                .isEqualTo("LOW");
    }

    @Test
    @DisplayName("heartbeat 실측 페이로드 파싱 — deviceType 은 DB ENUM 값과 문자열이 같다")
    void heartbeat_실측_페이로드_파싱() throws Exception {
        HeartbeatPayload p = bootMapper.readValue(HEARTBEAT_PAYLOAD, HeartbeatPayload.class);

        assertThat(p.tankId()).isEqualTo(1L);
        // 대소문자까지 정확해야 device.device_type ENUM('RPI5','JETSON') 과 매칭된다.
        assertThat(p.deviceType()).isEqualTo("JETSON");
        assertThat(p.sentAt()).isEqualTo("2026-07-30T04:51:54.309Z");
    }

    /**
     * 이 성질 덕분에 <b>AI 파트가 우리보다 먼저 필드를 늘려도 된다.</b> 배포 순서를 맞출 필요가
     * 없다는 뜻이라, 계약을 확장할 때 협상 비용이 크게 줄어든다.
     */
    @Test
    @DisplayName("AI 가 필드를 추가해도 메시지 전체가 유실되지 않는다")
    void 새_필드가_와도_파싱된다() {
        String withNewFields = """
                {"tankId":1,"detectedAt":"2026-07-30T04:51:54.584Z","activityLevel":2,
                 "abnormalBehavior":"HIGH","behaviorNote":"급회전","confidence":0.87,
                 "model":"yolo26n-clownfish-v3","correlationId":"x"}
                """;

        assertThatCode(() -> {
            AiVisionPayload p = bootMapper.readValue(withNewFields, AiVisionPayload.class);
            assertThat(p.activityLevel()).isEqualTo(2);
            assertThat(p.abnormalBehavior()).isEqualTo("HIGH");
        }).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("필드가 빠져도 파싱은 통과한다 — 값 검증은 매퍼가 한다")
    void 필드가_빠져도_파싱된다() throws Exception {
        AiVisionPayload p = bootMapper.readValue("{\"tankId\":1}", AiVisionPayload.class);

        // 래퍼 타입이라 null 이다. 원시 타입이었다면 0 이 채워져 가짜 측정값이 됐다.
        assertThat(p.activityLevel()).isNull();
        assertThat(p.detectedAt()).isNull();
        // 🔴 abnormalBehavior 도 마찬가지다. boolean 이었다면 false 가 채워져
        //    "AI 가 이상 없다고 했다" 는 하지 않은 발언이 됐다.
        assertThat(p.abnormalBehavior()).isNull();
    }

    /**
     * 이 테스트는 <b>버그를 잡는 게 아니라 함정을 고정한다.</b>
     *
     * <p>순정 {@code new ObjectMapper()} 는 {@code FAIL_ON_UNKNOWN_PROPERTIES} 가 켜져 있어
     * DTO 에 없는 키 하나 때문에 예외를 던진다. 서비스가 매퍼를 주입받지 않고 직접 만들면
     * <b>5초마다 모든 메시지가 유실</b>되고, 그 예외가 MQTT 콜백 밖으로 나가면 연결까지 끊긴다.
     *
     * <p>⚠️ 2026-08-05 이전에는 여기에 {@code AI_PAYLOAD} 를 그대로 넣었다. {@code abnormalBehavior}
     * 가 DTO 에 없어서 그것만으로 깨졌기 때문이다. 이제 그 필드를 받으므로 계약 페이로드에는
     * 모르는 키가 하나도 없다 — <b>여분 필드를 일부러 섞은 입력을 써야 이 함정이 재현된다.</b>
     * 여기서 {@code AI_PAYLOAD} 로 되돌리면 테스트가 조용히 무의미해진다.
     */
    @Test
    @DisplayName("⚠️ 순정 ObjectMapper 는 모르는 필드에 깨진다 — 직접 만들어 쓰지 말 것")
    void 순정_ObjectMapper_는_모르는_필드에_깨진다() {
        ObjectMapper raw = new ObjectMapper();
        String withUnknownField = """
                {"tankId":1,"detectedAt":"2026-07-27T06:30:00.000Z","activityLevel":42,
                 "abnormalBehavior":"NORMAL","confidence":0.87,
                 "model":"yolo26n-clownfish-v2","correlationId":"x"}
                """;

        assertThatCode(() -> raw.readValue(withUnknownField, AiVisionPayload.class))
                .isInstanceOf(com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException.class);
    }
}
