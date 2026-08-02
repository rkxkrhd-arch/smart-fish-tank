package com.smartfishtank.control.mapper;

import com.smartfishtank.control.dto.CommandResultPayload;
import com.smartfishtank.control.entity.ActuatorEvent;
import com.smartfishtank.control.entity.EventCause;
import com.smartfishtank.control.entity.EventResult;
import com.smartfishtank.control.support.CauseRef;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * {@link CommandResultPayload} → {@link ActuatorEvent} 변환. <b>순수 함수</b>다.
 *
 * <p>서비스에서 분리한 이유는 테스트다 — DB 도 MQTT 도 없이 검증할 수 있다
 * ({@code ai/mapper/VisionMapper} 와 같은 구조).
 *
 * <p>실패 시 예외를 던지지 않고 {@link Optional#empty()} 를 돌려준다.
 * 이 코드는 결국 Paho 콜백 스레드에서 실행되고, 거기서 예외가 새면 클라이언트가 연결을 끊어
 * <b>모든</b> MQTT 수신이 멈춘다.
 */
@Slf4j
public final class FeederResultMapper {

    private FeederResultMapper() {
    }

    /**
     * @param actuatorId 이미 조회된 급여기 id
     * @param receivedAt <b>백엔드 시계 기준 UTC.</b> 기기 시계를 믿지 않는다
     * @return 저장할 이벤트. 판단할 수 없으면 비어 있음
     */
    public static Optional<ActuatorEvent> toEntity(CommandResultPayload payload,
                                                   Long actuatorId,
                                                   LocalDateTime receivedAt) {
        if (payload == null || actuatorId == null) {
            log.warn("[feeder] 결과 매핑 불가 — payload 또는 actuatorId 가 없다");
            return Optional.empty();
        }

        EventResult result = toResult(payload.status());
        String causeRef = toCauseRef(payload);
        EventCause cause = payload.scheduleId() != null ? EventCause.SCHEDULE : EventCause.MANUAL;

        // startedAt·endedAt 을 둘 다 수신 시각으로 둔다.
        // 급여기가 "언제 시작했는지" 를 보내지 않고, 보낸다 해도 기기 시계가 어긋나 있다는 관측이 있다
        // (MqttTopics.java:62-67). 없는 정보를 지어내는 것보다 관측 시점을 정직하게 남긴다.
        // payload.finishedAt() 은 아래에서 로그로만 남긴다.
        return Optional.of(ActuatorEvent.feedResult(
                actuatorId, cause, causeRef,
                receivedAt, receivedAt,
                result, toAmountG(payload), receivedAt));
    }

    /**
     * {@code status} 문자열 → {@link EventResult}.
     *
     * <p>🔴 {@code "SUCCESS"} <b>만</b> 성공으로 본다. 나머지는 전부 {@link EventResult#FAILED} 다.
     * HW 가 보낼 값 집합을 아직 모르기 때문에, 모르는 값을 성공으로 오인하는 쪽이 훨씬 위험하다
     * (실제로는 안 나갔는데 "급여 완료" 알림이 나간다).
     *
     * <p>대신 <b>원문을 반드시 로그에 남긴다.</b> HW 가 {@code "OK"} 를 보내고 있다면
     * 성공한 급여가 전부 실패로 기록되는데, 로그가 없으면 그 사실을 영영 모른다.
     */
    private static EventResult toResult(String status) {
        if (CommandResultPayload.STATUS_SUCCESS.equalsIgnoreCase(status)) {
            return EventResult.SUCCESS;
        }
        log.warn("[feeder] 성공이 아닌 결과 — status 원문={} (SUCCESS 가 아니면 전부 FAILED 로 기록한다)", status);
        return EventResult.FAILED;
    }

    /**
     * {@code cause_ref} 결정. {@code device_command} 와 {@code actuator_event} 를 잇는 유일한 끈이다.
     *
     * <p>둘 다 없으면 {@code null} 이고, 그러면 {@code uq_event_cause} 가 중복을 걸러 주지 않는다
     * (MySQL 은 UNIQUE 에서 NULL 을 서로 다르게 본다). 의도된 동작이다 —
     * 막으면 대응 기록이 없는 실행을 아예 저장할 수 없다.
     */
    private static String toCauseRef(CommandResultPayload payload) {
        if (payload.commandId() != null) {
            return CauseRef.ofCommand(payload.commandId());
        }
        if (payload.scheduleId() != null) {
            return CauseRef.ofSchedule(payload.scheduleId());
        }
        log.warn("[feeder] commandId·scheduleId 가 모두 없다 — cause_ref 없이 저장한다(중복 방어가 걸리지 않는다)");
        return null;
    }

    /**
     * 실제로 나간 급여량(그램).
     *
     * <p>급여기는 <b>초</b>로 받아 초로 보고한다. 그램으로 되돌리려면 계수가 필요한데
     * {@code feed_g_per_sec} 이 NULL 이라 지금은 불가능하다. 추정치를 넣으면 그게 실측처럼 보이므로
     * <b>{@code null} 로 둔다.</b> 컬럼도 nullable 이다.
     */
    private static BigDecimal toAmountG(CommandResultPayload payload) {
        return null;
    }
}
