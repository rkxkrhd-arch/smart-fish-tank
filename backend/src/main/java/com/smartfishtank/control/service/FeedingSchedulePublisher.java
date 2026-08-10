package com.smartfishtank.control.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.control.dto.FeedingSettings;
import com.smartfishtank.control.dto.FeederAutoFeedMessage;
import com.smartfishtank.control.dto.FeederScheduleMessage;
import com.smartfishtank.control.dto.FeederSchedulesMessage;
import com.smartfishtank.control.repository.FeedingSettingRepository;
import com.smartfishtank.mqtt.MqttClientManager;
import com.smartfishtank.mqtt.MqttTopics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 급여 설정을 기기로 내려보낸다. <b>토픽 두 개를 함께 발행한다</b>
 * ({@code FEEDER_MQTT_CONTRACT.md} 1·2장).
 *
 * <pre>
 * config/feeder/schedules   시각·급여량 저장소   retain=true   토글과 무관하게 최신값 유지
 * control/config            {"feeder":bool}     retain=true   예약 실행만 켜고 끈다
 * </pre>
 *
 * <h2>🔴 왜 둘로 나뉘어 있나 (S15P11E205-257)</h2>
 *
 * <p>이전에는 자동 급여를 끌 때 {@code schedules:[]} 를 발행했다. 계약서 99-100행이 그것을
 * 금지한다 — 빈 배열은 기기에 저장된 급여량까지 지우고, <b>수동 급여 명령에는 급여량이
 * 실리지 않으므로</b>(계약서 129행) 저장값이 사라지면 수동 급여도 못 한다.
 *
 * <p>그래서 <b>"무엇을 얼마나"</b> 와 <b>"예약을 실행할지"</b> 를 분리했다.
 * 급여량은 늘 최신으로 유지하고, 토글은 {@code control/config} 로만 표현한다.
 *
 * <h2>🔴 부팅 시 자동 발행을 만들지 마라</h2>
 *
 * <p>{@code retain=true} 는 브로커에 <b>덮어쓰기</b>다. 설정이 없는 어항에 대해 부팅 때
 * 발행하도록 만들면 기기에 남아 있던 예약을 지운다. 그래서 이 클래스는
 * <b>급여 설정 저장이 성공한 직후에만</b> 호출된다 —
 * {@code @EventListener(ApplicationReadyEvent.class)} 나 {@code @Scheduled} 를 붙이지 마라.
 *
 * <p>증분(diff)이 아니라 전체 목록인 이유는 반대 방향의 위험 때문이다 —
 * 기기가 꺼져 있던 동안의 변경을 놓치면 <b>영영 어긋난다.</b>
 * 전체 목록이면 재접속 시 브로커가 최신 상태를 그대로 복원해 준다.
 *
 * <h2>환산은 하지 않는다</h2>
 *
 * <p>저장된 값을 그대로 보낸다. 초로 바꾸는 것은 기기 몫이다(계약서 56행) —
 * 그래서 {@code FeedAmountConverter} 와 {@code actuator.feed_g_per_sec} 이 사라졌다.
 *
 * <p>🔴 <b>단위는 개수다</b>(S15P11E205-282). MQTT 키가 {@code targetPellets} 로 바뀌었지만
 * 여기서 읽는 {@code FeedingSettings.amountG()} 와 DB 컬럼 {@code feed_amount_g} 는
 * 그램 시절 이름 그대로다 — 펌웨어가 보지 않는 이름이라 두었다.
 * 이름만 보고 그램 환산을 넣지 마라.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FeedingSchedulePublisher {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    /**
     * 마지막으로 내보낸 {@code configVersion}. 초기값 0 은 "아직 발행 안 함" 이다.
     *
     * <p>🔴 <b>단순 카운터로 만들면 안 된다.</b> {@code scheduler.py:98} 이
     * {@code version <= self.version} 이면 {@code STALE_CONFIG_VERSION} 으로 거부하고,
     * 그 값을 기기 플래시에 <b>영속화</b>한다. 프로세스 카운터는 재시작하면 1로 돌아가므로
     * 기기에 큰 값이 남아 있으면 <b>이후 모든 발행이 영구히 거부된다.</b>
     */
    private final AtomicLong lastConfigVersion = new AtomicLong();

    private final MqttClientManager mqttClientManager;
    private final ObjectMapper objectMapper;
    private final FeedingSettingRepository feedingSettingRepository;

    /**
     * {@code control/config} 발행 스위치. <b>{@code tanksetting/TankSettingPublisher} 와 같은 값을 쓴다.</b>
     *
     * <h4>🔴 왜 이 토픽만 게이트가 있나</h4>
     *
     * <p>{@code control/config} 가 <b>ACL 에 없다.</b> {@code infra/mosquitto/acl} 에는 옛 이름
     * {@code config/runtime} 만 있고({@code :34}, {@code :69}) 토픽이
     * {@code control/config} 로 개명된 뒤({@code S15P11E205-246}) 갱신되지 않았다.
     *
     * <p>브로커는 권한 없는 발행을 <b>조용히 버린다</b> — 예외도 오류 코드도 없다. 그래서 게이트가
     * 없으면 로그에는 발행 성공이 찍히고 앱도 저장 성공을 표시하는데 <b>기기만 모르는</b> 상태가 된다.
     * 사용자가 그걸 "자동 급여가 켜졌다" 로 믿으면 어항을 방치한다.
     *
     * <p>{@code TankSettingPublisher} 가 같은 이유로 먼저 이 규율을 세웠다 —
     * <b>"받을 준비가 되기 전에는 쏘지 않는다."</b> 같은 토픽이므로 같은 스위치를 공유한다.
     * 켜려면 ACL 에 {@code control/config} 읽기(raspi_e205)·쓰기(backend_e205)를 추가하고
     * {@code MQTT_CONTROL_CONFIG_ENABLED=true} 를 준다.
     *
     * <p>⚠️ 예약 목록({@code config/feeder/schedules})은 게이트가 없다 —
     * 그 토픽은 ACL 에 <b>이미 있다</b>({@code acl:23}, {@code :56}).
     */
    @Value("${mqtt.control-config.enabled:false}")
    private boolean controlConfigEnabled;

    /**
     * 저장된 급여 설정을 기기로 내려보낸다. <b>두 토픽을 순서대로 발행한다.</b>
     *
     * <p>순서가 <b>설정 먼저, 토글 나중</b>인 이유 — 반대로 하면 예약이 켜진 뒤
     * 아직 옛 급여량이 저장된 상태로 예약 시각을 만날 수 있다.
     *
     * <p><b>실패해도 예외를 던지지 않는다.</b> 호출자는 설정 저장이고 그건 이미 커밋됐다.
     * 발행 실패로 저장을 롤백하면 사용자는 "저장이 안 됐다" 고 이해하는데 실제로는 저장됐다.
     * 전체 목록 방식이라 <b>다음 저장 때 자동으로 복구된다.</b>
     *
     * <p>두 발행은 <b>서로 독립</b>이다. 하나가 실패해도 다른 하나는 시도한다 —
     * 급여량 갱신과 토글은 각각 따로 의미가 있다.
     */
    public void publishAll(Long tankId) {
        FeedingSettings settings = feedingSettingRepository.find(tankId)
                .orElseGet(FeedingSettings::none);

        publishSchedules(tankId, settings);
        publishAutoFeed(tankId, settings.active());
    }

    /**
     * {@code config/feeder/schedules} — 시각·급여량.
     *
     * <p>🔴 <b>값이 없으면 발행을 건너뛴다.</b> 빈 배열을 보내면 기기에 저장된 급여량이
     * 지워져 수동 급여까지 막힌다(계약서 99-100행). 설정한 적 없는 어항이라
     * 기기에도 아직 아무것도 없을 상태이므로 건너뛰어도 어긋나지 않는다.
     *
     * <p>{@code PUT /feeding} 은 세 값을 모두 요구하므로 저장을 거친 어항은 항상 발행 대상이다.
     * 이 분기는 설정 행이 없는 어항에 대해 호출됐을 때만 성립한다.
     */
    private void publishSchedules(Long tankId, FeedingSettings settings) {
        if (!settings.isPublishable()) {
            log.warn("[feeder] 예약 발행 생략 tankId={} — 시각·급여량이 없다. "
                            + "빈 배열을 보내면 기기의 저장된 급여량이 지워져 수동 급여도 막힌다",
                    tankId);
            return;
        }

        List<FeederScheduleMessage> items = List.of(new FeederScheduleMessage(
                settings.feedTime().format(HH_MM),
                settings.amountG()));

        long configVersion = nextConfigVersion();
        try {
            String json = objectMapper.writeValueAsString(
                    new FeederSchedulesMessage(configVersion, items));
            // retain=true — 기기가 오프라인이었어도 재접속 시 최신 목록을 받는다.
            mqttClientManager.publish(MqttTopics.feederSchedules(), json, true);
            log.info("[feeder] 예약 발행 tankId={} configVersion={} time={} targetPellets={}",
                    tankId, configVersion, settings.feedTime(), settings.amountG());
        } catch (JsonProcessingException e) {
            log.error("[feeder] 예약 직렬화 실패 tankId={}", tankId, e);
        } catch (Exception e) {
            // 발행 실패는 저장을 되돌릴 이유가 되지 않는다. 다음 저장 때 전체 목록이 다시 나간다.
            log.warn("[feeder] 예약 발행 실패 tankId={} — 다음 변경 시 재발행된다", tankId, e);
        }
    }

    /**
     * {@code control/config} — 자동 급여 ON/OFF.
     *
     * <p>⚠️ 이 토픽의 retained 슬롯을 {@code tanksetting/TankSettingPublisher}(자동제어 네 축)와
     * <b>공유한다.</b> 나중 발행이 앞 것을 덮어쓰지만, 펌웨어가 부분 병합 + 플래시 영속화라
     * 기기 쪽 병합 상태는 유지된다 — 자세한 내용은 {@link FeederAutoFeedMessage} javadoc.
     */
    private void publishAutoFeed(Long tankId, boolean active) {
        if (!controlConfigEnabled) {
            // 조용히 넘어가지 않는다 — 토글이 기기에 안 갔다는 사실이 로그에 남아야 한다.
            log.warn("[feeder] 자동 급여 발행 생략 tankId={} feeder={} — mqtt.control-config.enabled=false. "
                            + "ACL 에 control/config 가 없어 발행해도 조용히 버려진다. "
                            + "예약 시각·급여량은 정상 발행됐다",
                    tankId, active);
            return;
        }

        try {
            String json = objectMapper.writeValueAsString(new FeederAutoFeedMessage(active));
            // retain=true — 기기가 재부팅해도 마지막 토글 상태를 복원한다.
            mqttClientManager.publish(MqttTopics.controlConfig(), json, true);
            log.info("[feeder] 자동 급여 발행 tankId={} feeder={}", tankId, active);
        } catch (JsonProcessingException e) {
            log.error("[feeder] 자동 급여 직렬화 실패 tankId={}", tankId, e);
        } catch (Exception e) {
            log.warn("[feeder] 자동 급여 발행 실패 tankId={} — 다음 변경 시 재발행된다", tankId, e);
        }
    }

    /**
     * 다음 {@code configVersion}. <b>epoch 밀리초 기반</b>이다.
     *
     * <p>{@code max(지금, 직전+1)} 이라 두 성질을 동시에 만족한다.
     * <ul>
     *   <li><b>재시작해도 커진다</b> — 벽시계가 근거이므로 프로세스 상태에 의존하지 않는다.
     *       관측된 기기 저장값({@code 1784877436}, epoch 초)과 계약서 예시({@code 2000000001})
     *       보다 세 자리 크다</li>
     *   <li><b>같은 밀리초에 두 번 불려도 중복되지 않는다</b> — 그때는 직전+1 이 이긴다</li>
     * </ul>
     *
     * <p>시계가 <b>뒤로</b> 조정되면(NTP 역보정) {@code 직전+1} 이 계속 이겨 단조성이 유지된다.
     */
    private long nextConfigVersion() {
        long now = System.currentTimeMillis();
        return lastConfigVersion.updateAndGet(previous -> Math.max(now, previous + 1));
    }
}
