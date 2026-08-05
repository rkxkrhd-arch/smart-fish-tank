package com.smartfishtank.ai.mapper;

import com.smartfishtank.ai.dto.AiVisionPayload;
import com.smartfishtank.ai.entity.VisionResult;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * ai 페이로드 → {@code vision_result} 한 행.
 *
 * <p>DB·브로커에 의존하지 않는 순수 변환이라 스프링 없이 단위 테스트가 된다.
 *
 * <p><b>저장할 수 없는 입력은 예외 대신 {@link Optional#empty()} 를 돌려준다.</b>
 * 호출부가 MQTT 콜백 스레드이기 때문이다 — 여기서 던진 예외가 콜백 밖으로 나가면
 * Paho 가 연결을 끊고 그 뒤로 <b>아무 메시지도 들어오지 않는다.</b>
 * 대신 원인을 로그에 남겨 진단 가능성만 확보한다.
 */
@Slf4j
public final class VisionMapper {

    /** {@code model VARCHAR(50)}. 넘치면 MySQL strict 모드가 1406 으로 거절해 행이 통째로 유실된다. */
    private static final int MODEL_MAX_LENGTH = 50;

    /**
     * {@code abnormal_behavior VARCHAR(16)}. 같은 이유로 자른다 —
     * AI 가 긴 값을 보내면 {@code activityLevel} 까지 함께 잃는다.
     */
    private static final int BEHAVIOR_MAX_LENGTH = 16;

    /** 이만큼 미래면 기기 시계 이상으로 본다. 전송 지연은 초 단위라 1분이면 넉넉하다. */
    private static final Duration CLOCK_SKEW_TOLERANCE = Duration.ofMinutes(1);

    private VisionMapper() {
    }

    /**
     * @param p         파싱된 페이로드
     * @param createdAt 수신 시각(UTC). 파라미터로 받는 이유는 내부에서 {@code now()} 를 부르면
     *                  테스트가 시계에 따라 흔들리기 때문이다
     * @return 저장 가능한 행. 필수값이 없거나 시각 파싱이 깨지면 {@code empty}
     */
    public static Optional<VisionResult> toEntity(AiVisionPayload p, LocalDateTime createdAt) {
        if (p == null) {
            return Optional.empty();
        }

        // tank_id 는 NOT NULL 이고 tank 에 FK 가 걸려 있다. null 로 저장을 시도하면
        // 5초마다 DataIntegrityViolationException 이 나 로그가 폭발한다. 여기서 끊는다.
        if (p.tankId() == null) {
            log.warn("[vision] tankId 가 없어 저장할 수 없다 — 메시지 폐기: correlationId={}", p.correlationId());
            return Optional.empty();
        }
        if (p.detectedAt() == null) {
            log.warn("[vision] detectedAt 이 없어 저장할 수 없다 — 메시지 폐기: correlationId={}", p.correlationId());
            return Optional.empty();
        }

        LocalDateTime detectedAt;
        try {
            detectedAt = toUtc(p.detectedAt());
        } catch (DateTimeParseException e) {
            // 한 건 때문에 리스너가 죽으면 그 뒤로 아무것도 안 들어온다. 폐기하고 계속 간다.
            log.warn("[vision] detectedAt 파싱 실패 — 메시지 폐기: {}", p.detectedAt());
            return Optional.empty();
        }

        warnIfClockSkewed(detectedAt, createdAt, p.correlationId());

        // activityLevel 이 null 이면 null 그대로 넣는다. 0 으로 채우면 안 된다 —
        // 실제 값이 계속 0 이라 "센서가 0 을 보냄" 과 "안 보냄" 이 구분 불가능해진다.
        // object_count 는 AI 가 보내지 않으므로 항상 null 이다.
        //
        // 🔴 abnormalBehavior 도 손대지 않고 원문 그대로 넣는다(길이만 자른다).
        //    여기서 BehaviorLevel 로 파싱해 모르는 값을 버리면 "AI 가 무엇을 보냈길래
        //    알림이 안 갔나" 를 되짚을 근거가 사라진다. 해석은 판정 경로에서만 한다.
        return Optional.of(new VisionResult(
                null,                       // vision_id 는 AUTO_INCREMENT 라 DB 가 채운다
                p.tankId(),
                p.activityLevel(),
                null,
                truncate(p.abnormalBehavior(), BEHAVIOR_MAX_LENGTH, "abnormalBehavior"),
                truncate(p.model(), MODEL_MAX_LENGTH, "model"),
                detectedAt,
                createdAt
        ));
    }

    /**
     * {@code "2026-07-30T04:51:54.584Z"} → {@code 2026-07-30T04:51:54.584}.
     *
     * <p><b>Pico 와 달리 실제로 UTC 라 값이 변하지 않는다.</b> 그래도 {@code OffsetDateTime} 으로
     * 파싱하는 이유는 두 가지다 — {@code LocalDateTime.parse()} 는 끝의 {@code Z} 를 만나면 그냥
     * 깨지고, 나중에 AI 가 {@code +09:00} 로 바꿔 보내도 이 코드가 조용히 9시간 틀리지 않는다.
     *
     * <p>🚫 {@code TelemetryMapper} 를 복사해 오면서 Pico 용 9시간 보정을 끌고 오지 마라.
     * AI 시각은 정확하다(2026-07-30 실측).
     */
    private static LocalDateTime toUtc(String iso8601) {
        return OffsetDateTime.parse(iso8601)
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
    }

    /**
     * 컬럼 길이를 넘으면 잘라내고 남긴다. <b>행을 버리지 않는다.</b>
     *
     * <p>MySQL strict 모드는 초과 문자열을 1406 오류로 거절한다. 즉 AI 가 모델명을 긴 이름으로
     * 바꾸는 순간 <b>비전 데이터가 5초마다 통째로 유실</b>된다. 모델명은 부가 정보일 뿐이라
     * 그것 때문에 activityLevel 까지 잃는 건 손해다. 자른 사실은 WARN 으로 남긴다.
     *
     * <p>{@code abnormalBehavior} 도 같은 규칙을 쓴다. 정상값은 가장 긴 것이 {@code "NORMAL"}(6자)
     * 이라 잘릴 일이 없고, 잘린다면 그 자체가 계약이 어긋났다는 신호다 — 로그가 그걸 알린다.
     * 잘린 값은 {@code BehaviorLevel.parse} 에서 "모르는 값" 으로 떨어져 판정되지 않는다.
     *
     * @param field 로그에 남길 필드 이름. 어느 값이 잘렸는지 알아야 계약을 고칠 수 있다
     */
    private static String truncate(String value, int maxLength, String field) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        log.warn("[vision] {} 이(가) {}자를 넘어 잘랐다: {}", field, maxLength, value);
        return value.substring(0, maxLength);
    }

    /**
     * 기기 시계가 미래면 남긴다. <b>저장은 막지 않는다.</b>
     *
     * <p>2026-07-30 실측 기준 Jetson 시계는 정확하다. 이 로그는 그 전제가 깨졌을 때
     * 조용히 넘어가지 않게 하는 감시선이다 — Pico 가 {@code +09:00} 이중 적용으로 9시간 미래를
     * 보내던 문제를 한참 못 찾았던 전례가 있다.
     */
    private static void warnIfClockSkewed(LocalDateTime detectedAt, LocalDateTime createdAt, String correlationId) {
        if (detectedAt.isAfter(createdAt.plus(CLOCK_SKEW_TOLERANCE))) {
            log.warn("[vision] detectedAt 이 미래다 (탐지 {} / 수신 {}) — Jetson 시계 확인 필요: correlationId={}",
                    detectedAt, createdAt, correlationId);
        }
    }
}
