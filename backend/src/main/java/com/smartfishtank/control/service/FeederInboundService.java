package com.smartfishtank.control.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.service.AlertRecorder;
import com.smartfishtank.control.dto.CommandResultPayload;
import com.smartfishtank.control.dto.FeederCommandMessage;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.control.entity.ExecutionResult;
import com.smartfishtank.control.repository.ActuatorRepository;
import com.smartfishtank.control.repository.DeviceCommandRepository;
import com.smartfishtank.notification.dto.AlertMessage;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.PushType;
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
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * 급여기 → 백엔드 수신 처리. 맡는 토픽은 {@code commands/result} <b>하나뿐</b>이다.
 *
 * <p>🔴 <b>{@code status/feeder} 는 제거했다</b>(S15P11E205-257). 펌웨어가 더 이상 발행하지 않는데
 * ({@code FEEDER_MQTT_CONTRACT.md} 6장) 브로커에는 옛 펌웨어의 retained 메시지가 남아 있어서,
 * 구독을 유지하면 앱이 재시작할 때마다 그 낡은 값을 다시 받아 급여기 상태를
 * {@code UNKNOWN} 으로 덮어썼다 — 되돌려 줄 발행자가 없으므로 그대로 굳는다.
 * <b>급여기 상태의 유일한 원천은 이제 {@code commands/result} 다.</b>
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
 * 결과가 {@code SENT} 커밋보다 먼저 도착할 수 있다. "SENT 인 명령만 처리" 같은 조건을 걸면
 * 정상 급여가 버려진다.
 *
 * <h2>수동과 예약이 같은 토픽으로 온다 (S15P11E205-271)</h2>
 *
 * <p>계약서 5장은 아직 "결과는 수동 {@code FEED}·{@code STOP} 에 대해서만 전송한다" 지만,
 * 펌웨어가 <b>예약 실행에도 결과를 보내도록 바뀌는 중</b>이다. 그래서 이 클래스는 도착한
 * 결과가 어느 쪽인지를 {@code commandId} 로 판정한다({@link #manualCommandIdOf}).
 *
 * <p>규칙은 HW 와 합의한 것이다 — <b>예약 결과의 {@code commandId} 는 {@code feed-} 로
 * 시작하지 않는다</b>({@code sched-0930} 등). 계약서({@code FEEDER_MQTT_CONTRACT.md} 5장)가
 * 아직 그 문장을 담고 있지 않으니, 고칠 때 이 판정과 어긋나지 않는지 확인해야 한다.
 *
 * <pre>
 * 수동   device_command 에 실행 결과를 기록한다 + 알림함에 남긴다 + <b>푸시는 보내지 않는다</b>
 * 예약   기록할 명령 행이 없다              + 알림함에 남긴다 + 푸시를 보낸다
 * </pre>
 *
 * <p>🔴 수동에서 푸시를 빼는 이유는 <b>급여 버튼을 누른 화면이 결과를 직접 보여 주기</b>
 * 때문이다({@code GET /feed/commands/{id}} 폴링). 방금 자기가 누른 것을 배너로 또 알리면
 * 같은 말을 두 번 하는 것이다. 알림함에는 양쪽 다 남는다 — 거기는 나중에 "오늘 사료 줬나"
 * 를 확인하는 자리라 수동이 빠지면 하루의 절반만 보인다.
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

    /**
     * 수동 급여의 표식. <b>발행할 때 쓰는 상수를 그대로 본다</b> — 여기 문자열을 복사하면
     * 접두사를 바꾸는 날 한쪽만 바뀌고, 그 증상은 "수동 급여가 예약으로 분류된다" 다.
     */
    private static final String MANUAL_PREFIX = FeederCommandMessage.COMMAND_ID_PREFIX;

    private final ObjectMapper objectMapper;
    private final ActuatorRepository actuatorRepository;
    private final DeviceCommandRepository deviceCommandRepository;
    private final AlertNotifier alertNotifier;

    /**
     * {@code alert} 행과 배달 행을 만든다. <b>알림함에 남기는 유일한 경로다</b>
     * ({@code S15P11E205-271}).
     *
     * <p>트랜잭션 경계가 이 빈 안쪽에 있어서, 이 클래스가 무트랜잭션인 채로도
     * "저장과 배달이 함께 커밋" 이 지켜진다({@code AlertRecorder} javadoc).
     */
    private final AlertRecorder alertRecorder;

    /**
     * {@code commands/result} — 급여 실행 결과 1건. <b>사용자에게 푸시하고 장치 상태를 되돌린다.</b>
     *
     * <h4>🔴 이력을 적재하지 않는다 (S15P11E205-249)</h4>
     *
     * <p>이전에는 {@code FeederResultMapper} 로 {@code actuator_event} 행을 만들어 저장했다.
     * <b>급여 이력이 필요 없다는 결정</b>(2026-08-04)에 따라 그 경로를 제거했다.
     *
     * <p>제거로 함께 사라진 문제 — {@code uq_event_cause (actuator_id, cause_ref)} 가 UNIQUE 인데
     * {@code cause_ref} 를 {@code "schedule:{고정 id}"} 로 만들었다. 그래서 <b>같은 예약의 2회차부터
     * 저장이 거부됐다.</b> 하루 한 번 급여하는 예약이라면 첫날만 기록되고 그 뒤는 전부 유실됐다.
     * 이력을 안 남기기로 하면서 이 결함도 함께 없어졌다.
     *
     * <h4>푸시는 실패해도 삼킨다</h4>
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

        boolean success = payload.isSuccess();

        if (payload.success() == null) {
            // 🔴 success 필드가 아예 없었다. 계약서 5장은 이 필드를 필수로 규정하지만
            //    커밋된 펌웨어는 아직 status 문자열을 보낸다(main.py:479-491).
            //    실패로 처리하되 원문을 남긴다 — 이 로그가 HW 갱신 여부를 확인할 유일한 단서다.
            log.warn("[feeder] 급여 결과에 success 필드가 없다 — 실패로 처리한다. "
                            + "펌웨어가 계약서 5장으로 갱신됐는지 확인 필요. 원문={}",
                    json);
        } else if (!success) {
            log.warn("[feeder] 급여 실패 결과 commandId={} reason={}",
                    payload.commandId(), payload.reason());
        }

        Long manualCommandId = manualCommandIdOf(payload.commandId());

        log.info("[feeder] 급여 결과 수신 commandId={} success={} reason={} 출처={}",
                payload.commandId(), payload.success(), payload.reason(),
                manualCommandId == null ? "예약" : "수동");

        // 급여는 순간 동작이라 결과가 왔다는 것은 이미 끝났다는 뜻이다.
        // 🔴 알림보다 먼저 한다. 아래에서 중복 배달로 조기 반환하더라도 장치 상태는
        //    되돌려야 한다 — 두 번째 배달이라고 급여기가 ON 으로 남아 있어도 되는 것은 아니다.
        findFeeder().ifPresent(feeder -> applyState(feeder, ActuatorState.OFF, utcNow()));

        if (manualCommandId == null) {
            notifyFeedResult(success, payload, true);
            return;
        }

        // 🔴 반환값을 확인한다. 0 이면 이미 결과가 기록된 명령(QoS 1 중복 배달)이거나
        //    존재하지 않는 commandId 다. 무시하고 진행하면 알림함에 같은 급여가 두 번 쌓인다.
        int updated = deviceCommandRepository.updateExecutionResult(
                manualCommandId,
                success ? ExecutionResult.SUCCESS : ExecutionResult.FAILED,
                success ? null : payload.reason(),
                utcNow());

        if (updated == 0) {
            log.info("[feeder] 이미 결과가 기록된 명령이거나 없는 명령이다 — 알림을 만들지 않는다 "
                    + "commandId={}", payload.commandId());
            return;
        }

        notifyFeedResult(success, payload, false);
    }

    /**
     * 이 결과가 <b>수동 급여</b>의 것인가. 맞으면 그 {@code device_command.command_id} 를 준다
     * ({@code S15P11E205-271}).
     *
     * <h4>구분의 근거는 {@code commandId} 하나다</h4>
     *
     * <pre>
     * "feed-{숫자}"   수동 — 우리가 보낸 값이 그대로 돌아온 것이다
     * 그 외 전부       예약 — 기기가 스스로 만든 값이다("sched-0930" 등)
     * </pre>
     *
     * <p>payload 에 출처를 알려 주는 다른 필드가 없다. 새 필드를 요청하지 않은 이유는
     * {@code commandId} 가 <b>이미 그 사실을 담고 있기</b> 때문이다 —
     * 수동일 때 이 값이 우리 명령을 가리킨다는 것은 계약서 5장이 정한 것이고,
     * 필드를 하나 더 두면 둘이 어긋날 때 어느 쪽을 믿을지 정해야 한다.
     *
     * <p>🔴 <b>펌웨어가 그 규칙을 지키기 전까지는 예약도 수동으로 보일 수 있다.</b>
     * 그때 생기는 증상은 "예약 급여 푸시가 안 온다" 하나다 — 아래 {@code updated == 0}
     * 이 걸려 알림 자체가 만들어지지 않는다. 데이터가 깨지지는 않는다.
     *
     * @return 예약이거나 형식이 다르면 {@code null}.
     *         {@code "feed-auto"} 처럼 접두사는 맞는데 뒤가 숫자가 아닌 값도 {@code null} 이다 —
     *         파싱 실패를 수동으로 우기면 아래 UPDATE 가 엉뚱한 행을 찾는다
     */
    private Long manualCommandIdOf(String commandId) {
        if (commandId == null || !commandId.startsWith(MANUAL_PREFIX)) {
            return null;
        }
        try {
            return Long.parseLong(commandId.substring(MANUAL_PREFIX.length()));
        } catch (NumberFormatException e) {
            // 계약 위반이다. 로그가 남아야 HW 와 맞출 때 근거가 된다.
            log.warn("[feeder] '{}' 로 시작하는데 뒤가 숫자가 아니다 — 예약으로 본다. commandId={}",
                    MANUAL_PREFIX, commandId);
            return null;
        }
    }

    /**
     * 급여 결과를 <b>알림함에 남기고</b> 어항 구성원에게 푸시한다.
     *
     * <h4>🔴 2026-08-05 — 여태 알림함에 안 남았다 (S15P11E205-271)</h4>
     *
     * <p>{@code notifyTankMembers} 로 <b>푸시만</b> 보내고 {@code alert} 행을 만들지 않았다.
     * 그래서 배너는 뜨는데 <b>알림함의 급여 탭이 늘 비어 있었고</b>, 배너를 탭하면 목록으로
     * 가는데 거기 아무것도 없었다. 목록·배지·필터탭이 전부 {@code alert} 테이블에서 온다.
     *
     * <p>{@code AlertType.FEEDING} 과 {@code AlertTypeResolver} 의 양방향 매핑은 처음부터
     * 있었다. 만드는 코드만 없었다 — {@link Alert#feeding} 이 그 자리다.
     *
     * <h4>부작용의 순서를 지킨다</h4>
     *
     * <pre>
     * ① 기록 + 배달   alertRecorder.record — 한 트랜잭션
     * ② 발송          notifyDelivered.  <b>①이 커밋된 뒤</b>여야 대상이 잡힌다
     * </pre>
     *
     * <p>🔴 {@code notifyTankMembers} 가 아니라 {@code notifyDelivered} 를 쓴다. 대상을 배달
     * 행에서 뽑아야 <b>목록에 보이는 사람과 푸시를 받는 사람이 같아진다</b> — 두 경로가 각자
     * 설정을 해석하면 "푸시는 왔는데 목록에 없다" 가 생긴다({@code AlertPipeline} 과 같은 규율).
     *
     * <p>🔴 <b>이 클래스에 {@code @Transactional} 을 붙이면 안 된다</b>(클래스 javadoc).
     * 트랜잭션 경계는 {@code AlertRecorder.record} 안쪽에 있고, 그래서 여기서 예외를 삼켜도
     * 콜백 스레드로 새어 나가지 않는다.
     *
     * <p>시각은 <b>백엔드 수신 시각</b>을 쓴다. {@code payload.finishedAt()} 을 쓰지 않는 이유는
     * 기기 시계가 약 9시간 어긋나 있기 때문이다({@code MqttTopics#telemetry} 실측 기록).
     * 문구에 넣는 시각만 KST 이고 저장은 UTC 다 — 다른 테이블과 기준을 맞춘다.
     *
     * <p>⚠️ 밀리초로 자른다. {@code alert.triggered_at} 이 {@code DATETIME(3)} 이라
     * 자르지 않으면 payload 에는 나노초가 나가고 DB 는 반올림해 두 값이 어긋난다
     * ({@code AlertPipeline} 이 같은 이유로 같은 처리를 한다).
     *
     * @param push 푸시를 <b>보낼</b> 것인가. {@code false} 면 ①만 하고 ②를 건너뛴다 —
     *             알림함에는 남고 배너는 뜨지 않는다({@code S15P11E205-271}).
     *
     *             <p>🔴 <b>수동 급여가 {@code false} 다.</b> 사용자가 방금 급여 버튼을 눌렀고
     *             그 화면이 결과를 직접 보여 준다({@code feed-section.tsx} 가
     *             {@code GET /feed/commands/{id}} 를 폴링한다). 자기가 1초 전에 누른 것을
     *             배너로 또 알리면 같은 말을 두 번 하는 것이다.
     *
     *             <p>알림함에는 <b>남긴다.</b> 나중에 "오늘 사료 줬나" 를 확인하는 자리라
     *             수동 급여가 빠지면 목록이 하루의 절반만 말한다(사용자 결정 2026-08-05).
     *
     *             <p>⚠️ 그래서 <b>배달 행은 그대로 만든다.</b> {@code record} 를 건너뛰면
     *             목록에서도 사라진다 — 끄는 것은 발송뿐이다.
     */
    private void notifyFeedResult(boolean success, CommandResultPayload payload, boolean push) {
        try {
            String timeText = ZonedDateTime.now(KST).format(HH_MM);
            AlertMessage message = success
                    ? AlertMessageFactory.fed(timeText)
                    : new AlertMessage("급여 실패", timeText + " 급여가 정상적으로 끝나지 않았어요.");

            LocalDateTime triggeredAt = LocalDateTime.now(ZoneOffset.UTC)
                    .truncatedTo(ChronoUnit.MILLIS);

            // ① 기록 + 배달. 급여 알림을 끈 사람에게는 배달 행이 생기지 않고,
            //    그래서 목록에도 배지에도 안 잡힌다(PushType.FEEDING 은 userConfigurable 이다).
            Alert saved = alertRecorder.record(Alert.feeding(
                    TANK_ID,
                    success ? Severity.INFO : Severity.WARNING,
                    success ? Stage.NORMAL : Stage.CAUTION,
                    message.body(),
                    triggeredAt), PushType.FEEDING);

            if (!push) {
                // 수동 급여다. 화면이 결과를 직접 보여 주므로 배너를 겹치지 않는다.
                log.info("[feeder] 수동 급여라 푸시를 보내지 않는다 — 알림함에는 남았다 alertId={}",
                        saved.getAlertId());
                return;
            }

            // ② 발송. alertId 를 실어야 앱이 알림을 탭했을 때 그 건으로 갈 수 있다.
            alertNotifier.notifyDelivered(AlertNotification.builder()
                    .tankId(TANK_ID)
                    .alertId(saved.getAlertId())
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

    /** 값이 실제로 바뀐 경우에만 저장한다. 같은 값이면 UPDATE 를 날릴 이유가 없다. */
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
