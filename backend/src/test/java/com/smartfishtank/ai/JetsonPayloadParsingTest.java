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
 * <p>핵심은 <b>{@code abnormalBehavior} 가 DTO 에 없어도 파싱이 통과한다</b>는 것이다.
 * AI 는 그 필드를 계속 발행하는데 우리는 저장하지 않기로 했다({@code S15P11E205-107}).
 * 이 성질은 {@code FAIL_ON_UNKNOWN_PROPERTIES=false} 에 의존하고, 그건
 * <b>Spring Boot 가 자동 구성한 {@code ObjectMapper} 에만 걸려 있다.</b>
 * 누군가 서비스에서 {@code new ObjectMapper()} 를 직접 만들면 5초마다 메시지가 통째로 유실된다 —
 * 그 사고를 이 테스트가 문서화한다({@link #순정_ObjectMapper_는_모르는_필드에_깨진다()}).
 *
 * <p>{@link Jackson2ObjectMapperBuilder} 로 만드는 이유: Boot 의 {@code JacksonAutoConfiguration} 이
 * 쓰는 것과 같은 빌더라 <b>실제 주입되는 매퍼와 같은 설정</b>이면서 스프링 컨텍스트가 필요 없다.
 */
class JetsonPayloadParsingTest {

    /** 실제 주입되는 것과 같은 설정의 매퍼. */
    private final ObjectMapper bootMapper = Jackson2ObjectMapperBuilder.json().build();

    /** 2026-07-30 04:52 UTC, EC2 실브로커에서 직접 구독해 받은 원문 그대로. */
    private static final String AI_PAYLOAD = """
            {"tankId":1,"detectedAt":"2026-07-30T04:51:54.584Z","activityLevel":0,
             "abnormalBehavior":false,"model":"yolo26n-clownfish-v2",
             "correlationId":"e92a6a5f-320e-4527-acf0-328c8b97961e"}
            """;

    private static final String HEARTBEAT_PAYLOAD =
            """
            {"tankId":1,"deviceType":"JETSON","sentAt":"2026-07-30T04:51:54.309Z"}
            """;

    @Test
    @DisplayName("ai 실측 페이로드 파싱 — abnormalBehavior 는 DTO 에 없어도 통과한다")
    void ai_실측_페이로드_파싱() throws Exception {
        AiVisionPayload p = bootMapper.readValue(AI_PAYLOAD, AiVisionPayload.class);

        assertThat(p.tankId()).isEqualTo(1L);
        assertThat(p.detectedAt()).isEqualTo("2026-07-30T04:51:54.584Z");
        assertThat(p.activityLevel()).isZero();
        assertThat(p.model()).isEqualTo("yolo26n-clownfish-v2");
        assertThat(p.correlationId()).isEqualTo("e92a6a5f-320e-4527-acf0-328c8b97961e");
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

    @Test
    @DisplayName("AI 가 필드를 추가해도 메시지 전체가 유실되지 않는다")
    void 새_필드가_와도_파싱된다() {
        String withNewFields = """
                {"tankId":1,"detectedAt":"2026-07-30T04:51:54.584Z","activityLevel":2,
                 "abnormalBehavior":true,"behaviorNote":"급회전","confidence":0.87,
                 "model":"yolo26n-clownfish-v3","correlationId":"x"}
                """;

        assertThatCode(() -> {
            AiVisionPayload p = bootMapper.readValue(withNewFields, AiVisionPayload.class);
            assertThat(p.activityLevel()).isEqualTo(2);
        }).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("필드가 빠져도 파싱은 통과한다 — 값 검증은 매퍼가 한다")
    void 필드가_빠져도_파싱된다() throws Exception {
        AiVisionPayload p = bootMapper.readValue("{\"tankId\":1}", AiVisionPayload.class);

        // 래퍼 타입이라 null 이다. 원시 타입이었다면 0 이 채워져 가짜 측정값이 됐다.
        assertThat(p.activityLevel()).isNull();
        assertThat(p.detectedAt()).isNull();
    }

    /**
     * 이 테스트는 <b>버그를 잡는 게 아니라 함정을 고정한다.</b>
     *
     * <p>순정 {@code new ObjectMapper()} 는 {@code FAIL_ON_UNKNOWN_PROPERTIES} 가 켜져 있어
     * {@code abnormalBehavior} 하나 때문에 예외를 던진다. 서비스가 매퍼를 주입받지 않고 직접
     * 만들면 <b>5초마다 모든 메시지가 유실</b>되고, 그 예외가 MQTT 콜백 밖으로 나가면 연결까지 끊긴다.
     */
    @Test
    @DisplayName("⚠️ 순정 ObjectMapper 는 모르는 필드에 깨진다 — 직접 만들어 쓰지 말 것")
    void 순정_ObjectMapper_는_모르는_필드에_깨진다() {
        ObjectMapper raw = new ObjectMapper();

        assertThatCode(() -> raw.readValue(AI_PAYLOAD, AiVisionPayload.class))
                .isInstanceOf(com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException.class);
    }
}
