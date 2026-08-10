package com.smartfishtank.ai;

import com.smartfishtank.ai.dto.AiVisionPayload;
import com.smartfishtank.ai.entity.VisionResult;
import com.smartfishtank.ai.mapper.VisionMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ai 페이로드 → {@code vision_result} 변환 규칙 고정.
 *
 * <p>여기서 지키는 것은 <b>MQTT 콜백 스레드에서 예외가 나지 않는다</b>는 성질이다.
 * 매퍼가 던지면 Paho 가 연결을 끊어 <b>그 뒤로 아무 메시지도 들어오지 않는다.</b>
 * 그래서 불량 입력마다 "예외 대신 empty" 를 확인한다.
 */
class VisionMapperTest {

    /** 수신 시각. 내부에서 now() 를 부르지 않으므로 테스트가 시계에 흔들리지 않는다. */
    private static final LocalDateTime RECEIVED = LocalDateTime.of(2026, 7, 30, 4, 52, 0);

    @Test
    @DisplayName("실측 페이로드 → 행 1건. detectedAt 은 UTC 그대로다(Pico 와 달리 보정 없음)")
    void 실측_페이로드_변환() {
        AiVisionPayload p = new AiVisionPayload(
                1L, "2026-07-30T04:51:54.584Z", 0, "NORMAL", "yolo26n-clownfish-v2",
                "e92a6a5f-320e-4527-acf0-328c8b97961e");

        VisionResult row = VisionMapper.toEntity(p, RECEIVED).orElseThrow();

        assertThat(row.getTankId()).isEqualTo(1L);
        assertThat(row.getActivityLevel()).isZero();
        assertThat(row.getAbnormalBehavior()).isEqualTo("NORMAL");
        assertThat(row.getModel()).isEqualTo("yolo26n-clownfish-v2");
        // 9시간이 더해지면 여기서 깨진다 — TelemetryMapper 의 Pico 보정을 복사해 오는 실수 방어.
        assertThat(row.getDetectedAt()).isEqualTo(LocalDateTime.of(2026, 7, 30, 4, 51, 54, 584_000_000));
        assertThat(row.getCreatedAt()).isEqualTo(RECEIVED);
        // AI 가 보내지 않는다. 0 으로 채우면 "개체 0마리" 라는 가짜 관측이 된다.
        assertThat(row.getObjectCount()).isNull();
        // AUTO_INCREMENT — 저장 전에는 비어 있어야 한다.
        assertThat(row.getVisionId()).isNull();
    }

    @Test
    @DisplayName("activityLevel 이 없으면 0 이 아니라 null 이다")
    void activityLevel_누락은_null() {
        AiVisionPayload p = new AiVisionPayload(1L, "2026-07-30T04:51:54.584Z", null, "NORMAL", "m", null);

        VisionResult row = VisionMapper.toEntity(p, RECEIVED).orElseThrow();

        // 0 으로 채우면 "활동량 0" 이라는 가짜 측정값이 된다. 실제 값이 계속 0 이라 더 위험하다.
        assertThat(row.getActivityLevel()).isNull();
    }

    /**
     * 🔴 범위를 가정하면 새 모델 값이 조용히 잘리거나 버려진다.
     *
     * <pre>
     * 의도된 범위  0~100   (ai/README.md 분석 정책)
     * 변환 기준    <b>미정</b>  "실제 어항 영상을 수집한 후 조정" — 같은 문단
     * DB 옛 행     0~9     옛 모델이 남긴 값이지 척도가 아니다
     * </pre>
     *
     * <p>상한이 100 으로 확정된 것도 아니라서 100 도 함께 넣어 둔다.
     */
    @Test
    @DisplayName("activityLevel 은 범위를 가정하지 않는다 — 옛 0~9 도 42 도 100 도 그대로다")
    void activityLevel_범위를_가정하지_않는다() {
        AiVisionPayload mid = new AiVisionPayload(1L, "2026-07-30T04:51:54.584Z", 42, "HIGH", "m", null);
        AiVisionPayload top = new AiVisionPayload(1L, "2026-07-30T04:51:55.584Z", 100, "HIGH", "m", null);

        assertThat(VisionMapper.toEntity(mid, RECEIVED).orElseThrow().getActivityLevel()).isEqualTo(42);
        assertThat(VisionMapper.toEntity(top, RECEIVED).orElseThrow().getActivityLevel()).isEqualTo(100);
    }

    @Test
    @DisplayName("tankId 가 없으면 예외 대신 empty — NOT NULL·FK 위반을 미리 끊는다")
    void tankId_누락() {
        AiVisionPayload p = new AiVisionPayload(null, "2026-07-30T04:51:54.584Z", 0, "NORMAL", "m", null);

        assertThat(VisionMapper.toEntity(p, RECEIVED)).isEmpty();
    }

    @Test
    @DisplayName("detectedAt 이 없거나 깨져도 예외를 던지지 않는다")
    void detectedAt_불량() {
        AiVisionPayload missing = new AiVisionPayload(1L, null, 0, "NORMAL", "m", null);
        AiVisionPayload broken = new AiVisionPayload(1L, "2026-07-30 04:51:54", 0, "NORMAL", "m", null);
        AiVisionPayload garbage = new AiVisionPayload(1L, "nope", 0, "NORMAL", "m", null);

        // 던지면 Paho 가 연결을 끊는다. 반드시 empty 여야 한다.
        assertThat(VisionMapper.toEntity(missing, RECEIVED)).isEmpty();
        assertThat(VisionMapper.toEntity(broken, RECEIVED)).isEmpty();
        assertThat(VisionMapper.toEntity(garbage, RECEIVED)).isEmpty();
    }

    @Test
    @DisplayName("payload 자체가 null 이어도 NPE 를 내지 않는다")
    void payload_null() {
        assertThat(VisionMapper.toEntity(null, RECEIVED)).isEmpty();
    }

    @Test
    @DisplayName("오프셋이 +09:00 로 바뀌어도 UTC 로 정규화된다")
    void 오프셋이_바뀌어도_UTC() {
        AiVisionPayload p = new AiVisionPayload(1L, "2026-07-30T13:51:54.584+09:00", 0, "NORMAL", "m", null);

        VisionResult row = VisionMapper.toEntity(p, RECEIVED).orElseThrow();

        assertThat(row.getDetectedAt()).isEqualTo(LocalDateTime.of(2026, 7, 30, 4, 51, 54, 584_000_000));
    }

    @Test
    @DisplayName("model 이 VARCHAR(50) 을 넘으면 자르되 행은 버리지 않는다")
    void model_길이초과는_자른다() {
        String tooLong = "y".repeat(80);
        AiVisionPayload p = new AiVisionPayload(1L, "2026-07-30T04:51:54.584Z", 3, "NORMAL", tooLong, null);

        Optional<VisionResult> row = VisionMapper.toEntity(p, RECEIVED);

        // 모델명은 부가 정보다. 그것 때문에 activityLevel 까지 잃으면 손해다.
        assertThat(row).isPresent();
        assertThat(row.get().getModel()).hasSize(50);
        assertThat(row.get().getActivityLevel()).isEqualTo(3);
    }

    @Test
    @DisplayName("model 이 없어도 저장 가능하다 — 컬럼이 NULL 허용이다")
    void model_누락() {
        AiVisionPayload p = new AiVisionPayload(1L, "2026-07-30T04:51:54.584Z", 0, "NORMAL", null, null);

        assertThat(VisionMapper.toEntity(p, RECEIVED).orElseThrow().getModel()).isNull();
    }

    // ================================================================ abnormalBehavior (S15P11E205-259)

    /**
     * 🔴 "모른다" 와 "이상 없음" 은 다르다.
     *
     * <p>여기서 {@code "NORMAL"} 로 채우면 판정 경로가 <b>"정상으로 돌아왔습니다" 알림을
     * 잘못 쏜다.</b> 2026-08-03 이전 161행이 전부 이 상태로 남는다.
     */
    @Test
    @DisplayName("abnormalBehavior 가 없으면 NORMAL 이 아니라 null 이다")
    void abnormalBehavior_누락은_null() {
        AiVisionPayload p = new AiVisionPayload(1L, "2026-07-30T04:51:54.584Z", 0, null, "m", null);

        assertThat(VisionMapper.toEntity(p, RECEIVED).orElseThrow().getAbnormalBehavior()).isNull();
    }

    @Test
    @DisplayName("abnormalBehavior 는 LOW·HIGH 도 그대로 저장된다")
    void abnormalBehavior_방향값() {
        AiVisionPayload low = new AiVisionPayload(1L, "2026-07-30T04:51:54.584Z", 1, "LOW", "m", null);
        AiVisionPayload high = new AiVisionPayload(1L, "2026-07-30T04:51:55.584Z", 51, "HIGH", "m", null);

        assertThat(VisionMapper.toEntity(low, RECEIVED).orElseThrow().getAbnormalBehavior()).isEqualTo("LOW");
        assertThat(VisionMapper.toEntity(high, RECEIVED).orElseThrow().getAbnormalBehavior()).isEqualTo("HIGH");
    }

    /**
     * 매퍼는 해석하지 않는다. 원문을 남겨야 "AI 가 무엇을 보냈길래 알림이 안 갔나" 를
     * 나중에 되짚을 수 있다. 걸러내는 일은 {@code BehaviorLevel.parse} 가 판정 경로에서 한다.
     */
    @Test
    @DisplayName("모르는 값도 원문 그대로 저장한다 — 매퍼는 판정하지 않는다")
    void abnormalBehavior_모르는_값도_저장() {
        AiVisionPayload p = new AiVisionPayload(1L, "2026-07-30T04:51:54.584Z", 7, "ERRATIC", "m", null);

        assertThat(VisionMapper.toEntity(p, RECEIVED).orElseThrow().getAbnormalBehavior())
                .isEqualTo("ERRATIC");
    }

    /**
     * {@code VARCHAR(16)} 초과는 MySQL strict 모드가 1406 으로 거절해 <b>행이 통째로 유실</b>된다.
     * 부가 필드 하나 때문에 activityLevel 까지 잃지 않는다 — model 과 같은 규칙이다.
     */
    @Test
    @DisplayName("abnormalBehavior 가 VARCHAR(16) 을 넘으면 자르되 행은 버리지 않는다")
    void abnormalBehavior_길이초과는_자른다() {
        AiVisionPayload p = new AiVisionPayload(
                1L, "2026-07-30T04:51:54.584Z", 5, "L".repeat(40), "m", null);

        Optional<VisionResult> row = VisionMapper.toEntity(p, RECEIVED);

        assertThat(row).isPresent();
        assertThat(row.get().getAbnormalBehavior()).hasSize(16);
        assertThat(row.get().getActivityLevel()).isEqualTo(5);
    }
}
