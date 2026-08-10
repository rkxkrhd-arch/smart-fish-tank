package com.smartfishtank.alert.service;

import com.smartfishtank.ai.entity.BehaviorLevel;
import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.AlertType;
import com.smartfishtank.alert.domain.JudgeState;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.notification.dto.AlertMessage;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.service.AlertMessageFactory;
import com.smartfishtank.notification.service.AlertNotifier;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * AI 행동 판정 한 건 → {@code alert} 행 생성 → 발송({@code S15P11E205-259}).
 *
 * <p>{@link AlertPipeline} 의 행동판이다. 그쪽은 {@code SensorReading} 목록을 받아
 * {@code SensorJudge}·{@code ThresholdBand} 로 <b>판정까지 직접 하지만</b>, 여기는 판정이
 * 이미 끝난 값을 받는다. 그래서 클래스를 나눴다 — 입력도 판정 주체도 다르다.
 *
 * <h2>🔴 지속시간을 여기서 재지 않는다 — Jetson 이 이미 쟀다</h2>
 *
 * 판정은 <b>Jetson 이 상대 평가로</b> 내린다(2026-08-05 AI 파트 합의, {@link BehaviorLevel}).
 * 기준선("이 어항의 평소")이 Jetson 안에 있고 디바운스도 거기서 끝난다 —
 * {@code LOW_ACTIVITY_DURATION_SECONDS}(기본 30초) 동안 이어져야 이상으로 올리고,
 * {@code NORMAL_RECOVERY_SECONDS}(기본 15초) 동안 정상이어야 내린다.
 *
 * <p>여기서 "n분 이상 지속되면" 을 다시 걸면 <b>디바운스가 두 겹</b>이 되어 실제 지연이
 * 둘의 합이 되고, 무엇보다 <b>기준선이 두 개</b>가 된다 — Jetson 은 이상이라는데 우리 계산은
 * 아직 아닌 상황에서 무엇을 믿을지 정할 방법이 없다. 지속 조건을 바꾸고 싶으면
 * <b>Jetson 의 환경변수를 올린다.</b>
 *
 * <h2>전이할 때만 낸다 — 지속 알림이 없다</h2>
 *
 * <pre>
 * 직전 없음 + LOW/HIGH    발송      유실 대응. 안 보내면 진행 중인 이상을 놓친다
 * 직전 없음 + NORMAL      무시      보내면 "정상으로 돌아왔습니다" 가 뜬금없이 뜬다
 * 직전 있음 + 값이 다름     발송
 * 직전 있음 + 값이 같음     <b>아무것도 안 함</b>  ← {@link AlertPipeline} 과 갈리는 지점
 * 판정 불가(모르는 값·null) 아무것도 안 함. 상태도 건드리지 않는다
 * </pre>
 *
 * <p>{@link AlertPipeline} 은 등급이 같아도 이상이면 창 주기마다 다시 보낸다(지속 알림).
 * 연속값 센서는 값이 움직여 재알림에 정보가 있기 때문이다. <b>행동은 3값이라 등급이 같으면
 * 문장이 글자까지 똑같다</b> — 수위·염도를 지속 알림에서 뺀 것과 같은 판단이다
 * ({@code S15P11E205-258}). {@code NotificationType.BEHAVIOR_ABNORMAL} 이
 * {@code DedupProfile.EVENT} 인 것도 이 전제 위에 정해진 값이다.
 *
 * <h2>🔴 모르는 값을 {@code NORMAL} 로 접지 않는다</h2>
 *
 * {@link BehaviorLevel#parse} 가 {@code empty} 를 주는 경우가 셋이다 — {@code null}·공백,
 * 모르는 문자열, 그리고 <b>{@code "true"}/{@code "false"}</b>(AI 가 옛 boolean 계약으로 보내는
 * 경우다). 접으면 <b>"정상으로 돌아왔습니다" 가 잘못 나간다.</b> 상태도 갱신하지 않아서,
 * 값이 정상 계약으로 돌아오면 그때의 전이가 제대로 잡힌다.
 *
 * <h2>🔴 {@code @Transactional} 을 붙이지 마라</h2>
 *
 * 호출자가 {@code VisionService} 이고 그건 <b>Paho 수신 스레드</b>다. 여기서 예외가 새면
 * Paho 가 연결을 끊어 <b>vision 도 telemetry 도 그 뒤로 아무것도 안 들어온다.</b>
 * 트랜잭션을 붙이면 잡은 예외가 커밋 시점에 {@code UnexpectedRollbackException} 으로
 * 되살아나 콜백 밖으로 나간다 — {@code catch} 로 막을 수 없는 종류다
 * ({@code TelemetryService}·{@code AlertPipeline} 이 같은 사고를 기록해 뒀다).
 * {@link AlertRecorder} 가 자기 안에서 트랜잭션을 열고 닫는다.
 *
 * <h2>부작용의 순서</h2>
 *
 * <pre>
 * ① alert INSERT + 배달   {@link AlertRecorder} 가 한 트랜잭션으로 한다
 * ② Redis 상태 갱신        같은 전이가 반복되지 않게 한다
 * ③ 발송                  최선 노력. ①② 는 실패해도 남는다
 * </pre>
 *
 * ③ 이 ① 뒤인 것이 중요하다. 푸시 대상을 <b>배달 행에서</b> 뽑으므로 커밋 전에 부르면 0명이다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BehaviorAlertPipeline {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ISO_INSTANT;

    private final JudgeStateStore judgeStateStore;
    private final AlertRecorder alertRecorder;
    private final AlertNotifier notifier;

    /**
     * 방금 저장한 비전 결과 한 건을 판정한다.
     *
     * <p>🔴 <b>예외를 밖으로 내보내지 않는다.</b> 호출자가 Paho 콜백이라 여기서 새어 나가면
     * MQTT 연결이 끊기고 수신 자체가 멈춘다. 알림은 저장에 딸린 부가 작업이다.
     *
     * @param rawBehavior {@code vision_result.abnormal_behavior} 원문. <b>파싱하지 않은 값</b>을
     *                    받는다 — 해석은 {@link BehaviorLevel#parse} 한 곳에서만 한다
     */
    public void process(long tankId, String rawBehavior) {
        try {
            judge(tankId, rawBehavior);
        } catch (RuntimeException e) {
            log.error("[behavior] 판정 파이프라인 실패 (tankId={})", tankId, e);
        }
    }

    private void judge(long tankId, String rawBehavior) {
        Optional<BehaviorLevel> parsed = BehaviorLevel.parse(rawBehavior);
        if (parsed.isEmpty()) {
            // "모른다" 다. 알림도 상태 갱신도 하지 않는다 — NORMAL 로 접으면 회복 알림이 샌다.
            // 5초 주기라 WARN 으로 두면 로그가 폭발하므로 debug 다. 원문은 DB 에 남아 있다.
            log.debug("[behavior] 판정할 수 없는 값 — 넘어간다 (tankId={} raw={})", tankId, rawBehavior);
            return;
        }
        BehaviorLevel level = parsed.get();

        // 상태를 "못 읽은 것" 과 "없는 것" 은 다르다.
        //   없다   = 최초이거나 TTL 만료 → 유실 대응 규칙대로 판단한다
        //   못 읽음 = Redis 장애 → 매 샘플이 "최초" 로 보인다. 쿨타임 우회를 포기해
        //            억제기(EVENT 10분)를 2차 방어선으로 남긴다
        Optional<JudgeState> previous;
        boolean stateReadable = true;
        try {
            previous = judgeStateStore.readBehavior(tankId);
        } catch (RuntimeException e) {
            log.warn("[behavior] 판정 상태를 읽지 못했다 — 쿨타임 우회 없이 진행한다 (tankId={})", tankId, e);
            previous = Optional.empty();
            stateReadable = false;
        }

        if (!isTransition(previous, level)) {
            sustain(tankId, level);
            return;
        }

        Stage stage = stageOf(level);
        AlertDirection direction = directionOf(level);

        // 🔴 제목을 목록 API 와 같은 함수로 뽑는다. alert 에 제목 컬럼이 없어 목록이
        //    stage·direction 으로 제목을 다시 만들기 때문이다 — 여기서 따로 만들면
        //    같은 알림인데 배너와 알림함의 제목이 달라진다.
        String title = AlertTitleResolver.resolve(AlertType.BEHAVIOR, null, stage, direction);
        AlertMessage message = AlertMessageFactory.behaviorTransition(
                title, direction == null ? null : direction.toDirection());

        // 🔴 밀리초로 자른다. alert.triggered_at 이 DATETIME(3) 이라 자르지 않으면 payload 에는
        //    나노초가 나가고 DB 는 반올림해서, FE 가 푸시와 목록을 맞춰 볼 때 값이 어긋난다.
        LocalDateTime triggeredAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);

        NotificationType type = level.abnormal()
                ? NotificationType.BEHAVIOR_ABNORMAL
                : NotificationType.BEHAVIOR_RECOVERED;

        // 🔴 배달과 payload 가 같은 값을 봐야 한다. 어긋나면 "A 를 껐는데 B 로 걸러져
        //    목록에만 남는" 상황이 생긴다. sensorType 이 null 이라 PushType 은 type 으로 정해진다.
        PushType pushType = PushType.of(type, null);

        // ① 기록 + 배달 — 한 트랜잭션이다. 설정을 끈 사람은 배달 행이 없어 목록·배지·푸시에서 함께 빠진다.
        Alert saved = alertRecorder.record(Alert.behavior(
                tankId, severityOf(level), stage, direction, message.body(), triggeredAt), pushType);

        // ② 상태 진전 — 전이할 때마다 조건 없이 갱신한다(발송 성공 여부를 따지지 않는다).
        //    v 는 null 이다. activity_level 을 넣고 싶어지지만 그건 척도가 아니라
        //    "직전 값" 으로 쓸 수 없다(Alert.behavior javadoc).
        judgeStateStore.writeBehavior(tankId, new JudgeState(
                null,
                level.name(),
                TIMESTAMP.format(triggeredAt.toInstant(ZoneOffset.UTC)),
                saved.getAlertId()));

        // ③ 발송 — 전이가 확인됐으므로 억제 창을 우회한다. 상태를 못 읽었으면 우회하지 않는다.
        //    대상을 배달 행에서 뽑으므로 ① 이 커밋된 뒤여야 한다.
        notifier.notifyDelivered(
                notification(tankId, saved.getAlertId(), triggeredAt.toInstant(ZoneOffset.UTC),
                        type, level, stage, direction, message),
                stateReadable);

        log.info("[behavior] 전이 발송 (tankId={} 직전={} 현재={} alertId={})",
                tankId, previous.map(JudgeState::sev).orElse("없음"), level, saved.getAlertId());
    }

    /**
     * 등급이 그대로일 때. <b>알림을 보내지 않고 만료만 미룬다.</b>
     *
     * <p>🔴 {@code touch} 가 없으면 이상이 <b>1시간을 넘기는 순간</b> Redis 키가 만료되고,
     * 다음 샘플이 "직전 없음 + 이상" 으로 읽혀 최초 발생으로 오판된다 — {@code alert} 행이
     * 하나 더 생기고 쿨타임까지 우회해 즉시 재발송된다. 같은 사건이 목록에 1시간마다 한 줄씩
     * 쌓인다({@code S15P11E205-189} 에서 센서 축이 실제로 겪은 일이다).
     *
     * <p>{@code write} 가 아니라 {@code touch} 인 이유 — {@link JudgeState} 는 <b>마지막 전이
     * 시점의 스냅샷</b>이어야 한다. 지속마다 덮으면 {@code at} 이 현재로 밀려 "언제부터
     * 이랬나" 를 잃는다.
     *
     * <p>정상이 지속될 때는 부르지 않는다. 키가 없는 상태에서 이상이 오면 어차피 발송하는
     * 것이 맞아서, 정상인 어항의 키를 붙잡아 둘 이유가 없다. TTL 은 Hash 키 단위라
     * 어항의 센서 상태까지 함께 연장된다 — 그게 원래 설계다.
     */
    private void sustain(long tankId, BehaviorLevel level) {
        if (!level.abnormal()) {
            return;
        }
        judgeStateStore.touch(tankId);
        log.debug("[behavior] 등급 유지 — 알림 없이 TTL 만 연장한다 (tankId={} 등급={})", tankId, level);
    }

    /**
     * 전이인가.
     *
     * <pre>
     * 직전 없음 + 이상   → 발송한다   유실 대응
     * 직전 없음 + 정상   → 무시한다   무조건 보내면 "정상 복귀" 가 뜬금없이 뜬다
     * 직전 있음          → 값이 다르면 발송한다
     * </pre>
     *
     * <p>{@code sev} 가 비어 있으면 없는 것과 같게 다룬다. 형식이 깨진 값 때문에
     * 판정이 멈추면 안 된다.
     */
    private boolean isTransition(Optional<JudgeState> previous, BehaviorLevel level) {
        return previous.map(JudgeState::sev)
                .filter(sev -> sev != null && !sev.isBlank())
                .map(sev -> !level.name().equals(sev))
                .orElseGet(level::abnormal);
    }

    /**
     * 표시 등급.
     *
     * <p>⚠️ <b>{@code LOW} 와 {@code HIGH} 를 같은 등급으로 둔다.</b> {@link BehaviorLevel} javadoc 은
     * 저활동이 폐사·질병 의심이라 과활동보다 급하다고 적고 있지만, <b>둘의 심각도를 가르는
     * 계약이 없다.</b> 없는 기준을 여기서 지어내면 그게 곧 새 기준선이 된다.
     * 나누기로 하면 이 메서드와 {@link #severityOf} 한 곳씩만 고치면 된다.
     */
    private Stage stageOf(BehaviorLevel level) {
        return level.abnormal() ? Stage.CAUTION : Stage.NORMAL;
    }

    /** 처리 긴급도. {@link #stageOf} 와 같은 이유로 {@code LOW}·{@code HIGH} 가 같다. */
    private Severity severityOf(BehaviorLevel level) {
        return level.abnormal() ? Severity.WARNING : Severity.INFO;
    }

    /**
     * 방향. <b>{@code NORMAL} 은 {@code null} 이다</b> — 해소에는 높낮이가 없다.
     *
     * <p>🔴 {@code activity_level} 로 방향을 만들지 마라. 그 값은 변환 기준이 미정이라
     * 절대값으로 높낮이를 정할 수 없고, AI 가 자세·궤적으로 판정했다면 활동량은 평범할 수도
     * 있다. 방향을 지어내면 사용자가 <b>반대 조치</b>를 한다 — 침묵보다 나쁘다.
     */
    private AlertDirection directionOf(BehaviorLevel level) {
        return switch (level) {
            case LOW -> AlertDirection.DOWN;
            case HIGH -> AlertDirection.UP;
            case NORMAL -> null;
        };
    }

    private AlertNotification notification(long tankId, Long alertId, Instant triggeredAt,
                                           NotificationType type, BehaviorLevel level,
                                           Stage stage, AlertDirection direction,
                                           AlertMessage message) {
        return AlertNotification.builder()
                .tankId(tankId)
                .alertId(alertId)
                .type(type)
                .severity(severityOf(level))
                .sensorType(null)   // 비전 결과다. 센서 축이 없다
                .triggeredAt(triggeredAt)
                .title(message.title())
                .body(message.body())
                .extra(extra(level, stage, direction))
                .build();
    }

    /**
     * 선택 필드.
     *
     * <p>공통 필드({@code type}·{@code tankId}·{@code severity}·{@code alertId})는
     * {@code AlertNotifier} 가 채운다. 여기서 넣지 않는다.
     *
     * <p>🚫 {@code value}·{@code unit} 을 넣지 않는다. 실을 수 있는 숫자가 {@code activity_level}
     * 뿐인데 그건 척도가 아니라, 보내면 FE 가 "활동량 7" 을 뜻 있는 값처럼 그린다.
     * 암모니아에서 서수(0~3)를 {@code value} 로 보내지 않기로 한 것과 같은 판단이다.
     *
     * @param level {@code grade} 로 싣는다. {@code stage}(4단계)로는 {@code LOW}/{@code HIGH} 가
     *              한 칸에 접혀 <b>어느 쪽 이상인지</b>를 FE 가 알 수 없다
     */
    private Map<String, String> extra(BehaviorLevel level, Stage stage, AlertDirection direction) {
        Map<String, String> extra = new HashMap<>();
        extra.put("stage", stage.name());
        extra.put("grade", level.name());
        if (direction != null) {
            extra.put("direction", direction.name());
        }
        return extra;
    }
}
