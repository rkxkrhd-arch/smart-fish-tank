package com.smartfishtank.control;

import com.smartfishtank.control.dto.CommandResultPayload;
import com.smartfishtank.control.entity.ActuatorEvent;
import com.smartfishtank.control.entity.EventAction;
import com.smartfishtank.control.entity.EventCause;
import com.smartfishtank.control.entity.EventResult;
import com.smartfishtank.control.mapper.FeederResultMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 결과 payload → actuator_event 변환.
 *
 * <p>HW payload 가 미확정이라 <b>모르는 값이 왔을 때의 동작</b>을 고정하는 것이 이 테스트의 목적이다.
 */
class FeederResultMapperTest {

    private static final Long ACTUATOR_ID = 7L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 8, 2, 3, 0, 0);

    @Test
    @DisplayName("SUCCESS 는 성공으로 기록된다")
    void mapsSuccessStatus() {
        CommandResultPayload payload =
                new CommandResultPayload(12L, null, "SUCCESS", null, null, null);

        Optional<ActuatorEvent> event = FeederResultMapper.toEntity(payload, ACTUATOR_ID, NOW);

        assertThat(event).isPresent();
        assertThat(event.get().getResult()).isEqualTo(EventResult.SUCCESS);
    }

    @Test
    @DisplayName("모르는 status 는 전부 FAILED 로 기록된다 — 성공으로 오인하는 쪽이 더 위험하다")
    void mapsUnknownStatusToFailed() {
        // HW 가 "OK" 나 "TIMEOUT" 을 보낼 수 있는데 값 집합을 아직 모른다.
        // 모르는 값을 성공으로 처리하면 실제로는 안 나간 급여에 "완료" 알림이 나간다.
        for (String status : new String[]{"TIMEOUT", "OK", "success_", "", null}) {
            CommandResultPayload payload =
                    new CommandResultPayload(12L, null, status, null, null, null);

            Optional<ActuatorEvent> event = FeederResultMapper.toEntity(payload, ACTUATOR_ID, NOW);

            assertThat(event).isPresent();
            assertThat(event.get().getResult())
                    .as("status=%s", status)
                    .isEqualTo(EventResult.FAILED);
        }
    }

    @Test
    @DisplayName("commandId 가 있으면 cause_ref 는 command:12 이고 원인은 MANUAL 이다")
    void buildsCommandCauseRef() {
        CommandResultPayload payload =
                new CommandResultPayload(12L, null, "SUCCESS", null, null, null);

        ActuatorEvent event = FeederResultMapper.toEntity(payload, ACTUATOR_ID, NOW).orElseThrow();

        // 🔴 완전 리터럴로 고정한다. CauseRef 의 상수를 재사용해 기대값을 만들면
        //    상수가 틀려도 같은 재료로 같은 답이 나와 테스트가 통과한다.
        assertThat(event.getCauseRef()).isEqualTo("command:12");
        assertThat(event.getCause()).isEqualTo(EventCause.MANUAL);
    }

    @Test
    @DisplayName("scheduleId 만 있으면 cause_ref 는 schedule:3 이고 원인은 SCHEDULE 이다")
    void buildsScheduleCauseRef() {
        CommandResultPayload payload =
                new CommandResultPayload(null, 3L, "SUCCESS", null, null, null);

        ActuatorEvent event = FeederResultMapper.toEntity(payload, ACTUATOR_ID, NOW).orElseThrow();

        assertThat(event.getCauseRef()).isEqualTo("schedule:3");
        assertThat(event.getCause()).isEqualTo(EventCause.SCHEDULE);
    }

    @Test
    @DisplayName("식별자가 하나도 없으면 cause_ref 가 null 이다 — 중복 방어가 걸리지 않는다")
    void allowsNullCauseRef() {
        CommandResultPayload payload =
                new CommandResultPayload(null, null, "SUCCESS", null, null, null);

        ActuatorEvent event = FeederResultMapper.toEntity(payload, ACTUATOR_ID, NOW).orElseThrow();

        // MySQL 은 UNIQUE 에서 NULL 을 서로 다르게 보므로 이런 행은 중복 제한을 받지 않는다.
        // 막으면 대응 기록이 없는 실행을 저장할 수 없어 의도적으로 허용한다.
        assertThat(event.getCauseRef()).isNull();
    }

    @Test
    @DisplayName("시각은 백엔드 시계를 쓰고 action 은 항상 ON 이다")
    void usesBackendClockAndFixedAction() {
        CommandResultPayload payload =
                new CommandResultPayload(12L, null, "SUCCESS", null, null, "2999-01-01T00:00:00+09:00");

        ActuatorEvent event = FeederResultMapper.toEntity(payload, ACTUATOR_ID, NOW).orElseThrow();

        // 기기 시계가 어긋나 있다는 관측이 있어 payload 의 finishedAt 을 저장에 쓰지 않는다.
        assertThat(event.getStartedAt()).isEqualTo(NOW);
        assertThat(event.getEndedAt()).isEqualTo(NOW);
        assertThat(event.getCreatedAt()).isEqualTo(NOW);
        // actuator_event.action ENUM 에 급여를 표현할 값이 없어 ON 으로 고정한다.
        assertThat(event.getAction()).isEqualTo(EventAction.ON);
        // 계수가 없어 초를 그램으로 되돌릴 수 없다. 추정치를 넣지 않는다.
        assertThat(event.getAmountG()).isNull();
    }

    @Test
    @DisplayName("payload 나 actuatorId 가 없으면 비어 있는 값을 돌려준다 — 예외를 던지지 않는다")
    void returnsEmptyOnMissingInput() {
        assertThat(FeederResultMapper.toEntity(null, ACTUATOR_ID, NOW)).isEmpty();
        assertThat(FeederResultMapper.toEntity(
                new CommandResultPayload(1L, null, "SUCCESS", null, null, null), null, NOW)).isEmpty();
    }
}
