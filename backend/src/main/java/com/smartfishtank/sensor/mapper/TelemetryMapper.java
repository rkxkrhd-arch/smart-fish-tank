package com.smartfishtank.sensor.mapper;

import com.smartfishtank.sensor.dto.TelemetryPayload;
import com.smartfishtank.sensor.entity.AmmoniaLevel;
import com.smartfishtank.sensor.entity.SensorReading;
import com.smartfishtank.sensor.entity.SensorType;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * telemetry 페이로드 → {@code sensor_reading} 행 목록.
 *
 * <p><b>1 메시지 → 최대 5행.</b> 없는 센서는 <b>행을 만들지 않는다.</b>
 * HW 확답에 따르면 센서가 고장나면 필드가 {@code null} 로 오므로, {@code null} 을 {@code 0.0} 으로
 * 채우면 고장을 감지하기는커녕 <b>"수온 0도"</b> 라는 가짜 정상값을 만들어낸다.
 *
 * <p>DB·브로커에 의존하지 않는 순수 변환이다.
 */
@Slf4j
public final class TelemetryMapper {

    private static final String UNIT_CELSIUS = "C";
    private static final String UNIT_PH = "pH";
    private static final String UNIT_LEVEL = "LEVEL";
    private static final String UNIT_STATE = "STATE";

    /** 수신 시점엔 아직 판정 전이다. 정상/이상은 어종 기준(marine_species)으로 나중에 정한다. */
    private static final String STATUS_RAW = "RAW";

    /** 이만큼 미래면 기기 시계 이상으로 본다. 전송 지연은 초 단위라 1분이면 넉넉하다. */
    private static final Duration CLOCK_SKEW_TOLERANCE = Duration.ofMinutes(1);

    private TelemetryMapper() {
    }

    /**
     * @param p          파싱된 페이로드
     * @param tankId     어항 식별자. 페이로드에 없어서 호출부가 상수로 넘긴다(데모 어항 = 1)
     * @param receivedAt 수신 시각(UTC). 파라미터로 받는 이유는 내부에서 {@code now()} 를 부르면
     *                   테스트가 시계에 따라 흔들리기 때문이다
     */
    public static List<SensorReading> toReadings(TelemetryPayload p, Long tankId, LocalDateTime receivedAt) {
        if (p == null || p.measuredAt() == null) {
            log.warn("[telemetry] measuredAt 이 없어 저장할 수 없다 — 메시지 폐기");
            return List.of();
        }

        LocalDateTime measuredAt;
        try {
            measuredAt = toUtc(p.measuredAt());
        } catch (DateTimeParseException e) {
            // 한 건 때문에 리스너가 죽으면 그 뒤로 아무것도 안 들어온다. 폐기하고 계속 간다.
            log.warn("[telemetry] measuredAt 파싱 실패 — 메시지 폐기: {}", p.measuredAt());
            return List.of();
        }

        warnIfClockSkewed(measuredAt, receivedAt);

        List<SensorReading> rows = new ArrayList<>(5);
        addTemperature(rows, tankId, p.temperature(), measuredAt, receivedAt);
        addPh(rows, tankId, p.ph(), measuredAt, receivedAt);
        addAmmonia(rows, tankId, p.ammonia(), measuredAt, receivedAt);
        addWaterLevels(rows, tankId, p.waterLevel(), measuredAt, receivedAt);
        return List.copyOf(rows);
    }

    /**
     * {@code "2026-07-29T23:23:27+09:00"} → {@code 2026-07-29T14:23:27}.
     *
     * <p>🚫 {@code LocalDateTime.parse()} 를 쓰면 안 된다. 오프셋 때문에 파싱이 깨지거나,
     * 통과하더라도 9시간이 조용히 틀어져 {@code measured_at} 은 KST 인데 {@code received_at} 은 UTC 인
     * 상태가 된다. 그러면 "수신이 측정보다 빠름" 인 유령 데이터가 생긴다.
     */
    private static LocalDateTime toUtc(String iso8601WithOffset) {
        return OffsetDateTime.parse(iso8601WithOffset)
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
    }

    /**
     * 기기 시계가 미래면 남긴다. <b>저장은 막지 않는다.</b>
     *
     * <p>2026-07-29 현재 Pico 시계가 약 9시간 미래다({@code +09:00} 이중 적용 추정, HW 통보 예정).
     * 이 로그의 목적은 두 가지다 — HW 가 고쳤는지 확인할 수 있고, 나중에 stale 판정을 붙일 때
     * <b>이 문제를 먼저 고치지 않으면 판정이 통째로 무력화된다</b>는 사실을 코드에 남겨둔다
     * (age 가 음수라 영원히 "신선함" 이 된다).
     */
    private static void warnIfClockSkewed(LocalDateTime measuredAt, LocalDateTime receivedAt) {
        if (measuredAt.isAfter(receivedAt.plus(CLOCK_SKEW_TOLERANCE))) {
            log.warn("[telemetry] measuredAt 이 미래다 (측정 {} / 수신 {}) — 기기 시계 확인 필요",
                    measuredAt, receivedAt);
        }
    }

    private static void addTemperature(List<SensorReading> rows, Long tankId, Double temperature,
                                       LocalDateTime measuredAt, LocalDateTime receivedAt) {
        if (temperature == null) {
            return;   // 센서 고장. 0.0 으로 채우면 안 된다.
        }
        rows.add(row(tankId, SensorType.TEMPERATURE, BigDecimal.valueOf(temperature),
                UNIT_CELSIUS, STATUS_RAW, measuredAt, receivedAt));
    }

    private static void addPh(List<SensorReading> rows, Long tankId, Double ph,
                              LocalDateTime measuredAt, LocalDateTime receivedAt) {
        if (ph == null) {
            return;
        }
        rows.add(row(tankId, SensorType.PH, BigDecimal.valueOf(ph),
                UNIT_PH, STATUS_RAW, measuredAt, receivedAt));
    }

    /**
     * 문자열 등급 → 서수. {@code value} 에는 ppm 이 아니라 서수를 넣는다.
     *
     * <p>계약에 없는 값이 와도 <b>이 행만 건너뛴다.</b> HW 가 등급을 하나 추가했다는 이유로
     * 나머지 센서까지 유실되면 안 된다.
     */
    private static void addAmmonia(List<SensorReading> rows, Long tankId, String ammonia,
                                   LocalDateTime measuredAt, LocalDateTime receivedAt) {
        if (ammonia == null) {
            return;
        }
        Optional<AmmoniaLevel> level = AmmoniaLevel.parse(ammonia);
        if (level.isEmpty()) {
            log.warn("[telemetry] 계약에 없는 ammonia 등급 — 이 센서만 건너뜀: {}", ammonia);
            return;
        }
        rows.add(row(tankId, SensorType.AMMONIA, BigDecimal.valueOf(level.get().level()),
                UNIT_LEVEL, level.get().name(), measuredAt, receivedAt));
    }

    /**
     * 수위 3소자 → 최대 2행.
     *
     * <p>{@code tankNormal}·{@code tankAbnormal} 은 <b>같은 어항 수위를 두 소자가</b> 보므로 조합으로 판정하고,
     * {@code freshwaterAvailable} 은 <b>보충통</b>이라 물리적으로 별개라 독립된 행이 된다.
     *
     * <p>⚠️ null 을 <b>2단계</b>로 확인한다 — 객체 자체가 null 일 수도, 안의 필드만 null 일 수도 있다.
     * 바깥을 안 보고 들어가면 NPE 가 나고, 그게 MQTT 콜백 스레드에서 터지면 Paho 가 연결을 끊어
     * 그 뒤로 아무것도 들어오지 않는다.
     */
    private static void addWaterLevels(List<SensorReading> rows, Long tankId,
                                       TelemetryPayload.WaterLevel w,
                                       LocalDateTime measuredAt, LocalDateTime receivedAt) {
        if (w == null) {
            return;   // 1단계 — 객체째 없음
        }

        // 2단계 — 두 소자 중 하나라도 없으면 조합 판정이 불가능하다.
        if (w.tankNormal() != null && w.tankAbnormal() != null) {
            rows.add(tankWaterRow(tankId, w.tankNormal(), w.tankAbnormal(), measuredAt, receivedAt));
        }

        if (w.freshwaterAvailable() != null) {
            boolean available = w.freshwaterAvailable();
            rows.add(row(tankId, SensorType.FRESHWATER_LEVEL,
                    BigDecimal.valueOf(available ? 1 : 0),
                    UNIT_STATE, available ? "AVAILABLE" : "EMPTY", measuredAt, receivedAt));
        }
    }

    /**
     * 두 소자 조합 → 어항 수위 상태.
     *
     * <pre>
     * normal | abnormal | value | status
     *  true  |  false   |   1   | NORMAL
     *  false |  false   |   0   | LOW           보충 필요
     *  false |  true    |   2   | HIGH          넘침
     *  true  |  true    |   9   | SENSOR_FAULT  물리적으로 불가능 = 고장
     * </pre>
     *
     * <p>마지막 조합을 정상으로 흘려보내면 <b>고장난 센서를 믿고 자동제어가 돈다.</b>
     * 두 소자가 동시에 참일 수 없다는 사실이 공짜로 얻는 고장 진단이다.
     */
    private static SensorReading tankWaterRow(Long tankId, boolean normal, boolean abnormal,
                                              LocalDateTime measuredAt, LocalDateTime receivedAt) {
        int value;
        String status;

        if (normal && abnormal) {
            value = 9;
            status = "SENSOR_FAULT";
            log.warn("[telemetry] 수위 센서 모순 (tankNormal·tankAbnormal 동시 true) — 센서 고장 의심");
        } else if (normal) {
            value = 1;
            status = "NORMAL";
        } else if (abnormal) {
            value = 2;
            status = "HIGH";
        } else {
            value = 0;
            status = "LOW";
        }

        return row(tankId, SensorType.WATER_LEVEL, BigDecimal.valueOf(value),
                UNIT_STATE, status, measuredAt, receivedAt);
    }

    private static SensorReading row(Long tankId, SensorType type, BigDecimal value,
                                     String unit, String status,
                                     LocalDateTime measuredAt, LocalDateTime receivedAt) {
        // id 는 AUTO_INCREMENT 라 DB 가 채운다.
        return new SensorReading(null, tankId, type, value, unit, status, measuredAt, receivedAt);
    }
}
