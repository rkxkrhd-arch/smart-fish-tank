package com.smartfishtank.control.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.control.dto.FeedCommandStatusResponse;
import com.smartfishtank.control.dto.FeedResult;
import com.smartfishtank.control.dto.FeedingSettings;
import com.smartfishtank.control.dto.FeederCommandMessage;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.control.entity.DeviceCommand;
import com.smartfishtank.control.entity.DispatchStatus;
import com.smartfishtank.control.repository.ActuatorRepository;
import com.smartfishtank.control.repository.DeviceCommandRepository;
import com.smartfishtank.control.repository.FeedingSettingRepository;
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
 *
 * <h2>🔴 급여량을 명령에 싣지 않는다 (S15P11E205-257)</h2>
 *
 * <p>계약서({@code FEEDER_MQTT_CONTRACT.md} 3장)가 명령 페이로드를
 * {@code {"commandId","action"}} 두 필드로 고정했다. 기기는
 * {@code config/feeder/schedules} 로 저장해 둔 {@code targetPellets} 로 급여한다.
 *
 * <p>그래서 <b>백엔드는 환산을 하지 않고</b>({@code FeedAmountConverter} 삭제,
 * {@code actuator.feed_g_per_sec} 미사용) 대신 <b>저장값이 있는지만 확인</b>한다.
 * 없으면 기기가 {@code SCHEDULE_NOT_CONFIGURED} 로 실패할 것이 확실하므로 발행하지 않는다 —
 * 헛발행을 해서 기기 로그에 실패를 남기는 것보다 사용자에게 이유를 말하는 편이 낫다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FeederCommandService {

    private final MqttClientManager mqttClientManager;
    private final ObjectMapper objectMapper;
    private final ActuatorRepository actuatorRepository;
    private final DeviceCommandRepository deviceCommandRepository;
    private final FeedingSettingRepository feedingSettingRepository;

    /**
     * 지금 급여한다.
     *
     * <p><b>저장 → 발행 → 상태 갱신</b> 순서다. 반대로 하면 "사료는 나갔는데 기록이 없는" 상태가
     * 가능한데 그건 <b>영영 관측되지 않는다.</b> 반대 방향(기록은 있고 발행 실패)은
     * {@code dispatch_status} 로 드러난다. <b>관측 가능한 잘못이 관측 불가능한 잘못보다 낫다.</b>
     * 게다가 payload 에 {@code commandId} 가 들어가야 해서 순서가 강제되기도 한다.
     *
     * @param tankId   어항. 현재는 1 만 유효하다
     * @param issuedBy 누른 사람. {@code device_command.issued_by} 가 NOT NULL 이라 필수다
     * @throws BusinessException 급여기 행이 없으면 {@code ACTUATOR_NOT_FOUND}
     */
    public FeedResult feedNow(Long tankId, Long issuedBy) {
        Actuator feeder = actuatorRepository.findByTankIdAndType(tankId, ActuatorType.FEEDER)
                .orElseThrow(() -> new BusinessException(ErrorCode.ACTUATOR_NOT_FOUND));

        FeedingSettings settings = feedingSettingRepository.find(tankId)
                .orElseGet(FeedingSettings::none);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        // 🔴 저장된 급여량이 없으면 발행하지 않는다.
        // 명령에 급여량을 싣지 않으므로(계약서 3장) 기기는 config/feeder/schedules 로 받아 둔
        // targetPellets 로 급여한다. 한 번도 저장하지 않았다면 기기에도 값이 없어
        // SCHEDULE_NOT_CONFIGURED 로 실패할 것이 확실하다.
        if (!settings.isPublishable()) {
            String reason = "급여량이 저장되지 않아 급여할 수 없습니다. 급여 설정을 먼저 저장해주세요.";
            DeviceCommand rejected = deviceCommandRepository.save(
                    DeviceCommand.rejectedFeed(tankId, feeder.getActuatorId(), issuedBy, reason, now));
            log.warn("[feeder] 급여 거부 commandId={} — 저장된 급여량 없음 (tank_setting.feed_amount_g)",
                    rejected.getCommandId());
            return FeedResult.rejected(rejected.getCommandId(), reason);
        }

        DeviceCommand command = deviceCommandRepository.save(
                DeviceCommand.pendingFeed(tankId, feeder.getActuatorId(), issuedBy, now));

        DispatchStatus dispatched = publish(command.getCommandId());
        deviceCommandRepository.updateDispatchStatus(command.getCommandId(), dispatched);

        return FeedResult.dispatched(command.getCommandId(), dispatched, settings.amountG());
    }

    /**
     * 급여 명령 1건의 현재 상태({@code S15P11E205-271}). <b>앱의 급여 모달이 이걸 폴링한다.</b>
     *
     * <p>{@code POST /feed} 가 돌려주는 것은 "보냈다" 까지다. 실제 급여 성공 여부는 몇 초 뒤
     * {@code commands/result} 로 도착해 {@code FeederInboundService} 가 같은 행에 적는다.
     * 그 사이 앱은 이 메서드를 반복해 부르며 {@code executionResult} 가 채워지기를 기다린다.
     *
     * <h4>🔴 {@code tankId} 를 대조한다</h4>
     *
     * <p>{@code commandId} 는 전역 시퀀스라 남의 어항 명령 번호를 찍어 볼 수 있다. 어항이
     * 다르면 <b>없는 것으로 취급</b>한다 — 403 을 주면 "그 번호는 존재한다" 를 알려 주는 셈이다.
     *
     * <p>⚠️ <b>{@code issued_by} 는 보지 않는다.</b> 어항을 함께 쓰는 사람이 누른 급여의
     * 결과도 볼 수 있어야 한다 — 알림함이 이미 그렇게 동작한다(구성원 전원에게 배달된다).
     *
     * @throws BusinessException 명령이 없거나 다른 어항의 것일 때
     */
    public FeedCommandStatusResponse findCommandStatus(Long tankId, Long commandId) {
        DeviceCommand command = deviceCommandRepository.findById(commandId)
                .filter(c -> tankId.equals(c.getTankId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.FEED_COMMAND_NOT_FOUND));

        return FeedCommandStatusResponse.from(command);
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
    private DispatchStatus publish(Long commandId) {
        String json;
        try {
            json = objectMapper.writeValueAsString(FeederCommandMessage.feedNow(commandId));
        } catch (JsonProcessingException e) {
            // record 직렬화라 현실적으로 나지 않지만, 나면 발행 자체를 못 했으므로 확실한 실패다.
            log.error("[feeder] 명령 직렬화 실패 commandId={}", commandId, e);
            return DispatchStatus.FAILED;
        }

        try {
            // retain=false — 걸면 재접속한 기기가 옛 명령을 다시 받아 유령 급여가 난다.
            // 펌웨어도 retained 명령을 RETAINED_COMMAND_NOT_ALLOWED 로 거부한다(main.py:616-620).
            mqttClientManager.publish(MqttTopics.feederCommand(), json, false);
            log.info("[feeder] 명령 발행 commandId={}", commandId);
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
