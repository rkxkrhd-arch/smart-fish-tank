package com.smartfishtank.sensor.mapper;

import com.smartfishtank.sensor.domain.SalinityCalculator;
import com.smartfishtank.sensor.domain.SalinityGrades;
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
     * 염도 없이 매핑한다. {@code grades} 를 넘길 수 없는 호출자용이다.
     *
     * <p>🔴 <b>프로덕션에서 이 오버로드를 쓰지 마라.</b> SALINITY 행이 빠진다.
     * {@code TelemetryService} 는 4-인자 쪽을 부른다. 이 메서드는 염도가 관심사가 아닌
     * 테스트가 기준값을 만들지 않아도 되게 남겨 둔 것이다.
     */
    public static List<SensorReading> toReadings(TelemetryPayload p, Long tankId, LocalDateTime receivedAt) {
        return toReadings(p, tankId, receivedAt, null);
    }

    /**
     * @param grades 수위 등급별 염도 3값. {@code tank_setting} 에 굳혀 둔 것을 그대로 받는다
     *               ({@code S15P11E205-271}). {@code null} 이면 SALINITY 행을 만들지 않는다.
     *
     *               <p>🔴 <b>예전에는 기준 염도({@code BigDecimal})를 받아 여기서 곱했다.</b>
     *               계산이 {@code upsertBaselineFromSg} 로 옮겨 가면서 이 자리는 <b>고르기만</b>
     *               한다 — 매퍼가 물리를 알 이유가 없어졌다.
     */
    public static List<SensorReading> toReadings(TelemetryPayload p, Long tankId,
                                                 LocalDateTime receivedAt, SalinityGrades grades) {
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
        addSalinity(rows, tankId, p.waterLevel(), grades, measuredAt, receivedAt);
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
        //
        // 🔴 인자 순서: tankNormal 이 위, tankAbnormal 이 아래다(TankLevelState javadoc).
        //    이름이 위치를 반대로 말하므로 "normal 이 먼저니까 아래" 라고 읽고 바꾸지 마라.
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
     * 염도 행. <b>측정값이 아니라 수위에서 역산한 파생값이다</b>({@link SalinityCalculator}).
     *
     * <p>하드웨어에 염도 센서가 없다 — {@code topics.py TELEMETRY_FIELDS} 에 salinity 가 없다.
     * 그래서 이 행만 원본 payload 에 대응하는 필드가 없고, 같은 payload 의
     * {@code waterLevel} 과 저장된 기준값에서 계산된다.
     *
     * <p><b>행을 만들지 않는 경우가 둘이다.</b> 어느 쪽도 0 이나 기본값으로 채우지 않는다 —
     * 채우면 그 값이 판정을 타고 알림까지 나간다.
     * <pre>
     * ① grades 가 null           기준 염도를 넣은 적이 없다(tank_setting 의 세 컬럼이 비었다)
     * ② 두 접점 중 하나가 null    수위 등급을 판정할 수 없다
     * </pre>
     *
     * <p>🔴 <b>여기서 계산하지 않는다</b>({@code S15P11E205-271}). 세 값은
     * {@code tank_setting} 에 굳혀 둔 것이고 이 메서드는 수위 등급으로 <b>고르기만</b> 한다.
     * 여기서 다시 곱하면 저장값과 계산값 두 경로가 생기고, 접점 높이가 바뀐 뒤
     * 어느 쪽이 나가는지가 호출 순서로 정해진다.
     *
     * <p>🔴 <b>셋이었다. 2026-08-05 에 하나가 사라졌다.</b> 예전에는 센서 모순 조합을
     * {@code FAULT} 로 두고 염도를 건너뛰었는데, 그 조합이 <b>전체 이력의 5%(166건)</b> 이고
     * 지금 {@code CAUTION} 인 구간까지 {@code FAULT} 로 잘못 분류돼 <b>1148건에서 염도가 통째로
     * 비어 있었다.</b> 등급이 셋으로 정리되면서 모든 조합이 염도를 갖는다
     * ({@link TankLevelState} 의 페일세이프).
     *
     * <p>{@code status} 를 {@code DERIVED} 로 둔다. 다른 센서의 {@code RAW} 와 구분해야
     * 나중에 원본과 파생을 섞어 보지 않는다.
     *
     * <p>판정({@code stage})은 여기서 붙이지 않는다. {@code AlertPipeline} 이 도감 기반
     * 구간으로 이미 SALINITY 를 판정한다({@code SpeciesThresholdResolver}, {@code S15P11E205-234}).
     * 여기서 한 번 더 붙이면 임계값이 두 벌이 된다.
     */
    private static void addSalinity(List<SensorReading> rows, Long tankId,
                                    TelemetryPayload.WaterLevel w, SalinityGrades grades,
                                    LocalDateTime measuredAt, LocalDateTime receivedAt) {
        if (grades == null) {
            return;   // 5초 주기라 로그를 남기면 폭발한다. 호출자가 기동 시 한 번 경고한다.
        }
        if (w == null || w.tankNormal() == null || w.tankAbnormal() == null) {
            return;
        }

        TankLevelState state = TankLevelState.of(w.tankNormal(), w.tankAbnormal());

        BigDecimal ppt = grades.at(state);
        if (ppt == null) {
            return;
        }
        rows.add(row(tankId, SensorType.SALINITY, ppt,
                UNIT_PPT, STATUS_DERIVED, measuredAt, receivedAt));
    }

    private static SensorReading tankWaterRow(Long tankId, boolean upperWet, boolean lowerWet,
                                              LocalDateTime measuredAt, LocalDateTime receivedAt) {
        // 물리 판정은 TankLevelState 한 곳에만 둔다. 여기에 조건문을 다시 쓰면 규칙이 두 벌이 되고,
        // 두 벌이 되는 순간 한쪽만 고치는 사고가 난다 — 이 메서드가 그 사고의 실물이었다.
        TankLevelState state = TankLevelState.of(upperWet, lowerWet);

        // 위는 물에 닿았다는데 아래는 말랐다 — 물리적으로 불가능하므로 센서 하나가 고장이다.
        // 등급은 이미 DANGER 로 나왔다(페일세이프). 여기서는 진단을 위해 사실만 남긴다.
        // 5초 주기지만 전체 이력의 5% 라 로그가 폭발하지는 않는다.
        if (upperWet && !lowerWet) {
            log.warn("[telemetry] 수위 센서 모순 (위는 닿았는데 아래가 마름) — 센서 고장 의심. "
                    + "아래를 신뢰해 위험으로 판정한다");
        }

        // 코드·문자열 인코딩도 TankLevelState 가 갖고 있다. 여기 switch 를 되살리지 마라 —
        // 수위 알림이 이 코드를 거꾸로 읽어 등급을 되찾으므로(TankLevelState.ofLevelCode),
        // 두 벌이 되는 순간 저장과 판정이 서로 다른 등급을 보게 된다.
        //
        // 🔴 status 어휘가 2026-08-05 에 바뀌었다("HIGH"·"SENSOR_FAULT" 는 사라졌다).
        //    FE 가 이 문자열을 읽는 곳이 한 군데도 없어서 지금 정리했다 — mobile 은 수위를
        //    화면에 쓰지 않고 /sensors/latest 도 호출하지 않는다(2026-08-05 확인).
        return row(tankId, SensorType.WATER_LEVEL, BigDecimal.valueOf(state.levelCode()),
                UNIT_STATE, state.name(), measuredAt, receivedAt);
    }

    private static SensorReading row(Long tankId, SensorType type, BigDecimal value,
                                     String unit, String status,
                                     LocalDateTime measuredAt, LocalDateTime receivedAt) {
        // id 는 AUTO_INCREMENT 라 DB 가 채운다.
        return new SensorReading(null, tankId, type, value, unit, status, measuredAt, receivedAt);
    }
}
