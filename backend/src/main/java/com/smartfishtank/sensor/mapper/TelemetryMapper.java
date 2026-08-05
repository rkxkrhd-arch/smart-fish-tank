package com.smartfishtank.sensor.mapper;

import com.smartfishtank.sensor.domain.SalinityCalculator;
import com.smartfishtank.sensor.domain.TankLevelState;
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

    /**
     * 염도 단위. <b>ppt 다 — SG 가 아니다.</b>
     *
     * <p>{@code marine_species.salinity_min/max}(26.60~33.20)와 같은 단위여야 판정이 성립한다.
     * SG(1.023)를 넣으면 {@code ThresholdBand.classify} 가 영원히 {@code CRITICAL} 을 돌려준다 —
     * 예외도 로그도 없다({@code SalinityUnits} 클래스 주석).
     */
    private static final String UNIT_PPT = "ppt";

    /** 수신 시점엔 아직 판정 전이다. 정상/이상은 어종 기준(marine_species)으로 나중에 정한다. */
    private static final String STATUS_RAW = "RAW";

    /** 파생값 표시. 원본 센서값({@link #STATUS_RAW})과 섞이지 않게 한다. */
    private static final String STATUS_DERIVED = "DERIVED";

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
    /**
     * 염도 없이 매핑한다. {@code baselinePpt} 를 넘길 수 없는 호출자용이다.
     *
     * <p>🔴 <b>프로덕션에서 이 오버로드를 쓰지 마라.</b> SALINITY 행이 빠진다.
     * {@code TelemetryService} 는 4-인자 쪽을 부른다. 이 메서드는 염도가 관심사가 아닌
     * 테스트가 기준값을 만들지 않아도 되게 남겨 둔 것이다.
     */
    public static List<SensorReading> toReadings(TelemetryPayload p, Long tankId, LocalDateTime receivedAt) {
        return toReadings(p, tankId, receivedAt, null);
    }

    /**
     * @param baselinePpt 온보딩에서 사용자가 입력한 기준 염도. <b>단위는 ppt</b>
     *                    ({@code tank_setting.baseline_salinity}).
     *                    {@code null} 이면 SALINITY 행을 만들지 않는다
     */
    public static List<SensorReading> toReadings(TelemetryPayload p, Long tankId,
                                                 LocalDateTime receivedAt, BigDecimal baselinePpt) {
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

        List<SensorReading> rows = new ArrayList<>(6);
        addTemperature(rows, tankId, p.temperature(), measuredAt, receivedAt);
        addPh(rows, tankId, p.ph(), measuredAt, receivedAt);
        addAmmonia(rows, tankId, p.ammonia(), measuredAt, receivedAt);
        addWaterLevels(rows, tankId, p.waterLevel(), measuredAt, receivedAt);
        addSalinity(rows, tankId, p.waterLevel(), baselinePpt, measuredAt, receivedAt);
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
     * <h2>🔴 2026-08-02 정정 (S15P11E205-232) — 네 조합 중 둘이 뒤집혀 있었다</h2>
     *
     * <pre>
     * 아래 | 위   | value | status        옛 코드
     * true | true |   2   | HIGH          ← SENSOR_FAULT 로 잘못 저장하고 있었다
     * true | false|   1   | NORMAL        그대로
     * false| false|   0   | LOW           그대로
     * false| true |   9   | SENSOR_FAULT  ← HIGH 로 잘못 저장하고 있었다
     * </pre>
     *
     * <p><b>어느 접점이 위인지를 짐작했던 것이 원인이다.</b> {@code tankAbnormal}(GP9) 이
     * 정상 수위선 <b>위</b>에 달린 과수위 접점이다. 근거는 {@link TankLevelState} 에 있다 —
     * HW 펌웨어가 {@code tankNormal} 이 참일 때만 {@code tankAbnormal} 참을 과수위로 인정하고
     * 배수 펌프를 돌린다.
     *
     * <p>💡 <b>운영 진단에 직결된다.</b> 옛 코드에서 {@code SENSOR_FAULT} 가 나오는 조합은
     * {@code (true,true)} 하나뿐인데 그건 실제로 <b>과수위</b>다. 즉 지금까지 "수위 센서 고장"
     * 으로 보이던 것이 <b>물이 넘친 정상 동작</b>이었을 수 있다.
     *
     * <p>value 코드(0·1·2·9)와 status 문자열은 <b>바꾸지 않았다.</b> 어느 조합이 어디로 가는지만
     * 고친다. 조회 계층과 FE 표시가 쓰는 어휘를 건드리면 이 티켓의 범위를 벗어난다.
     *
     * @param lowerSubmerged 아래 접점 — payload 의 {@code tankNormal}
     * @param upperSubmerged 위 접점 — payload 의 {@code tankAbnormal}
     */
    /**
     * 염도 행. <b>측정값이 아니라 수위에서 역산한 파생값이다</b>({@link SalinityCalculator}).
     *
     * <p>하드웨어에 염도 센서가 없다 — {@code topics.py TELEMETRY_FIELDS} 에 salinity 가 없다.
     * 그래서 이 행만 원본 payload 에 대응하는 필드가 없고, 같은 payload 의
     * {@code waterLevel} 과 저장된 기준값에서 계산된다.
     *
     * <p><b>행을 만들지 않는 경우가 셋이다.</b> 어느 쪽도 0 이나 기본값으로 채우지 않는다 —
     * 채우면 그 값이 판정을 타고 알림까지 나간다.
     * <pre>
     * ① baselinePpt 가 null      기준값이 없다(온보딩 미입력 · tank_setting 행 없음)
     * ② 두 접점 중 하나가 null    수위 상태를 판정할 수 없다
     * ③ FAULT                    아래 노출인데 위 잠김 — 센서 고장. 높이를 고를 수 없다
     * </pre>
     *
     * <p>{@code status} 를 {@code DERIVED} 로 둔다. 다른 센서의 {@code RAW} 와 구분해야
     * 나중에 원본과 파생을 섞어 보지 않는다.
     *
     * <p>판정({@code stage})은 여기서 붙이지 않는다. {@code AlertPipeline} 이 도감 기반
     * 구간으로 이미 SALINITY 를 판정한다({@code SpeciesThresholdResolver}, {@code S15P11E205-234}).
     * 여기서 한 번 더 붙이면 임계값이 두 벌이 된다.
     */
    private static void addSalinity(List<SensorReading> rows, Long tankId,
                                    TelemetryPayload.WaterLevel w, BigDecimal baselinePpt,
                                    LocalDateTime measuredAt, LocalDateTime receivedAt) {
        if (baselinePpt == null) {
            return;   // 5초 주기라 로그를 남기면 폭발한다. 호출자가 기동 시 한 번 경고한다.
        }
        if (w == null || w.tankNormal() == null || w.tankAbnormal() == null) {
            return;
        }

        TankLevelState state = TankLevelState.of(w.tankNormal(), w.tankAbnormal());

        SalinityCalculator.estimatePpt(baselinePpt, state).ifPresent(ppt ->
                rows.add(row(tankId, SensorType.SALINITY, ppt,
                        UNIT_PPT, STATUS_DERIVED, measuredAt, receivedAt)));
    }

    private static SensorReading tankWaterRow(Long tankId, boolean lowerSubmerged, boolean upperSubmerged,
                                              LocalDateTime measuredAt, LocalDateTime receivedAt) {
        // 물리 판정은 TankLevelState 한 곳에만 둔다. 여기에 조건문을 다시 쓰면 규칙이 두 벌이 되고,
        // 두 벌이 되는 순간 한쪽만 고치는 사고가 난다 — 이 메서드가 그 사고의 실물이었다.
        TankLevelState state = TankLevelState.of(lowerSubmerged, upperSubmerged);

        if (state == TankLevelState.FAULT) {
            log.warn("[telemetry] 수위 센서 모순 (아래 노출인데 위 잠김) — 센서 고장 의심");
        }

        // 코드 인코딩도 TankLevelState 가 갖고 있다. 여기 switch 를 되살리지 마라 —
        // 알림 전이 판정이 이 코드를 거꾸로 읽어 상태를 되찾으므로(TankLevelState.ofLevelCode),
        // 두 벌이 되는 순간 저장과 판정이 서로 다른 상태를 보게 된다.
        int value = state.levelCode();

        String status = switch (state) {
            case LOW -> "LOW";
            case NORMAL -> "NORMAL";
            case OVERFILL -> "HIGH";
            case FAULT -> "SENSOR_FAULT";
        };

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
