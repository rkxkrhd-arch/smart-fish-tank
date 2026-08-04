package com.smartfishtank.control.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.control.dto.CommandResultPayload;
import com.smartfishtank.control.dto.FeederStatusPayload;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.control.repository.ActuatorRepository;
import com.smartfishtank.notification.dto.AlertMessage;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.service.AlertMessageFactory;
import com.smartfishtank.notification.service.AlertNotifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * 급여기 → 백엔드 수신 처리. {@code commands/result} 와 {@code status/feeder} 두 토픽을 맡는다.
 *
 * <p>호출자는 {@code MqttClientManager.messageArrived} 이고 그건 <b>Paho 수신 스레드</b>다.
 * 그 스레드는 하나뿐이라, 예외가 콜백 밖으로 나가면 클라이언트가 연결을 끊고
 * <b>telemetry·ai·heartbeat 를 포함한 모든 수신이 영구히 멈춘다.</b>
 * 그래서 이 클래스는 <b>예상되는 실패를 스스로 삼킨다</b>({@code VisionService.java:18-30} 과 같은 원칙).
 *
 * <p>🔴 <b>이 클래스에 {@code @Transactional} 을 붙이지 마라.</b>
 * 붙이면 {@code save()} 안쪽이 UNIQUE 위반으로 트랜잭션을 rollback-only 로 표시하고,
 * 아래 catch 가 예외를 삼켜 정상 반환해도 바깥 트랜잭션이 커밋을 시도하다
 * {@code UnexpectedRollbackException} 을 던진다 — <b>잡았는데도 예외가 콜백으로 새어 나간다.</b>
 * 표시 시점과 커밋 시점이 달라 catch 로는 막을 수 없다({@code VisionService.java:42-49} 실측).
 * 이 저장소의 규칙은 "트랜잭션 경계는 리포지토리 메서드에 둔다" 이다.
 *
 * <p>🔴 <b>{@code dispatch_status} 를 판단 조건에 쓰지 않는다.</b> 급여기가 즉시 실행하면
 * 결과가 {@code SENT} 커밋보다 먼저 도착할 수 있고, 예약 급여는 대응하는 {@code device_command}
 * 자체가 없다. "SENT 인 명령만 처리" 같은 조건을 걸면 정상 급여가 버려진다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FeederInboundService {

    /**
     * telemetry payload 에 어항 식별자가 없어 토픽 하나 = 어항 하나로 고정돼 있다.
     * {@code V2__freshwater_level_and_demo_seed.sql:70-71} 이 같은 전제를 문서화했다.
     */
    private static final long TANK_ID = 1L;

    /** 사용자에게 보여 줄 시각의 기준. 기기 시계가 약 9시간 어긋나 있어 서버 시계를 쓴다. */
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final ObjectMapper objectMapper;
    private final ActuatorRepository actuatorRepository;
    private final AlertNotifier alertNotifier;

    /**
     * {@code commands/result} — 급여 실행 결과 1건. <b>사용자에게 푸시하고 장치 상태를 되돌린다.</b>
     *
     * <h2>🔴 이력을 적재하지 않는다 (S15P11E205-249)</h2>
     *
     * <p>이전에는 {@code FeederResultMapper} 로 {@code actuator_event} 행을 만들어 저장했다.
     * <b>급여 이력이 필요 없다는 결정</b>(2026-08-04)에 따라 그 경로를 제거했다.
     *
     * <p>제거로 함께 사라진 문제 — {@code uq_event_cause (actuator_id, cause_ref)} 가 UNIQUE 인데
     * {@code cause_ref} 를 {@code "schedule:{고정 id}"} 로 만들었다. 그래서 <b>같은 예약의 2회차부터
     * 저장이 거부됐다.</b> 하루 한 번 급여하는 예약이라면 첫날만 기록되고 그 뒤는 전부 유실됐다.
     * 이력을 안 남기기로 하면서 이 결함도 함께 없어졌다.
     *
     * <h2>푸시는 실패해도 삼킨다</h2>
     *
     * <p>호출자가 Paho 수신 스레드다. 여기서 예외가 새면 <b>telemetry 를 포함한 모든 수신이
     * 영구히 멈춘다.</b> 알림 한 통을 못 보내는 것과 센서가 통째로 죽는 것은 비교가 안 된다.
     *
     * @param json UTF-8 로 디코딩된 payload 원문
     */
    public void handleResult(String json) {
        CommandResultPayload payload = parse(json, CommandResultPayload.class);
        if (payload == null) {
            return;   // parse() 가 이미 원문을 로그에 남겼다
        }

        boolean success = CommandResultPayload.STATUS_SUCCESS.equalsIgnoreCase(payload.status());
        if (!success) {
            // 🔴 SUCCESS 만 성공으로 본다. HW 가 보낼 값 집합을 아직 모르므로
            //    모르는 값을 성공으로 오인하는 쪽이 훨씬 위험하다("급여 완료" 알림이 헛나간다).
            //    대신 원문을 반드시 남긴다 — HW 가 "OK" 를 보내고 있다면 이 로그가 유일한 단서다.
            log.warn("[feeder] 성공이 아닌 급여 결과 — status 원문={} commandId={}",
                    payload.status(), payload.commandId());
        }

        log.info("[feeder] 급여 결과 수신 commandId={} status={} finishedAt={}",
                payload.commandId(), payload.status(), payload.finishedAt());

        notifyFeedResult(success, payload);

        // 급여는 순간 동작이라 결과가 왔다는 것은 이미 끝났다는 뜻이다.
        findFeeder().ifPresent(feeder -> applyState(feeder, ActuatorState.OFF, utcNow()));
    }

    /**
     * 급여 결과를 어항 구성원에게 푸시한다.
     *
     * <p>부품은 전부 이미 있었고 <b>부르는 코드만 없었다</b>({@code S15P11E205-249} 확인) —
     * {@code AlertMessageFactory.fed}·{@code NotificationType.FEEDING_DONE}/{@code FEEDING_FAILED}·
     * {@code PushType.FEEDING}·{@code user_notification_setting.feeding} 컬럼·
     * {@code AlertNotifier.notifyTankMembers} 가 모두 준비돼 있었다.
     *
     * <p>{@code alertId} 는 {@code null} 이다 — 급여는 {@code alert} 행을 만들지 않는다.
     * 앱이 알림을 탭했을 때 상세로 갈 대상이 없으므로 FE 는 이 경우 알림함으로 보내야 한다.
     *
     * <p>시각은 <b>백엔드 수신 시각(KST)</b>을 쓴다. {@code payload.finishedAt()} 을 쓰지 않는 이유는
     * 기기 시계가 약 9시간 어긋나 있기 때문이다({@code MqttTopics#telemetry} 실측 기록).
     */
    private void notifyFeedResult(boolean success, CommandResultPayload payload) {
        try {
            String timeText = ZonedDateTime.now(KST).format(HH_MM);
            AlertMessage message = success
                    ? AlertMessageFactory.fed(timeText)
                    : new AlertMessage("급여 실패", timeText + " 급여가 정상적으로 끝나지 않았어요.");

            alertNotifier.notifyTankMembers(AlertNotification.builder()
                    .tankId(TANK_ID)
                    .type(success ? NotificationType.FEEDING_DONE : NotificationType.FEEDING_FAILED)
                    .severity(success ? Severity.INFO : Severity.WARNING)
                    .triggeredAt(Instant.now())
                    .title(message.title())
                    .body(message.body())
                    .build());
        } catch (Exception e) {
            // Paho 수신 스레드다. 알림 실패로 전 토픽 수신을 잃을 수 없다.
            log.error("[feeder] 급여 결과 알림 발송 실패 — 수신 처리는 계속한다 (commandId={})",
                    payload.commandId(), e);
        }
    }

    /**
     * {@code status/feeder} — 급여기의 현재 상태로 {@code actuator.current_state} 를 맞춘다.
     *
     * <p><b>이벤트 행을 남기지 않는다.</b> 이 토픽은 retain=true 라 구독하는 순간과
     * 앱이 재시작할 때마다 같은 옛 메시지가 다시 들어온다. 받을 때마다 기록하면
     * 재시작 횟수만큼 급여 이력이 부풀려진다. 상태는 "됐다" 가 아니라 "지금 이렇다" 이다.
     */
    public void handleStatus(String json) {
        FeederStatusPayload payload = parse(json, FeederStatusPayload.class);
        if (payload == null) {
            return;
        }

        // 급여 잠금은 담을 컬럼이 없어 오늘은 로그로만 남긴다.
        // 컬럼을 미리 만들면 HW 가 이 필드를 안 보낼 때 영영 NULL 인 컬럼이 남는다.
        if (Boolean.TRUE.equals(payload.feedLocked())) {
            log.info("[feeder] 급여 잠금 상태 보고 — locks={} reportedAt={}",
                    payload.feedLocks(), payload.reportedAt());
        }

        findFeeder().ifPresent(feeder -> applyState(feeder, toState(payload.state()), utcNow()));
    }

    /**
     * 상태 문자열 → enum. <b>{@code valueOf} 를 직접 부르지 않는다</b> —
     * 모르는 값에서 {@code IllegalArgumentException} 이 나 콜백까지 올라간다.
     */
    private ActuatorState toState(String state) {
        if ("ON".equalsIgnoreCase(state)) {
            return ActuatorState.ON;
        }
        if ("OFF".equalsIgnoreCase(state)) {
            return ActuatorState.OFF;
        }
        log.warn("[feeder] 알 수 없는 상태 문자열={} — UNKNOWN 으로 둔다", state);
        return ActuatorState.UNKNOWN;
    }

    /** 값이 실제로 바뀐 경우에만 저장한다. retain 재수신마다 UPDATE 를 날릴 이유가 없다. */
    private void applyState(Actuator feeder, ActuatorState next, LocalDateTime now) {
        if (feeder.changeState(next, now)) {
            actuatorRepository.save(feeder);
            log.info("[feeder] 상태 갱신 → {}", next);
        }
    }

    private Optional<Actuator> findFeeder() {
        Optional<Actuator> feeder = actuatorRepository.findByTankIdAndType(TANK_ID, ActuatorType.FEEDER);
        if (feeder.isEmpty()) {
            // V20260802_195 가 적용되지 않았다는 신호다. 계속 반복되므로 원인을 명시한다.
            log.warn("[feeder] tankId={} 의 FEEDER actuator 가 없다 — V20260802_195 시드 확인 필요", TANK_ID);
        }
        return feeder;
    }

    /**
     * 저장 시각은 <b>UTC</b> 다. 시스템 기본(KST)을 쓰면 기존 테이블들과 9시간 어긋나
     * "수신이 실행보다 빠름" 같은 유령 데이터가 된다({@code VisionService.java:57-60}).
     */
    private LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    /**
     * JSON 파싱. <b>실패를 삼키고 {@code null} 을 돌려준다.</b>
     *
     * <p>주입받은 {@code ObjectMapper} 를 쓰는 것이 중요하다 — Spring Boot 자동 구성이라
     * {@code FAIL_ON_UNKNOWN_PROPERTIES=false} 다. 직접 {@code new ObjectMapper()} 를 만들면
     * 그 성질이 사라져 HW 가 필드 하나만 더 붙여도 파싱이 통째로 실패한다.
     */
    private <T> T parse(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            // SLF4J 규약 — 예외는 플레이스홀더 없이 마지막 인자로. 그래야 스택트레이스가 찍힌다.
            log.warn("[feeder] 파싱 실패 — 메시지 폐기: {}", json, e);
            return null;
        }
    }
}
