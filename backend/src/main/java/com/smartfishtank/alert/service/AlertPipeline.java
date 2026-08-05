package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.JudgeState;
import com.smartfishtank.alert.domain.Judgement;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.alert.domain.WaterGrade;
import com.smartfishtank.notification.dto.AlertMessage;
import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.AmmoniaGrade;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.service.AlertMessageFactory;
import com.smartfishtank.notification.service.AlertNotifier;
import com.smartfishtank.sensor.domain.TankLevelState;
import com.smartfishtank.sensor.entity.AmmoniaLevel;
import com.smartfishtank.sensor.entity.SensorReading;
import com.smartfishtank.sensor.entity.SensorType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 판정 → {@code alert} 행 생성 → 발송. <b>이 클래스가 {@code AlertNotifier} 의 유일한 호출자다.</b>
 *
 * <h2>전이 규칙 (2026-08-01 팀 결정)</h2>
 *
 * <pre>
 * 등급이 바뀌면        방향 상관없이 즉시 발송. 쿨타임 우회
 * 등급이 같고 이상     발송을 시도한다. 쿨타임 적용 → 창 주기마다 한 번 = <b>지속 알림</b>
 * 등급이 같고 정상     아무것도 하지 않는다
 * sev 는 전이할 때마다 갱신
 * </pre>
 *
 * <p>떨림 억제(완화만 쿨타임 · 발송 성공 시에만 갱신 · streak 카운터)는 <b>하지 않기로 했다.</b>
 * 데모 버전이라 단순화한 것이다. 되살리지 마라.
 *
 * <h2>수위·염도는 지속 알림을 보내지 않는다 (S15P11E205-258)</h2>
 *
 * <p>둘의 등급이 같은 {@link TankLevelState} 에서 나오고 그건 접점 두 개가 만드는 3값이라
 * <b>등급이 같으면 값도 글자까지 같다.</b> 창 주기마다 같은 문장을 다시 보내는 것은 정보가 0 이다.
 * 그래서 <b>등급이 바뀔 때만 1회</b> 나간다 — 근거는 {@link #continuedAlert} 에 있다.
 *
 * <p>연속값 센서(수온·pH)는 그대로다. 값이 계속 움직이므로 재알림에 정보가 있다.
 *
 * <p>⚠️ 한 사건에 <b>알림이 두 개</b> 나간다(수위·염도). 억제 키에 센서가 들어 있어 서로를
 * 삼키지 않는다 — {@code SensorJudge} javadoc 의 마지막 절에 근거가 있다.
 *
 * <p><b>유실 대응</b> — 직전 상태가 없으면 이상일 때만 발송한다. 무조건 보내면
 * 앱을 재시작할 때마다 "정상으로 돌아왔습니다" 가 뜬금없이 뜬다.
 *
 * <h2>왜 이벤트가 아니라 직접 호출인가</h2>
 *
 * <ul>
 *   <li>{@code @TransactionalEventListener(AFTER_COMMIT)} 는 <b>조용히 안 돈다.</b>
 *       {@code TelemetryService.handle()} 에는 트랜잭션이 없고({@code saveAll} 이 자기 트랜잭션을
 *       열고 닫고 나온다) 활성 트랜잭션이 없으면 리스너가 호출되지 않는다. 예외도 로그도 없다</li>
 *   <li>동기 {@code @EventListener} 는 같은 스레드·같은 실패 경로다. 간접 계층만 늘어난다</li>
 *   <li>{@code @Async} 는 <b>순서를 깬다.</b> 판정은 상태 기계라 샘플 순서에 의존한다 —
 *       5초 간격 두 샘플이 뒤집히면 {@code 주의→위험} 이 {@code 위험→주의} 로 읽힌다</li>
 * </ul>
 *
 * <h2>🔴 {@code @Transactional} 을 붙이지 마라</h2>
 *
 * 호출자가 Paho 콜백 스레드다. {@code TelemetryService} 가 같은 이유로 트랜잭션을 금지하고
 * 그 사고 재현을 코드에 적어 뒀다 — 잡은 예외가 커밋 시점에 {@code UnexpectedRollbackException}
 * 으로 되살아나 콜백 밖으로 나가고, Paho 가 연결을 끊어 그 뒤로 아무것도 안 들어온다.
 * {@code alertRepository.save()} 자체 트랜잭션으로 충분하다.
 *
 * <h2>부작용의 순서</h2>
 *
 * <pre>
 * ① alert INSERT   기록이 먼저다. 이게 남으면 -189 목록에서 사라지지 않는다
 *   + 배달         alert_delivery fan-out. ① 과 <b>한 트랜잭션</b>이다(AlertRecorder)
 * ② Redis 갱신     상태를 진전시켜 같은 전이가 반복되지 않게 한다
 * ③ 발송           최선 노력. AlertNotifier 가 자기 예외를 삼킨다
 * </pre>
 *
 * ③ 이 실패해도 ①② 는 남는다 — 푸시 한 건을 잃는 쪽이 5초마다 재시도하는 폭탄보다 낫다.
 *
 * <h2>누가 받는가 — {@code -253} 이후</h2>
 *
 * 전이 알림은 {@code alert_delivery} 에 배달 행을 만들고({@link AlertRecorder}),
 * 푸시 대상도 <b>그 배달 행에서</b> 뽑는다({@code AlertNotifier.notifyDelivered}).
 * 알림 설정을 끈 사람은 배달 행이 없어 목록·배지·푸시에서 함께 빠진다 —
 * 판단이 한 곳이라 셋이 어긋날 수 없다.
 *
 * <p>지속 알림({@link #continuedAlert})만 예외다. {@code alert} 행을 만들지 않아
 * 배달 행도 없어서 <b>기존 발송 경로를 그대로</b> 쓴다({@code notifyTankMembers}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlertPipeline {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ISO_INSTANT;

    private final SpeciesThresholdResolver thresholdResolver;
    private final SensorJudge sensorJudge;
    private final JudgeStateStore judgeStateStore;
    private final AlertRecorder alertRecorder;
    private final AlertNotifier notifier;

    /**
     * telemetry 한 건이 만든 센서 행들을 판정한다.
     *
     * <p>🔴 <b>예외를 밖으로 내보내지 않는다.</b> 호출자가 Paho 콜백이라 여기서 새어 나가면
     * MQTT 연결이 끊기고 telemetry 수신 자체가 멈춘다. 알림은 저장에 딸린 부가 작업이다.
     *
     * @param rows {@code TelemetryMapper} 가 만든 행들. <b>{@code null} 센서는 이미 빠져 있다</b> —
     *             그래서 {@code TelemetryPayload} 가 아니라 이걸 받는다
     */
    public void process(long tankId, List<SensorReading> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }

        try {
            Map<SensorType, ThresholdBand> bands = thresholdResolver.resolve(tankId);

            // 🔴 염도 등급의 출처다. 도감으로 재지 않으므로 이것 없이는 염도를 판정할 수 없다.
            //    같은 배치에서 뽑는 이유는 두 가지다 —
            //    ① 염도 행에는 등급이 안 적혀 있다(status='DERIVED'). 값에서 되돌리려면
            //       기준 염도가 필요하고, 그러면 5초마다 tank_setting 을 한 번 더 읽는다.
            //    ② 두 행의 생성 조건이 같다. TelemetryMapper 는 접점 두 개가 모두 있을 때만
            //       WATER_LEVEL 행을 만들고, 염도 행은 거기에 기준값 조건이 하나 더 붙는다 —
            //       즉 염도 행이 있으면 수위 행은 반드시 있다.
            TankLevelState levelState = levelStateOf(rows);

            for (SensorReading reading : rows) {
                if (!notifiable(reading.getSensorType())) {
                    continue;
                }
                // 한 센서가 터져도 나머지 센서는 판정해야 한다.
                // 수온 판정이 실패했다고 암모니아 경보까지 사라지면 안 된다.
                try {
                    processOne(tankId, reading, bands, levelState);
                } catch (RuntimeException e) {
                    log.error("[alert] 센서 판정 실패 (tankId={} sensor={})",
                            tankId, reading.getSensorType(), e);
                }
            }
        } catch (RuntimeException e) {
            log.error("[alert] 판정 파이프라인 실패 (tankId={})", tankId, e);
        }
    }

    /**
     * 이 센서로 알림을 내보내는가.
     *
     * <h2>🔴 수위는 알리지 않는다 (S15P11E205-271 · 사용자 결정 2026-08-05)</h2>
     *
     * <p>수위와 염도는 <b>같은 사건의 원인과 결과</b>다. 염도가 수위에서 역산한 파생값이라
     * ({@code SalinityCalculator}) 두 등급이 정의상 항상 함께 움직이고, 그래서 물이 한 번
     * 줄 때마다 <b>알림이 두 개</b> 나갔다. 사용자에게는 같은 말을 두 번 하는 것이다.
     *
     * <p>둘 중 <b>염도를 남긴다.</b> 사용자가 조치를 정하는 근거가 농도이고, 수위는 그 농도가
     * 왜 올랐는지를 설명하는 중간 단계다. 문구도 이미 그렇게 짝지어져 있었다 —
     * {@code "수위 하락 주의"}(원인) / {@code "염도 상승 주의"}(결과).
     *
     * <p>⚠️ <b>판정 자체를 끄는 것이 아니다.</b> {@code levelStateOf} 는 그대로 돌고
     * {@code sensor_reading} 의 WATER_LEVEL 행도 그대로 쌓인다 — 그 등급이 <b>염도 판정의
     * 유일한 입력</b>이라 여기서 끊으면 염도까지 함께 사라진다. 끊는 것은 알림뿐이다.
     * 화면·그래프의 수위 표시도 영향받지 않는다(조회 API 는 이 파이프라인을 지나지 않는다).
     *
     * <p>{@code FRESHWATER_LEVEL}(보충통 잔량)도 함께 막는다. 지금도 {@code SensorJudge} 가
     * 도감 범위 부재로 판정하지 않아 실질적으로 알림이 없지만, <b>여기서 명시하지 않으면
     * 나중에 그쪽에 범위가 생기는 순간 조용히 알림이 되살아난다.</b> 저수위 자동 보충은
     * 펌웨어가 알아서 돌리는 동작이라 사용자에게 알릴 사건이 아니다.
     *
     * <p>🔴 알림 설정의 {@code lowWaterRefill} 토글이 이 두 센서를 덮고 있었다
     * ({@code PushType.WATER_LEVEL}). 이제 그 토글은 <b>켜도 나갈 알림이 없다</b> —
     * FE 설정 목록에서 항목을 뺐고, 계약 키는 남겨 뒀다(제거하면 PUT 이 400 이 된다).
     */
    private boolean notifiable(SensorType sensorType) {
        return sensorType != SensorType.WATER_LEVEL
                && sensorType != SensorType.FRESHWATER_LEVEL;
    }

    /**
     * 이 배치의 수위 등급. 수위 행이 없거나 코드를 못 읽으면 {@code null} 이다.
     *
     * <p>{@code null} 이면 염도가 판정되지 않는다 — 도감으로 대신 재면 수위와 다른 등급이
     * 나와 두 알림이 서로 다른 말을 한다({@code SensorJudge} javadoc).
     *
     * <p>🔴 <b>{@link #notifiable} 이 수위 알림을 막아도 이 메서드는 계속 돈다.</b>
     * 막는 것은 "수위로 알림을 내보내는 것" 이지 "수위를 읽는 것" 이 아니다.
     * 여기까지 끊으면 염도 판정의 입력이 사라져 염도 알림도 함께 죽는다.
     */
    private TankLevelState levelStateOf(List<SensorReading> rows) {
        for (SensorReading row : rows) {
            if (row.getSensorType() == SensorType.WATER_LEVEL) {
                return TankLevelState.ofLevelCode(row.getValue());
            }
        }
        return null;
    }

    private void processOne(long tankId, SensorReading reading, Map<SensorType, ThresholdBand> bands,
                            TankLevelState levelState) {
        Optional<Judgement> judged = sensorJudge.judge(reading, bands, levelState);
        if (judged.isEmpty()) {
            return;   // 판정 대상이 아니다
        }
        Judgement judgement = judged.get();
        SensorType sensorType = judgement.sensorType();

        // 상태를 "못 읽은 것" 과 "없는 것" 은 다르다.
        //   없다  = 최초이거나 TTL 만료 → 유실 대응 규칙대로 판단한다
        //   못 읽음 = Redis 장애 → 매 샘플이 "최초" 로 보여 5초마다 알림이 나갈 수 있다.
        //            그때는 쿨타임 우회를 포기해 억제기를 2차 방어선으로 남긴다.
        Optional<JudgeState> previous;
        boolean stateReadable = true;
        try {
            previous = judgeStateStore.read(tankId, sensorType);
        } catch (RuntimeException e) {
            log.warn("[alert] 판정 상태를 읽지 못했다 — 쿨타임 우회 없이 진행한다 (tankId={} sensor={})",
                    tankId, sensorType, e);
            previous = Optional.empty();
            stateReadable = false;
        }

        // 🔴 직전 단계가 문구를 가른다(S15P11E205-241).
        //    정상에서 튄 것과 주의에서 올라온 것은 같은 위험이라도 다른 문장이어야 한다.
        //    Redis 에 상태가 없으면(최초·TTL 만료·장애) 처음 벗어난 것으로 다룬다 —
        //    방향까지 담은 쪽이 정보가 많아 덜 잃는다.
        Stage prevStage = previousStage(previous, judgement);

        if (!isTransition(previous, judgement)) {
            continuedAlert(tankId, previous, judgement);
            return;
        }

        AlertMessage message = message(judgement, prevStage);

        // 🔴 밀리초로 자른다. alert.triggered_at 이 DATETIME(3) 이라 DB 는 밀리초까지만 담는데,
        //    자르지 않으면 payload 에는 나노초가 그대로 나가 두 값이 어긋난다.
        //      payload  2026-08-01T08:56:04.624899044Z
        //      DB       2026-08-01T08:56:04.625Z          ← MySQL 이 반올림까지 한다
        //    -189 목록 API 가 같은 이름·같은 의미로 이 값을 내려주기로 했으므로,
        //    FE 가 푸시와 목록을 맞춰 볼 때 같은 문자열이어야 한다.
        LocalDateTime triggeredAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);

        // 🔴 발송 대상을 고를 때 쓰는 값과 반드시 같아야 해서 여기서 한 번 정한다.
        //    배달(alert_delivery)과 payload 의 data.type 이 같은 값을 봐야
        //    "A 알림을 껐는데 B 로 걸러져서 목록에만 남는" 상황이 생기지 않는다.
        //    sensorType 이 있으므로 PushType.of 는 NotificationType 을 보지 않는다.
        com.smartfishtank.notification.entity.SensorType pushSensorType =
                SensorTypeBridge.toNotification(sensorType);
        PushType pushType = PushType.of(
                judgement.abnormal()
                        ? NotificationType.SENSOR_ABNORMAL
                        : NotificationType.SENSOR_RECOVERED,
                pushSensorType);

        // ① 기록 + 배달 — 한 트랜잭션이다(AlertRecorder javadoc).
        //    설정을 끈 사람에게는 배달 행이 생기지 않고, 그래서 목록에도 배지에도 안 잡힌다.
        Alert saved = alertRecorder.record(Alert.waterQuality(
                tankId,
                pushSensorType,
                judgement.severity(),
                judgement.stage(),
                AlertDirection.of(judgement.direction()),
                message.body(),
                triggeredAt,
                judgement.measuredValue(),
                judgement.measuredAt()), pushType);

        // ② 상태 진전 — 전이할 때마다 조건 없이 갱신한다(발송 성공 여부를 따지지 않는다).
        //    alertId 를 함께 남기는 이유는 지속 알림이 이 id 를 재사용하기 때문이다.
        judgeStateStore.write(tankId, sensorType, new JudgeState(
                judgement.measuredValue(),
                judgement.grade(),
                TIMESTAMP.format(triggeredAt.toInstant(ZoneOffset.UTC)),
                saved.getAlertId()));

        // ③ 발송 — 등급이 바뀌었으므로 쿨타임을 우회한다.
        //    억제기 키에 severity 가 없어서 우회하지 않으면 수질 창에 악화 전이가 막힌다.
        //
        //    🔴 대상을 배달 행에서 뽑는다(notifyDelivered). 배달된 사람 = 푸시 받는 사람이라
        //    정의상 어긋날 수 없다. ① 이 커밋된 뒤라 배달 행이 보인다 —
        //    같은 트랜잭션 안에서 부르면 0명이 된다(AlertRecorder javadoc).
        notifier.notifyDelivered(
                notification(tankId, saved.getAlertId(), triggeredAt.toInstant(ZoneOffset.UTC),
                        judgement, message),
                stateReadable);

        log.info("[alert] 전이 발송 (tankId={} sensor={} 직전={} 현재={} alertId={})",
                tankId, sensorType, previous.map(JudgeState::sev).orElse("없음"),
                judgement.grade(), saved.getAlertId());
    }

    /**
     * 지속 알림 — 등급이 그대로여도 이상이면 다시 알린다.
     *
     * <p><b>주기를 정하는 새 로직이 없다.</b> 그 일은 이미 있는 억제 창이 한다
     * ({@code fcm.dedup.sensor-window-minutes}, <b>현재 기본 3분 — 발표 시연용</b>이고
     * 발표 후 운영 기준으로 올린다). {@code bypassCooldown=false} 로
     * 넘기면 창이 지나기 전에는 {@code AlertNotifier} 가 조용히 막고, 창이 지나면 통과한다.
     * 그 통과가 곧 "아직 위험합니다" 다. 별도 타이머도 스케줄러도 필요 없다.
     *
     * <p>정상일 때는 부르지 않는다. 그러면 "정상입니다" 가 10분마다 오게 된다.
     *
     * <h2>여기서는 {@code alert} 행을 만들지 않는다 — 대신 직전 행의 id 를 재사용한다</h2>
     *
     * {@code alert} 행은 <b>전이의 기록</b>이다. 지속 알림마다 행을 만들면 5초 주기라
     * 행이 폭증하고, 같은 사건이 목록에 여러 줄로 보여 <b>사용자가 상황이 악화된 것으로
     * 오해한다.</b>
     *
     * <p>그렇다고 {@code alertId} 없이 보내면 그 푸시를 눌러도 상세로 갈 수 없다.
     * 그래서 전이 때 {@link JudgeState} 에 저장해 둔 id 를 그대로 쓴다 —
     * 행은 전이마다 하나, 목록은 한 줄, 어느 푸시를 눌러도 같은 상세 화면이다.
     *
     * <p>상태가 없거나 Redis 를 못 읽었으면 id 도 없다. 그때는 {@code alertId} 없이 보낸다
     * ({@code AlertNotifier} 가 {@code null} 키를 생략한다).
     *
     * <h2>다만 상태의 TTL 은 여기서 민다</h2>
     *
     * 그러지 않으면 위 문장이 <b>1시간을 넘기는 순간 거짓이 된다</b> — 키가 만료돼 다음 샘플이
     * 최초 발생으로 오판되고, 행이 하나 더 생겨 목록에 같은 사건이 두 줄로 보인다.
     * {@code JudgeStateStore#touch} 참고. (S15P11E205-189, 2026-08-01 실증)
     *
     * <h2>{@code last_alert_at} 은 건드리지 않는다</h2>
     *
     * 갱신하려면 <b>실제로 발송됐는지</b>를 알아야 하는데 {@code notifyTankMembers} 가
     * {@code void} 라 알 수 없다. 발송 여부와 무관하게 갱신하면 5초마다 UPDATE 가 나가고
     * 값도 거짓이 된다. 지금은 {@code triggered_at} 사본으로 두고 {@code -189} 에서 다시 본다.
     */
    private void continuedAlert(long tankId, Optional<JudgeState> previous, Judgement judgement) {
        if (!judgement.abnormal()) {
            return;
        }

        // 🔴 상태의 만료를 미룬다. 이게 없으면 등급 변화 없이 1시간이 지날 때 키가 사라지고,
        //    다음 샘플이 "직전 없음" 으로 읽혀 최초 발생으로 오판된다 — alert 행이 하나 더
        //    생기고 쿨타임까지 우회해 즉시 재발송된다(2026-08-01 실증, S15P11E205-189).
        //    write() 가 아니라 touch() 인 이유는 JudgeState.v 가 "마지막 전이 시점의
        //    스냅샷" 이어야 하기 때문이다. 자세한 근거는 JudgeStateStore#touch 에 있다.
        //
        //    정상이 지속될 때는 부르지 않는다(위 abnormal 검사). 키가 없는 상태에서 이상이
        //    오면 어차피 발송하는 것이 맞아서, 정상 어항의 키를 붙잡아 둘 이유가 없다.
        //
        //    발송보다 앞이다. 이 클래스의 부작용 순서 원칙(① 기록 ② 상태 ③ 발송)과 같다 —
        //    상태 연장이 발송 성공 여부에 매달리면 안 된다.
        judgeStateStore.touch(tankId);

        // 🔴 수위는 여기서 끝난다 — 등급이 바뀔 때만 1회다(S15P11E205-258).
        //
        //    연속값 센서의 "아직 위험합니다" 는 값이 움직이므로 재알림에 정보가 있다.
        //    수위는 접점 두 개가 만드는 3값이라 <b>등급이 그대로면 문장이 글자까지 똑같다.</b>
        //    5초 주기로 같은 말을 반복하는 것은 정보가 0 이고, 사용자는 그걸 알림 끄기로 답한다.
        //
        //    지속 알림은 measuredValue 로 "지금 26.4 입니다" 를 만드는데 수위는 그 값이
        //    null 이라(등급 코드를 값으로 내보내지 않는다) 문장을 만들 재료도 없다.
        //
        //    touch 보다 뒤인 것이 중요하다. TTL 연장을 건너뛰면 1시간 뒤 키가 만료돼
        //    다음 샘플이 "최초 발생" 으로 읽히고, 끄려던 알림이 1시간마다 되살아난다.
        //    염도도 같다 — 등급이 수위에서 오므로 등급이 그대로면 값도 글자까지 같다.
        if (judgement.sensorType() == SensorType.WATER_LEVEL
                || judgement.sensorType() == SensorType.SALINITY) {
            log.debug("[alert] 등급 유지 — 지속 알림을 보내지 않는다 (tankId={} sensor={} 등급={})",
                    tankId, judgement.sensorType(), judgement.grade());
            return;
        }

        Long alertId = previous.map(JudgeState::alertId).orElse(null);

        // 행이 없으니 행의 시각도 없다. 지금이 이 알림이 나가는 시각이다.
        // 전이 알림과 같은 정밀도(밀리초)로 맞춘다 — FE 가 두 종류를 같은 형식으로 받아야 한다.
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        // "30분 동안 이어지고 있어요" 의 30 이다. 기준점은 마지막 전이 시각이고,
        // JudgeState.at 이 그 스냅샷이다(지속 알림은 touch 만 하고 at 을 갱신하지 않는다).
        AlertMessage message = AlertMessageFactory.sustained(
                SensorTypeBridge.toNotification(judgement.sensorType()),
                judgement.stage().toAlertStage(),
                judgement.measuredValue(),
                sustainedMinutes(previous, now));

        notifier.notifyTankMembers(notification(tankId, alertId, now, judgement, message), false);
    }

    /**
     * 마지막 전이부터 지금까지 몇 분이 지났는가.
     *
     * <p>0 을 돌려주지 않는다 — "0분 동안 이어지고 있어요" 는 말이 되지 않는다.
     * 억제 창이 최소 몇 분은 막아 주므로 실제로 0 이 나오는 일은 드물지만,
     * 상태를 못 읽었거나 시계가 흔들리면 나올 수 있어 바닥을 1 로 둔다.
     *
     * <p>파싱이 실패하면 1 로 떨어뜨린다. 여기서 예외를 던지면 <b>알림 자체가 사라진다</b> —
     * 문구의 숫자 하나 때문에 경보를 잃는 것은 균형이 맞지 않는다.
     */
    private long sustainedMinutes(Optional<JudgeState> previous, Instant now) {
        return previous.map(JudgeState::at)
                .filter(at -> at != null && !at.isBlank())
                .map(at -> {
                    try {
                        long minutes = Duration.between(Instant.parse(at), now).toMinutes();
                        return Math.max(1L, minutes);
                    } catch (RuntimeException e) {
                        log.warn("[alert] 지속 시간을 계산할 수 없다 — 1분으로 둔다: {}", at);
                        return 1L;
                    }
                })
                .orElse(1L);
    }

    /**
     * 전이인가.
     *
     * <pre>
     * 직전 없음 + 이상   → 발송한다   (유실 대응)
     * 직전 없음 + 정상   → 무시한다   무조건 보내면 "정상 복귀" 가 뜬금없이 뜬다
     * 직전 있음          → 등급이 다르면 발송한다. 방향은 가리지 않는다
     * </pre>
     */
    private boolean isTransition(Optional<JudgeState> previous, Judgement judgement) {
        return previous
                .map(state -> !judgement.grade().equals(state.sev()))
                .orElseGet(judgement::abnormal);
    }

    // ================================================================ 문구·payload

    /**
     * 전이 종류에 맞는 문구를 고른다(S15P11E205-241).
     *
     * <pre>
     *   이상 → 정상            recovered   수온 정상 회복
     *   정상 → 이상            entered     수온 상승 위험   ← 방향과 조치 안내가 여기에만
     *   이상 → 다른 이상        changed     수온 위험
     * </pre>
     *
     * <p>{@code prevStage} 가 {@code null} 이면 처음 벗어난 것으로 다룬다. Redis 에 상태가
     * 없다는 뜻인데(최초·TTL 만료·장애), 그때는 방향과 조치까지 담은 쪽이 정보가 많아 덜 잃는다.
     */
    private AlertMessage message(Judgement judgement, Stage prevStage) {
        com.smartfishtank.notification.entity.SensorType sensorType =
                SensorTypeBridge.toNotification(judgement.sensorType());

        if (!judgement.abnormal()) {
            return AlertMessageFactory.recovered(sensorType, judgement.measuredValue());
        }

        if (prevStage != null && prevStage != Stage.NORMAL) {
            return AlertMessageFactory.changed(
                    sensorType, prevStage.toAlertStage(),
                    judgement.stage().toAlertStage(), judgement.measuredValue());
        }

        // 문구에 싣는 "정상 범위" 는 여유폭이 아니라 도감 범위다 — 사용자가 맞춰야 할 목표값이다.
        // 등급형(암모니아)은 band 가 null 이라 범위 절이 통째로 빠진다.
        ThresholdBand band = judgement.band();
        return AlertMessageFactory.entered(
                sensorType,
                judgement.stage().toAlertStage(),
                judgement.direction(),
                judgement.measuredValue(),
                band == null ? null : band.normalMin(),
                band == null ? null : band.normalMax());
    }

    /**
     * Redis 에 남은 직전 등급을 표시 단계로 되돌린다.
     *
     * <p>{@code JudgeState.sev} 에는 판정 등급의 이름이 들어 있다 — 범위형이면
     * {@code WaterGrade}, 암모니아면 {@code AmmoniaLevel} 이다. 둘은 값 집합이 달라
     * 센서로 갈라야 한다.
     *
     * <p>모르는 값이면 {@code null} 을 돌려 "처음 벗어난 것" 으로 다룬다. 여기서 던지면
     * 문구 하나 때문에 경보가 통째로 사라진다.
     *
     * <p>🔴 <b>수위·염도는 {@code sev} 가 {@code WaterGrade} 이름이 아니다.</b> 거기 들어 있는 것은
     * {@link TankLevelState} 이름({@code NORMAL}·{@code CAUTION}·{@code DANGER})이라
     * {@code WaterGrade.valueOf("CAUTION")} 이 실패한다. 그쪽 enum 이 {@code grade()} 로
     * 변환을 들고 있으므로 그것을 태운다 — 매핑을 여기 다시 쓰지 않는다.
     */
    private Stage previousStage(Optional<JudgeState> previous, Judgement judgement) {
        SensorType sensorType = judgement.sensorType();

        if (sensorType == SensorType.WATER_LEVEL || sensorType == SensorType.SALINITY) {
            return previous.map(JudgeState::sev)
                    .filter(sev -> sev != null && !sev.isBlank())
                    .map(sev -> {
                        try {
                            return TankLevelState.valueOf(sev).stage();
                        } catch (IllegalArgumentException e) {
                            log.warn("[alert] 알 수 없는 직전 등급 — 최초 발생으로 다룬다 (sensor={} sev={})",
                                    sensorType, sev);
                            return null;
                        }
                    })
                    .orElse(null);
        }

        return previous.map(JudgeState::sev)
                .filter(sev -> sev != null && !sev.isBlank())
                .map(sev -> {
                    try {
                        return sensorType == SensorType.AMMONIA
                                ? Stage.of(AmmoniaGrade.valueOf(AmmoniaLevel.valueOf(sev).name()))
                                : Stage.of(WaterGrade.valueOf(sev));
                    } catch (IllegalArgumentException e) {
                        log.warn("[alert] 알 수 없는 직전 등급 — 최초 발생으로 다룬다 (sensor={} sev={})",
                                sensorType, sev);
                        return null;
                    }
                })
                .orElse(null);
    }

    /**
     * @param alertId     지속 알림에는 대응하는 행이 없어 {@code null} 이다
     * @param triggeredAt 판정 시각(서버). 측정 시각을 쓰지 않는 이유는 {@code AlertNotifier}
     *                    의 payload 주석에 있다 — Pico 가 +9시간 미래를 보낸다
     */
    private AlertNotification notification(long tankId, Long alertId, Instant triggeredAt,
                                           Judgement judgement, AlertMessage message) {
        com.smartfishtank.notification.entity.SensorType sensorType =
                SensorTypeBridge.toNotification(judgement.sensorType());

        return AlertNotification.builder()
                .tankId(tankId)
                .alertId(alertId)
                .type(judgement.abnormal()
                        ? NotificationType.SENSOR_ABNORMAL
                        : NotificationType.SENSOR_RECOVERED)
                .severity(judgement.severity())
                .sensorType(sensorType)
                .triggeredAt(triggeredAt)
                .title(message.title())
                .body(message.body())
                .extra(extra(judgement, sensorType))
                .build();
    }

    /**
     * 센서별 선택 필드.
     *
     * <p>공통 필드({@code type}·{@code tankId}·{@code severity}·{@code alertId}·
     * {@code sensorType}·{@code measuredAt})는 {@code AlertNotifier} 가 채운다. 여기서 넣지 않는다.
     *
     * <h2>{@code unit} 은 표시용 기호다 — {@code "C"} 가 아니라 {@code "℃"}</h2>
     *
     * payload 는 <b>표시 계약</b>이다. FE 가 목록에 그대로 붙이므로 사람이 읽는 기호를 보낸다.
     * {@code sensor_reading.unit}({@code "C"})은 저장용 기계값이라 여기 쓰지 않는다.
     * (2026-08-01 FE 알림 요청서로 확정. 이전에 {@code "C"} 로 정했던 것은 철회됐다.)
     *
     * <p>⚠️ pH·암모니아의 {@code unitSymbol()} 은 <b>빈 문자열</b>이다 — 단위가 없는 값이라서다.
     * 키를 지우지 않고 빈 문자열 그대로 보낸다. 키가 있다 없다 하면 FE 가 그것부터 분기해야 한다.
     *
     * <h2>{@code direction} 은 {@code UP}/{@code DOWN} 이다</h2>
     *
     * 내부 어휘 {@code ABOVE}/{@code BELOW} 를 그대로 내보내지 않는다. 계약을 구현 어휘에
     * 묶으면 내부 이름을 바꾸는 순간 앱의 분기가 조용히 실패한다.
     *
     * <h2>암모니아에는 {@code value}·{@code unit} 을 넣지 않는다</h2>
     *
     * {@code sensor_reading} 의 암모니아 값은 서수(0~3)이고 단위는 {@code "LEVEL"} 이다.
     * 그대로 실으면 FE 는 {@code value=2 · unit=LEVEL} 을 받는다 — 화면에 띄울 숫자가 아니다.
     * 기준 농도(0.2ppm)를 대신 넣는 것도 안 된다. <b>측정한 적 없는 숫자를 {@code value} 라는
     * 이름으로 보내는 것</b>이라, {@code null} 을 {@code 0.0} 으로 채워 "수온 0도" 를 만드는 것과
     * 같은 종류의 거짓말이 된다. 등급은 {@code grade} 와 {@code stage} 로 보낸다.
     */
    private Map<String, String> extra(Judgement judgement,
                                      com.smartfishtank.notification.entity.SensorType sensorType) {
        Map<String, String> extra = new HashMap<>();

        // 표시 등급은 센서를 가리지 않고 항상 싣는다. severity 로는 암모니아 4단계가 접힌다.
        extra.put("stage", judgement.stage().name());

        if (judgement.sensorType() == SensorType.AMMONIA) {
            extra.put("grade", judgement.grade());
            return extra;
        }

        extra.put("value", num(judgement.measuredValue(), sensorType.scale()));
        extra.put("unit", sensorType.unitSymbol());

        AlertDirection direction = AlertDirection.of(judgement.direction());
        if (direction != null) {
            extra.put("direction", direction.name());
        }

        ThresholdBand band = judgement.band();
        if (band != null) {
            extra.put("thresholdMin", num(band.normalMin(), sensorType.scale()));
            extra.put("thresholdMax", num(band.normalMax(), sensorType.scale()));
        }
        return extra;
    }

    /**
     * 소수 자리수를 센서마다 고정한다. {@code DECIMAL(10,4)} 를 그대로 문자열로 만들면
     * {@code "28.0000"} 이 되어 FE 가 다시 자르는 일이 생긴다.
     */
    private String num(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }
}
