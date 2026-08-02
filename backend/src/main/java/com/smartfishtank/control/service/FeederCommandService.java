package com.smartfishtank.control.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.control.dto.FeedResult;
import com.smartfishtank.control.dto.FeederCommandMessage;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.control.entity.DeviceCommand;
import com.smartfishtank.control.entity.DispatchStatus;
import com.smartfishtank.control.repository.ActuatorRepository;
import com.smartfishtank.control.repository.DeviceCommandRepository;
import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.mqtt.MqttClientManager;
import com.smartfishtank.mqtt.MqttTopics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * 수동 급여 명령 발행 — {@code smartfishtank/e205/commands/feeder}.
 *
 * <p>🔴 <b>백엔드 최초의 프로덕션 MQTT 발행이다.</b> 지금까지 백엔드는 구독만 했고
 * {@code MqttClientManager.publish} 를 부르는 프로덕션 코드가 0건이었다.
 * 즉 이 경로는 <b>실기로 검증된 적이 없다.</b> 로컬 브로커 왕복 확인이 필수다.
 *
 * <p>⚠️ 순환 의존은 생기지 않는다. {@code MqttClientManager} 는 수신을
 * {@code FeederInboundService} 에 넘기고, 발행은 이 클래스가 {@code MqttClientManager} 를 부른다.
 * 방향이 어긋나 고리가 닫히지 않는다({@code MqttClientManager.java:32-33} 의 경고는
 * 한 클래스가 발행과 수신을 겸할 때 성립한다).
 *
 * <p>🔴 <b>이 클래스에 {@code @Transactional} 을 붙이지 마라.</b> 트랜잭션 안에서 MQTT 발행을 하면
 * 발행이 성공한 뒤 커밋이 실패했을 때 <b>사료는 나갔는데 기록이 없는</b> 상태가 된다.
 * 저장과 발행은 별개 시스템이라 하나의 트랜잭션으로 묶을 수 없다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FeederCommandService {

    private static final long TANK_ID = 1L;
    private static final DateTimeFormatter ISO_KST =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private final MqttClientManager mqttClientManager;
    private final ObjectMapper objectMapper;
    private final ActuatorRepository actuatorRepository;
    private final DeviceCommandRepository deviceCommandRepository;
    private final FeedAmountConverter feedAmountConverter;

    /**
     * 지금 급여한다.
     *
     * <p><b>저장 → 발행 → 상태 갱신</b> 순서다. 반대로 하면 "사료는 나갔는데 기록이 없는" 상태가
     * 가능한데 그건 <b>영영 관측되지 않는다.</b> 반대 방향(기록은 있고 발행 실패)은
     * {@code dispatch_status} 로 드러난다. <b>관측 가능한 잘못이 관측 불가능한 잘못보다 낫다.</b>
     * 게다가 payload 에 {@code commandId} 가 들어가야 해서 순서가 강제되기도 한다.
     *
     * @param tankId  어항. 현재는 1 만 유효하다
     * @param issuedBy 누른 사람. {@code device_command.issued_by} 가 NOT NULL 이라 필수다
     * @param amountG 급여량(그램). {@code null} 이면 서버 기본값(0.5g — 임의값)
     * @throws BusinessException 급여기 행이 없으면 {@code ACTUATOR_NOT_FOUND}
     */
    public FeedResult feedNow(Long tankId, Long issuedBy, BigDecimal amountG) {
        Actuator feeder = actuatorRepository.findByTankIdAndType(tankId, ActuatorType.FEEDER)
                .orElseThrow(() -> new BusinessException(ErrorCode.ACTUATOR_NOT_FOUND));

        BigDecimal requested = amountG != null ? amountG : feedAmountConverter.defaultAmountG();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        // 🔴 계수가 없으면 발행하지 않는다.
        // durationSec 없는 명령을 보내면 급여기가 무엇을 할지 알 수 없다 — 0초일 수도, 무한일 수도 있다.
        // feed_g_per_sec 이 NULL 인 동안(HW 실측 대기) 이 경로는 항상 여기서 끝난다.
        // 버그가 아니라 정직한 미완성이다. 실측값이 오면 그날부터 자동으로 흐른다.
        Optional<BigDecimal> durationSec =
                feedAmountConverter.toDurationSec(requested, feeder.getFeedGPerSec());
        if (durationSec.isEmpty()) {
            String reason = "급여량 환산 계수(feed_g_per_sec)가 없어 명령을 만들 수 없습니다";
            DeviceCommand rejected = deviceCommandRepository.save(
                    DeviceCommand.rejectedFeed(tankId, feeder.getActuatorId(), issuedBy, reason, now));
            log.warn("[feeder] 급여 거부 commandId={} amountG={} — {}",
                    rejected.getCommandId(), requested, reason);
            return FeedResult.rejected(rejected.getCommandId(), reason);
        }

        DeviceCommand command = deviceCommandRepository.save(
                DeviceCommand.pendingFeed(tankId, feeder.getActuatorId(), issuedBy, now));

        DispatchStatus dispatched = publish(command.getCommandId(), durationSec.get());
        deviceCommandRepository.updateDispatchStatus(command.getCommandId(), dispatched);

        return FeedResult.dispatched(command.getCommandId(), dispatched, requested, durationSec.get());
    }

    /**
     * 실제 발행. <b>예외를 세 갈래로 나눈다</b> — 이게 이 클래스에서 가장 미묘한 판단이다.
     *
     * <p>{@code MqttClientManager.java:83} 이 {@code automaticReconnect=true} 이고
     * {@code :144} 가 QoS 1(at-least-once)이다. 따라서 <b>예외가 났다고 해서 메시지가 안 나갔다는
     * 보장이 없다.</b> 타임아웃인데 브로커에는 이미 도착했을 수 있다.
     * 그걸 {@code FAILED} 로 적으면 <b>DB 는 실패라는데 사료는 나온</b> 상태가 된다.
     *
     * <pre>
     * 정상 반환                      SENT     PUBACK 까지 받았다
     * CLIENT_NOT_CONNECTED(32104)   FAILED   연결이 없었다. 확실히 안 나갔다
     * 그 외 MqttException            PENDING  모른다. 나갔을 수도 있다
     * </pre>
     *
     * <p>최종 판정은 {@code commands/result} 가 한다 — <b>Publish 성공 ≠ 실행 성공</b>.
     */
    private DispatchStatus publish(Long commandId, BigDecimal durationSec) {
        String issuedAt = ZonedDateTime.now(ZoneOffset.ofHours(9)).format(ISO_KST);
        String json;
        try {
            json = objectMapper.writeValueAsString(
                    FeederCommandMessage.feedNow(commandId, durationSec, issuedAt));
        } catch (JsonProcessingException e) {
            // record 직렬화라 현실적으로 나지 않지만, 나면 발행 자체를 못 했으므로 확실한 실패다.
            log.error("[feeder] 명령 직렬화 실패 commandId={}", commandId, e);
            return DispatchStatus.FAILED;
        }

        try {
            // retain=false — 걸면 재접속한 기기가 옛 FEED_NOW 를 다시 받아 유령 급여가 난다.
            mqttClientManager.publish(MqttTopics.feederCommand(), json, false);
            log.info("[feeder] 명령 발행 commandId={} durationSec={}", commandId, durationSec);
            return DispatchStatus.SENT;
        } catch (MqttException e) {
            if (e.getReasonCode() == MqttException.REASON_CODE_CLIENT_NOT_CONNECTED) {
                log.warn("[feeder] 발행 실패(브로커 미연결) commandId={} — 확실히 나가지 않았다", commandId);
                return DispatchStatus.FAILED;
            }
            log.warn("[feeder] 발행 결과 불명 commandId={} reasonCode={} — "
                            + "QoS1+자동재연결이라 이미 도착했을 수 있다. commands/result 로 판정한다",
                    commandId, e.getReasonCode(), e);
            return DispatchStatus.PENDING;
        }
    }
}
