package com.smartfishtank.control.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.control.dto.FeederScheduleMessage;
import com.smartfishtank.control.dto.FeederSchedulesMessage;
import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorType;
import com.smartfishtank.control.repository.ActuatorRepository;
import com.smartfishtank.control.dto.FeedingSettings;
import com.smartfishtank.control.repository.FeedingSettingRepository;
import com.smartfishtank.mqtt.MqttClientManager;
import com.smartfishtank.mqtt.MqttTopics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 예약 목록 발행 — {@code smartfishtank/e205/config/feeder/schedules}.
 * <b>retain=true · 항상 전체 목록.</b>
 *
 * <h2>🔴 부팅 시 자동 발행을 만들지 마라</h2>
 *
 * {@code retain=true} 는 브로커에 <b>덮어쓰기</b>다. 그리고 {@code feeding_schedule} 은 현재 0행이다.
 * 부팅할 때마다 전체 목록을 발행하도록 만들면
 * <pre>
 * 빈 배열 [] 을 retain=true 로 발행
 *   → 브로커에 남아 있던 급여기의 예약 목록을 통째로 덮어쓴다
 *   → 급여기가 재접속하면 "예약 없음" 을 받는다  → 예약 급여가 조용히 사라진다
 * </pre>
 *
 * 그래서 이 클래스는 <b>예약 CRUD 가 성공한 직후에만</b> 호출된다.
 * {@code @EventListener(ApplicationReadyEvent.class)} 나 {@code @Scheduled} 를 붙이지 마라.
 *
 * <p>증분(diff)이 아니라 전체 목록인 이유는 반대 방향의 위험 때문이다 —
 * 기기가 꺼져 있던 동안의 변경을 놓치면 <b>영영 어긋난다.</b>
 * 전체 목록이면 재접속 시 브로커가 최신 상태를 그대로 복원해 준다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FeedingSchedulePublisher {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    /**
     * 발행할 때마다 올라가는 번호. 기기가 같은 번호를 또 받으면 무시할 수 있게 하는 힌트다.
     *
     * <p>프로세스 내 카운터라 재시작하면 1부터 다시 시작한다. 그래도 문제가 없는 이유는
     * 이 값이 <b>순서 판단용이 아니라 중복 힌트</b>이기 때문이다. 정본은 목록 자체다.
     */
    private final AtomicLong revision = new AtomicLong();

    private final MqttClientManager mqttClientManager;
    private final ObjectMapper objectMapper;
    private final FeedingSettingRepository feedingSettingRepository;
    private final ActuatorRepository actuatorRepository;
    private final FeedAmountConverter feedAmountConverter;

    /**
     * 저장된 급여 설정을 목록으로 발행한다. <b>0건 또는 1건이다.</b>
     *
     * <p><b>실패해도 예외를 던지지 않는다.</b> 호출자는 설정 저장이고, 그건 이미 성공했다.
     * 발행 실패로 저장을 롤백하면 사용자는 "저장이 안 됐다" 고 이해하는데 실제로는 저장됐어야 한다.
     * 전체 목록 방식이라 <b>다음 저장 때 자동으로 복구된다.</b>
     *
     * <h2>🔴 원천이 {@code tank_setting} 으로 바뀌었다 (S15P11E205-249)</h2>
     *
     * <p>이전에는 {@code feeding_schedule} 테이블에서 활성 예약 N건을 읽었다.
     * 그 테이블을 없애고 어항당 1행으로 접었으므로 여기도 {@code tank_setting} 을 읽는다.
     * <b>환산·retain·예외 삼킴·configVersion 은 그대로다.</b>
     *
     * <p>{@code scheduleId} 에 {@code tankId} 를 넣는다 — 예약이 하나뿐이라 고유 id 가 필요 없고,
     * 급여 이력을 {@code actuator_event} 에 적재하지 않기로 해서({@code S15P11E205-249})
     * 상관관계 추적에도 쓰이지 않는다. ⚠️ 펌웨어가 이 필드를 읽는지는 미확인이다
     * (HW 회신 대기 — 문서 ⑧ 질문 ①).
     */
    public void publishAll(Long tankId) {
        Optional<BigDecimal> coefficient = actuatorRepository
                .findByTankIdAndType(tankId, ActuatorType.FEEDER)
                .map(Actuator::getFeedGPerSec);

        FeedingSettings settings = feedingSettingRepository.find(tankId)
                .orElseGet(FeedingSettings::none);

        List<FeederScheduleMessage> items = new ArrayList<>();

        if (settings.isPublishable()) {
            Optional<BigDecimal> durationSec =
                    feedAmountConverter.toDurationSec(settings.amountG(), coefficient.orElse(null));

            if (durationSec.isPresent()) {
                items.add(new FeederScheduleMessage(
                        tankId,
                        settings.feedTime().format(HH_MM),
                        durationSec.get()));
            } else {
                // 🔴 조용히 줄이지 않는다. 계수가 없으면 여기서 걸러지는데,
                //    로그가 없으면 "예약을 보냈다" 고 착각하게 된다.
                log.warn("[feeder] 급여 예약이 환산 계수 없음으로 제외됐다 (tankId={} amountG={}). "
                                + "actuator.feed_g_per_sec 이 NULL 이면 항상 제외된다 — HW 실측값 대기",
                        tankId, settings.amountG());
            }
        }

        try {
            String json = objectMapper.writeValueAsString(
                    new FeederSchedulesMessage(revision.incrementAndGet(), items));
            // retain=true — 기기가 오프라인이었어도 재접속 시 최신 목록을 받는다.
            mqttClientManager.publish(MqttTopics.feederSchedules(), json, true);
            log.info("[feeder] 예약 목록 발행 tankId={} 항목={}건", tankId, items.size());
        } catch (JsonProcessingException e) {
            log.error("[feeder] 예약 목록 직렬화 실패 tankId={}", tankId, e);
        } catch (Exception e) {
            // 발행 실패는 CRUD 를 되돌릴 이유가 되지 않는다. 다음 발행 때 전체 목록이 다시 나간다.
            log.warn("[feeder] 예약 목록 발행 실패 tankId={} — 다음 변경 시 재발행된다", tankId, e);
        }
    }
}
