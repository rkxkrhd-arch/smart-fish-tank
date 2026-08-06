package com.smartfishtank.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.ai.dto.AiVisionPayload;
import com.smartfishtank.ai.entity.VisionResult;
import com.smartfishtank.ai.mapper.VisionMapper;
import com.smartfishtank.ai.repository.VisionResultRepository;
import com.smartfishtank.alert.service.BehaviorAlertPipeline;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * {@code smartfishtank/e205/ai} 페이로드 한 건을 {@code vision_result} 행으로 저장한다.
 *
 * <p>호출자는 {@code MqttClientManager.messageArrived} 이고, 그건 <b>Paho 수신 스레드</b>다.
 * 여기서 던진 예외가 콜백 밖으로 나가면 Paho 가 연결을 끊고 그 뒤로 아무 메시지도 들어오지 않는다
 * (Paho 의 문서화된 동작이다 — {@code MqttClientManager.messageArrived} 주석 참고).
 * 방어는 호출자에서도 하지만, 이 클래스는 <b>예상되는 실패는 스스로 삼킨다.</b>
 *
 * <p><b>저장 정책: 들어오는 대로 전부 저장한다</b>(2026-07-30 사용자 결정).
 * 5초 주기 × 1행 = 하루 17,280행 / 월 약 52만 행이다. 값이 바뀔 때만 저장하는 방안도
 * 검토했지만 그래프에 빈 구간이 생겨 FE 합의가 필요해 보류했다.
 * 나중에 줄이기로 하면 <b>여기 한 곳</b>만 고치면 된다 — 매퍼·엔티티는 건드릴 필요가 없다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class VisionService {

    private final ObjectMapper objectMapper;
    private final VisionResultRepository visionResultRepository;
    private final BehaviorAlertPipeline behaviorAlertPipeline;

    /**
     * @param json UTF-8 로 디코딩된 payload 원문
     */
    // 🔴 여기에 @Transactional 을 붙이면 안 된다. (TelemetryService 에서 실제로 당한 함정)
    //
    //   붙이면: save() 안쪽 프록시가 uq_vision 위반으로 트랜잭션을 rollback-only 로 표시하고,
    //   아래 catch 가 예외를 삼켜 정상 반환해도 바깥 트랜잭션이 커밋을 시도하다
    //   UnexpectedRollbackException 을 던진다. 즉 <b>잡았는데도 예외가 콜백으로 새어 나간다.</b>
    //   catch 로는 막을 수 없는 종류다 — 표시와 커밋이 일어나는 시점이 다르기 때문이다.
    //
    //   없어도 원자성은 지켜진다. 저장이 1행이고 SimpleJpaRepository.save 자체가 @Transactional 이다.
    public void handle(String json) {

        AiVisionPayload payload = parse(json);
        if (payload == null) {
            return;   // parse() 가 이미 원문을 로그에 남겼다
        }

        // UTC 로 만들어야 한다. 매퍼가 detectedAt 을 UTC 로 변환해 두므로,
        // 여기가 시스템 기본(KST)이면 두 값의 기준이 9시간 어긋나
        // "수신이 탐지보다 빠름" 인 유령 데이터가 된다. 컬럼은 DATETIME(3) 이라 타임존을 담지 못한다.
        LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);

        Optional<VisionResult> row = VisionMapper.toEntity(payload, createdAt);
        if (row.isEmpty()) {
            return;   // 매퍼가 이미 사유를 로그에 남겼다
        }

        try {
            visionResultRepository.save(row.get());
        } catch (DataIntegrityViolationException e) {
            // 두 갈래가 여기로 온다. 메시지로 구분되니 로그에 둘 다 담는다.
            //   ① uq_vision (tank_id, detected_at) 위반 — QoS 1 재전송. 정상이고 무시해도 된다
            //   ② fk_vision_tank 위반 — tank 에 그 tankId 행이 없다. 설정 문제라 계속 반복된다
            // 5초 주기라 ERROR 로 두면 로그가 폭발하므로 WARN 이다.
            log.warn("[vision] 저장 실패(중복 또는 FK 위반) — 폐기: tankId={} detectedAt={} correlationId={}",
                    payload.tankId(), payload.detectedAt(), payload.correlationId());
            return;   // 저장이 안 됐으면 판정도 하지 않는다 — 아래 참조
        }

        // 🔴 저장이 성공한 뒤에만 판정한다.
        //
        //    중복(uq_vision)은 QoS 1 재전송이라 **같은 순간을 두 번 보는 것**이다. 그때도
        //    판정하면 전이가 두 번 잡힐 수 있고, 5초 주기라 이게 일상적으로 일어난다.
        //    FK 위반은 존재하지 않는 어항이라 알림을 보낼 대상 자체가 없다.
        //
        //    🔴 process() 는 예외를 밖으로 내보내지 않는다(자기 안에서 삼킨다). 그 규율이
        //       깨지면 여기가 Paho 콜백 스레드라 MQTT 연결이 끊기고 **vision 도 telemetry 도**
        //       그 뒤로 아무것도 안 들어온다. 그래서 여기서 또 감싸지 않는다 —
        //       감싸면 그쪽 규율이 느슨해져도 아무도 모르게 된다.
        behaviorAlertPipeline.process(payload.tankId(), row.get().getAbnormalBehavior());
    }


    /**
     * JSON 파싱. <b>실패를 삼키고 {@code null} 을 돌려준다.</b>
     *
     * <p>던지면 {@code handle()} 밖으로 나가 Paho 콜백까지 올라가고, 거기서 못 잡히면
     * 클라이언트가 연결을 끊어 그 뒤로 아무 메시지도 들어오지 않는다.
     * 삼키는 대신 원문을 로그에 남겨 진단 가능성을 확보한다.
     *
     * <p>여기 주입되는 {@code ObjectMapper} 는 Spring Boot 가 자동 구성한 것이라
     * {@code FAIL_ON_UNKNOWN_PROPERTIES=false} 다. 그래서 DTO 에 없는 {@code abnormalBehavior} 가
     * 와도 파싱이 통과한다 — <b>직접 {@code new ObjectMapper()} 를 만들어 쓰면 이 성질이 사라진다.</b>
     */
    private AiVisionPayload parse(String json) {
        try {
            return objectMapper.readValue(json, AiVisionPayload.class);
        } catch (JsonProcessingException e) {
            // SLF4J 규약 — 예외는 플레이스홀더 없이 마지막 인자로 넘긴다. 그래야 스택트레이스가 찍힌다.
            log.warn("[vision] 파싱 실패 — 메시지 폐기: {}", json, e);
            return null;
        }
    }
}
