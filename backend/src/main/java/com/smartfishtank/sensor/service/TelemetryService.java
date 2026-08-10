package com.smartfishtank.sensor.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.alert.service.AlertPipeline;
import com.smartfishtank.sensor.domain.SalinityGrades;
import com.smartfishtank.sensor.dto.TelemetryPayload;
import com.smartfishtank.sensor.entity.SensorReading;
import com.smartfishtank.sensor.mapper.TelemetryMapper;
import com.smartfishtank.sensor.repository.SensorReadingRepository;
import com.smartfishtank.sensor.repository.TankBaselineRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * telemetry 페이로드 한 건을 받아 {@code sensor_reading} 행으로 저장한다.
 *
 * <p>호출자는 {@code MqttClientManager.messageArrived} 이고, 그건 <b>Paho 수신 스레드</b>다.
 * 여기서 던진 예외가 콜백 밖으로 나가면 Paho 가 연결을 끊고 그 뒤로 아무 메시지도 들어오지 않는다.
 * 방어는 호출자에서도 하지만, 이 클래스는 <b>예상되는 실패는 스스로 삼킨다.</b>
 *
 * <p>흐름: JSON 파싱 → 매핑(1건 → 최대 5행) → 멱등 저장 → sequence 유실 감지.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TelemetryService {

    /**
     * 데모 어항. telemetry payload 에 어항 식별자가 없고 토픽이 {@code e205} 고정이라 상수화한다.
     * V2 마이그레이션이 {@code tank_id=1} 을 시드로 넣어 두었다.
     */
    private static final long DEMO_TANK_ID = 1L;

    private final ObjectMapper objectMapper;
    private final SensorReadingRepository sensorReadingRepository;

    /**
     * 이상 판정. 저장이 끝난 뒤 같은 스레드에서 부른다.
     *
     * <p>이벤트로 끊지 않는 이유는 {@code AlertPipeline} 주석에 있다 — 요지는
     * {@code @TransactionalEventListener(AFTER_COMMIT)} 가 여기서는 <b>조용히 안 돈다</b>는 것이다.
     * 이 메서드에 트랜잭션이 없어서(아래 🔴 참조) 활성 트랜잭션이 없고, 그러면 리스너가
     * 호출되지 않는다. 예외도 로그도 없이 알림 기능 전체가 죽는다.
     */
    private final AlertPipeline alertPipeline;

    /**
     * 염도 기준값 조회. 염도는 센서가 없어 이 값 없이는 산출 자체가 불가능하다.
     *
     * <p>없으면 SALINITY 행만 빠지고 나머지는 정상 저장된다 — 기준값 하나 때문에
     * 수온·pH 까지 잃을 이유가 없다.
     */
    private final TankBaselineRepository tankBaselineRepository;

    /**
     * 기준 염도가 없다는 경고를 <b>한 번만</b> 남긴다.
     *
     * <p>5초 주기라 매번 남기면 하루 17,000줄이다. 그러면 정작 봐야 할 로그가 묻힌다.
     * 값이 생기면 플래그를 되돌려, 나중에 다시 사라졌을 때 또 한 번 경고한다.
     */
    private boolean baselineWarned;

    /**
     * 마지막으로 본 sequence. DB 에 저장하지 않는다 — {@code sensor_reading} 에 컬럼이 없다.
     * 유실 감지에만 쓰고 버리므로 앱을 재시작하면 사라지고, 그게 의도다.
     *
     * <p>Paho 콜백이 단일 수신 스레드에서 순차로 돌기 때문에 동기화가 없다.
     * 나중에 스레드풀로 옮기면 이 가정이 깨진다.
     */
    private Long lastSequence;

    /**
     * @param json     UTF-8 로 디코딩된 payload 원문
     * @param retained 브로커가 보관해 둔 과거 메시지의 재생인가 — sequence 판정에서 제외하는 데 쓴다
     */
    // 🔴 여기에 @Transactional 을 붙이면 안 된다.
    //
    //   붙였을 때 실제로 벌어진 일(2026-07-30 로컬 재현):
    //     ① saveAll 이 uq_reading 위반으로 DataIntegrityViolationException
    //     ② 아래 catch 가 잡아서 "중복 무시" WARN 을 남기고 정상 진행
    //     ③ 그런데 handle() 이 반환될 때 트랜잭션 매니저가 커밋을 시도하고,
    //        이미 rollback-only 로 표시된 걸 발견해 UnexpectedRollbackException 을 던진다
    //     ④ 그 예외가 messageArrived 까지 escape → "[MQTT] 처리 실패" ERROR
    //
    //   즉 잡았는데도 예외가 나간다. catch 로 막을 수 없는 종류다 —
    //   rollback-only 표시는 saveAll 안쪽 프록시가 남기고, 커밋은 그보다 나중에 일어난다.
    //
    //   @Transactional 없이도 원자성은 지켜진다. SimpleJpaRepository.saveAll 자체가
    //   @Transactional 이라 5행이 한 트랜잭션으로 들어가고, 하나가 위반되면 전부 롤백된다.
    //   바깥 트랜잭션이 없으니 rollback-only 가 전파될 곳도 없어 예외가 catch 안에서 끝난다.
    public void handle(String json, boolean retained) {

        TelemetryPayload payload = parse(json);
        if (payload == null) {
            return;   // parse() 가 이미 원문을 로그에 남겼다
        }

        // UTC 로 만들어야 한다. 매퍼가 measuredAt 을 UTC 로 변환해 두므로,
        // 여기가 시스템 기본(KST)이면 두 값의 기준이 9시간 어긋나
        // "수신이 측정보다 빠름" 인 유령 데이터가 된다. 컬럼은 DATETIME(3) 이라 타임존을 담지 못한다.
        LocalDateTime receivedAt = LocalDateTime.now(ZoneOffset.UTC);

        // 수위 등급별 염도 3값을 읽는다. 어항당 한 번 저장되고 거의 바뀌지 않는데 5초마다 조회한다.
        // 캐시하지 않는 이유 — 사용자가 온보딩을 끝낸 직후 첫 텔레메트리에서 값이 잡혀야 하고,
        // 캐시를 두면 "언제 무효화하나" 가 새 문제로 들어온다. 단일 인덱스 조회 한 건이라 값싸다.
        //
        // 🔴 예전에는 baseline_salinity 하나를 읽어 매퍼에서 곱했다(S15P11E205-271 이전).
        //    이제 곱셈은 기준 염도를 저장할 때 한 번 끝나 있고 여기서는 고르기만 한다.
        SalinityGrades grades = tankBaselineRepository
                .findSalinityGrades(DEMO_TANK_ID)
                .orElse(null);
        warnIfBaselineMissing(grades);

        List<SensorReading> rows =
                TelemetryMapper.toReadings(payload, DEMO_TANK_ID, receivedAt, grades);

        if (rows.isEmpty()) {
            // 전 센서 null 이거나 measuredAt 이 불량이다. 5초 주기라 ERROR 로 두면 로그가 폭발한다.
            log.warn("[telemetry] 저장할 센서값이 없다: seq={}", payload.sequence());
            return;
        }

        try {
            sensorReadingRepository.saveAll(rows);
        } catch (DataIntegrityViolationException e) {
            // uq_reading (tank_id, sensor_type, measured_at) 위반. 어느 measuredAt 인지가 진단의 전부다.
            log.warn("[telemetry] 중복 무시: measuredAt={} rows={}", payload.measuredAt(), rows.size());
        }

        // 판정에서 retained 를 제외한다. 브로커가 보관해 둔 과거 메시지의 재생이라,
        // 그대로 판정하면 앱을 재시작할 때마다 옛 수온으로 알림이 나간다.
        // checkSequence 가 같은 이유로 retained 를 기준에서 빼고 있다.
        //
        // "오래된 값이면 판정하지 않는다" 로는 막을 수 없다 — measuredAt 기준으로는 age 가
        // 음수로 나와 신선도 판정이 영원히 통과한다. Pico 가 한국 시각을 재놓고 UTC 라벨을
        // 붙여 보내기 때문이다(2026-08-01 HW 담당자 확인 · 실측 clockSkewSeconds 32399).
        //
        // 💡 그건 measuredAt 을 쓸 때만의 한계다. sensor_reading.received_at 은 우리 서버가
        //    찍은 시각이라 기기 시계와 무관하고, now() - received_at 으로 신선도를 실제로
        //    판정할 수 있다. HW 가 시계를 고치기를 기다릴 필요가 없다.
        //    ⚠️ 이번 브랜치 범위 밖이다. 여기서 구현하지 마라 — 별도 티켓으로 뺀다.
        //
        // 그래서 지금 쓸 수 있는 방어는 이 플래그뿐이다.
        if (!retained) {
            alertPipeline.process(DEMO_TANK_ID, rows);
        }

        checkSequence(payload.sequence(), retained);
    }

    /**
     * 기준 염도 부재를 알린다. 증상이 "SALINITY 행만 조용히 없음" 이라 로그가 없으면 영영 모른다.
     *
     * <p>실제로 그 사고가 이미 있었다 — {@code S15P11E205-232} 가 산출 계층을 완성했는데
     * {@code tank_setting} 의 tank 1 행에 기준값이 없어 <b>SALINITY 행이 0건</b>이었고,
     * EC2 를 직접 조회할 때까지 아무도 몰랐다.
     */
    private void warnIfBaselineMissing(SalinityGrades grades) {
        if (grades == null) {
            if (!baselineWarned) {
                // 🔴 이제 원인이 둘이다 — 기준 염도를 넣은 적이 없거나, V20260808_271 백필 전에
                //    만들어진 행이라 세 컬럼만 비어 있거나. 둘 다 기준 염도를 한 번 저장하면 채워진다.
                log.warn("[telemetry] 염도 3값이 없어 SALINITY 를 산출하지 않는다 "
                        + "(tank_setting.salinity_normal/caution/danger — tankId={}). "
                        + "기준 염도를 저장하면 채워진다. 이후 반복 경고를 생략한다",
                        DEMO_TANK_ID);
                baselineWarned = true;
            }
            return;
        }
        if (baselineWarned) {
            log.info("[telemetry] 염도 3값을 찾았다 — SALINITY 산출을 시작한다 "
                    + "(정상={} 주의={} 위험={} ppt)", grades.normal(), grades.caution(), grades.danger());
            baselineWarned = false;
        }
    }

    /**
     * JSON 파싱. <b>실패를 삼키고 {@code null} 을 돌려준다.</b>
     *
     * <p>던지면 {@code handle()} 밖으로 나가 Paho 콜백까지 올라가고, 거기서 못 잡히면
     * 클라이언트가 연결을 끊어 그 뒤로 아무 메시지도 들어오지 않는다.
     * 삼키는 대신 원문을 로그에 남겨 진단 가능성을 확보한다.
     */
    private TelemetryPayload parse(String json) {
        try {
            return objectMapper.readValue(json, TelemetryPayload.class);
        } catch (JsonProcessingException e) {
            // SLF4J 규약 — 예외는 플레이스홀더 없이 마지막 인자로 넘긴다. 그래야 스택트레이스가 찍힌다.
            log.warn("[telemetry] 파싱 실패 — 메시지 폐기: {}", json, e);
            return null;
        }
    }

    /**
     * sequence 로 유실·재부팅을 감지한다. 저장은 하지 않는다.
     *
     * <p>첫 수신에는 판정하지 않는다 — 비교할 직전 값이 없다. 계량기 첫 검침이 사용량이 아닌 것과 같다.
     * Pico 는 앱과 무관하게 돌고 있었으므로 처음 본 숫자가 큰 것은 정상이다.
     */
    private void checkSequence(Long sequence, boolean retained) {
        if (retained) {
            return;   // 보관된 과거 메시지의 재생. 기준으로도 쓰지 않는다 — 재시작마다 오탐이 난다
        }
        if (sequence == null) {
            return;
        }
        if (lastSequence == null) {
            lastSequence = sequence;   // 기준만 세운다
            return;
        }

        // Long 끼리 == 는 참조 비교다. -128~127 은 캐시돼 있어 작은 값에서만 우연히 동작하므로,
        // 재부팅 직후에는 맞다가 sequence 가 128 을 넘는 순간 조용히 깨진다. 원시 타입으로 꺼낸다.
        long seq = sequence;
        long last = lastSequence;
        long expected = last + 1;

        if (seq > expected) {
            log.warn("[telemetry] 유실 {}건 감지 — 기대 seq={} 수신 seq={}", seq - expected, expected, seq);
        } else if (seq == last) {
            // 같은 sequence 재수신 = 중복 전달. 저장 쪽에서 이미 WARN 을 남겼다.
            log.debug("[telemetry] 같은 seq 재수신: {}", seq);
        } else if (seq < last) {
            // HW 확답 — Pico 재부팅 시 0 으로 초기화된다. 정상 동작이라 WARN 이 아니다.
            log.info("[telemetry] Pico 재부팅 감지 — seq {} → {}", last, seq);
        }
        // seq == expected 는 정상이라 로그를 남기지 않는다.

        // 어느 갈래든 갱신한다. 유실을 감지한 경우에도 갱신해야 —
        // 안 하면 기준이 옛 값에 멈춰 이후 모든 메시지가 같은 경고를 영구히 반복한다.
        lastSequence = sequence;
    }
}
