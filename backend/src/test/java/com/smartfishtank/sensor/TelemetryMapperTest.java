package com.smartfishtank.sensor;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.sensor.domain.SalinityGrades;
import com.smartfishtank.sensor.dto.TelemetryPayload;
import com.smartfishtank.sensor.entity.SensorReading;
import com.smartfishtank.sensor.entity.SensorType;
import com.smartfishtank.sensor.mapper.TelemetryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * telemetry 페이로드 → {@code sensor_reading} 행 매핑.
 *
 * <p>브로커도 DB 도 필요 없다. 순수 파싱·변환만 검증한다.
 *
 * <p><b>1 메시지 → 최대 5행</b>이고, <b>없는 센서는 행을 만들지 않는다.</b>
 * 이게 이 계층에서 가장 중요한 규칙이다 — {@code null} 을 {@code 0.0} 으로 채우면
 * "수온 0도" 가 정상값처럼 저장되어 고장을 감지하기는커녕 가짜 정상값을 만든다.
 */
class TelemetryMapperTest {

    private static final Long TANK_ID = 1L;

    /** 수신 시각을 파라미터로 받는 이유: now() 를 내부에서 부르면 시간에 따라 테스트가 흔들린다. */
    private static final LocalDateTime RECEIVED_AT = LocalDateTime.of(2026, 7, 29, 5, 30, 0);

    private ObjectMapper om;

    @BeforeEach
    void setUp() {
        om = new ObjectMapper()
                // HW 가 필드를 추가해도 우리가 죽지 않아야 한다.
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    private List<SensorReading> map(String json) throws Exception {
        return TelemetryMapper.toReadings(om.readValue(json, TelemetryPayload.class), TANK_ID, RECEIVED_AT);
    }

    private Map<SensorType, SensorReading> byType(List<SensorReading> rows) {
        return rows.stream().collect(Collectors.toMap(SensorReading::getSensorType, Function.identity()));
    }

    // =====================================================================
    // 1. 실데이터 — 사용자가 EC2 실브로커에서 실제로 받은 페이로드
    // =====================================================================

    private static final String 실데이터 = """
            {"sequence":96,"measuredAt":"2026-07-29T23:23:27+09:00","temperature":20.62,
             "ph":null,
             "waterLevel":{"tankNormal":false,"tankAbnormal":true,"freshwaterAvailable":false},
             "ammonia":null}""";

    @Test
    @DisplayName("실데이터 — ph·ammonia 가 null 이므로 3행만 생긴다")
    void 실데이터_3행() throws Exception {
        List<SensorReading> rows = map(실데이터);

        assertThat(rows)
                .as("null 인 센서는 행을 만들지 않는다")
                .hasSize(3)
                .extracting(SensorReading::getSensorType)
                .containsExactlyInAnyOrder(
                        SensorType.TEMPERATURE, SensorType.WATER_LEVEL, SensorType.FRESHWATER_LEVEL);
    }

    @Test
    @DisplayName("실데이터 — null 센서가 0.0 행으로 둔갑하지 않는다")
    void 실데이터_가짜_정상값_없음() throws Exception {
        assertThat(map(실데이터))
                .as("PH·AMMONIA 행이 하나라도 있으면 null 을 0.0 으로 채운 것이다")
                .extracting(SensorReading::getSensorType)
                .doesNotContain(SensorType.PH, SensorType.AMMONIA);
    }

    @Test
    @DisplayName("실데이터 — 각 행의 value·unit·status")
    void 실데이터_행_내용() throws Exception {
        Map<SensorType, SensorReading> rows = byType(map(실데이터));

        SensorReading temp = rows.get(SensorType.TEMPERATURE);
        assertThat(temp.getValue()).isEqualByComparingTo("20.62");
        assertThat(temp.getUnit()).isEqualTo("C");
        // 정상/이상 판정은 어종 기준(marine_species)으로 나중에 한다. 수신 시점엔 판정 전이다.
        assertThat(temp.getStatus()).isEqualTo("RAW");

        // (tankNormal=false, tankAbnormal=true) → 위 센서만 마름 = 주의.
        // 🔴 이 실데이터가 EC2 에서 "수위 센서 고장" 으로 보이던 바로 그 조합이다.
        //    실제로는 물이 줄기 시작한 정상 동작이었고, 전체 이력에서 가장 흔하다(1148건).
        SensorReading water = rows.get(SensorType.WATER_LEVEL);
        assertThat(water.getValue()).isEqualByComparingTo("1");
        assertThat(water.getUnit()).isEqualTo("STATE");
        assertThat(water.getStatus()).isEqualTo("CAUTION");

        // freshwaterAvailable=false → 보충통 비어 있음
        SensorReading fresh = rows.get(SensorType.FRESHWATER_LEVEL);
        assertThat(fresh.getValue()).isEqualByComparingTo("0");
        assertThat(fresh.getStatus()).isEqualTo("EMPTY");
    }

    @Test
    @DisplayName("모든 행이 같은 tankId·measuredAt·receivedAt 을 공유한다")
    void 공통_필드() throws Exception {
        assertThat(map(실데이터)).allSatisfy(r -> {
            assertThat(r.getTankId()).isEqualTo(TANK_ID);
            assertThat(r.getReceivedAt()).isEqualTo(RECEIVED_AT);
            // uq_reading (tank_id, sensor_type, measured_at) 이 한 메시지 안에서 충돌하지 않으려면
            // sensor_type 이 서로 달라야 한다. measured_at 은 같아야 한다.
            assertThat(r.getMeasuredAt()).isNotNull();
        });
    }

    // =====================================================================
    // 2. measuredAt — KST 오프셋을 UTC 로
    // =====================================================================

    @Test
    @DisplayName("measuredAt 의 +09:00 오프셋을 UTC 로 변환한다")
    void measuredAt_UTC_변환() throws Exception {
        // "2026-07-29T23:23:27+09:00" 은 UTC 로 14:23:27 이다.
        // LocalDateTime.parse() 를 쓰면 파싱이 깨지거나 9시간이 조용히 틀어진다.
        assertThat(map(실데이터).get(0).getMeasuredAt())
                .isEqualTo(LocalDateTime.of(2026, 7, 29, 14, 23, 27));
    }

    @Test
    @DisplayName("measuredAt 이 미래여도 저장은 막지 않는다 — 지금 Pico 시계가 9시간 미래다")
    void 미래_시각도_저장한다() throws Exception {
        // +09:00 이중 적용으로 보이는 HW 버그. 오늘은 보류하고 그대로 저장한다.
        // 다만 stale 판정을 붙일 때는 age 가 음수라 영원히 "신선함" 이 되므로 먼저 고쳐야 한다.
        assertThat(map(실데이터)).isNotEmpty();
    }

    // =====================================================================
    // 3. 수위 조합 4가지
    // =====================================================================

    private String waterLevelJson(String normal, String abnormal) {
        return """
                {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00",
                 "waterLevel":{"tankNormal":%s,"tankAbnormal":%s,"freshwaterAvailable":true}}"""
                .formatted(normal, abnormal);
    }

    @Test
    @DisplayName("(위 닿음, 아래 닿음) → NORMAL(2) — 기준 수위 이상이다")
    void 수위_정상() throws Exception {
        // 🔴 2026-08-05 정정. tankNormal 이 위, tankAbnormal 이 아래고 true 가 "물에 닿음" 이다.
        //    그전에는 이 조합을 과수위(HIGH)로 저장했다 — 전체 이력 894건이 그렇게 쌓였다.
        SensorReading r = byType(map(waterLevelJson("true", "true"))).get(SensorType.WATER_LEVEL);
        assertThat(r.getValue()).isEqualByComparingTo("2");
        assertThat(r.getStatus()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("(위 마름, 아래 닿음) → CAUTION(1) — 물이 줄기 시작했다")
    void 수위_주의() throws Exception {
        // 🔴 이 조합이 전체 이력에서 가장 많다(1148건). 그런데 옛 코드는 SENSOR_FAULT 로
        //    저장했고, FAULT 는 염도 산출에서 제외돼 그 구간의 염도가 통째로 비어 있었다.
        SensorReading r = byType(map(waterLevelJson("false", "true"))).get(SensorType.WATER_LEVEL);
        assertThat(r.getValue()).isEqualByComparingTo("1");
        assertThat(r.getStatus()).isEqualTo("CAUTION");
    }

    @Test
    @DisplayName("(위 마름, 아래 마름) → DANGER(0) — 아래 센서에도 물이 없다")
    void 수위_위험() throws Exception {
        SensorReading r = byType(map(waterLevelJson("false", "false"))).get(SensorType.WATER_LEVEL);
        assertThat(r.getValue()).isEqualByComparingTo("0");
        assertThat(r.getStatus()).isEqualTo("DANGER");
    }

    @Test
    @DisplayName("🔴 (위 닿음, 아래 마름) → DANGER(0) — 불가능 조합이지만 페일세이프로 위험이다")
    void 수위_모순은_페일세이프로_위험이다() throws Exception {
        // 물이 아래를 채우지 않고 위에만 있을 수는 없다. 즉 센서 하나가 고장이다.
        // 그런데 전체 이력의 5%(166건)로 실제 발생하고, 옛 코드는 이것을 NORMAL 로 저장했다 —
        // 마른 어항을 정상으로 보고하고 있었을 수 있다는 뜻이다.
        // 아래 센서를 신뢰한다: 거짓 경보는 회복되지만 물고기는 되살릴 수 없다.
        SensorReading r = byType(map(waterLevelJson("true", "false"))).get(SensorType.WATER_LEVEL);
        assertThat(r.getValue()).isEqualByComparingTo("0");
        assertThat(r.getStatus()).isEqualTo("DANGER");
    }

    // =====================================================================
    // 4. null 내성 — 센서 고장 시 필드가 null 로 온다(HW 확답)
    // =====================================================================

    @Test
    @DisplayName("waterLevel 객체 자체가 null 이어도 NPE 없이 나머지가 저장된다")
    void waterLevel_객체가_null() throws Exception {
        // 바깥(waterLevel)을 확인하지 않고 안(tankNormal)으로 들어가면 NPE 다.
        // 그 NPE 가 MQTT 콜백 스레드에서 터지면 Paho 가 연결을 끊고 그 뒤로 아무것도 안 들어온다.
        String json = """
                {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00",
                 "temperature":24.02,"ph":8.18,"waterLevel":null,"ammonia":"SAFE"}""";

        List<SensorReading> rows = map(json);

        assertThat(rows).extracting(SensorReading::getSensorType)
                .containsExactlyInAnyOrder(SensorType.TEMPERATURE, SensorType.PH, SensorType.AMMONIA)
                .doesNotContain(SensorType.WATER_LEVEL, SensorType.FRESHWATER_LEVEL);
    }

    @Test
    @DisplayName("waterLevel 안의 필드만 null 이어도 견딘다")
    void waterLevel_내부만_null() throws Exception {
        String json = """
                {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00",
                 "waterLevel":{"tankNormal":null,"tankAbnormal":null,"freshwaterAvailable":true}}""";

        assertThatCode(() -> map(json)).doesNotThrowAnyException();

        // 어항 수위는 판정 불가 → 행 없음. 보충통은 값이 있으니 행이 생긴다.
        assertThat(map(json)).extracting(SensorReading::getSensorType)
                .containsExactly(SensorType.FRESHWATER_LEVEL);
    }

    @Test
    @DisplayName("모르는 ammonia 값은 그 행만 건너뛰고 나머지는 저장된다")
    void 미지_암모니아값() throws Exception {
        String json = """
                {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00",
                 "temperature":24.02,"ammonia":"CAUTION"}""";

        assertThat(map(json)).extracting(SensorReading::getSensorType)
                .containsExactly(SensorType.TEMPERATURE);
    }

    @Test
    @DisplayName("센서가 전부 null 이면 빈 목록 — 예외가 아니다")
    void 전부_null() throws Exception {
        String json = """
                {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00",
                 "temperature":null,"ph":null,"waterLevel":null,"ammonia":null}""";

        assertThat(map(json)).isEmpty();
    }

    // =====================================================================
    // 5. 전 필드 정상 — 5행
    // =====================================================================

    @Test
    @DisplayName("모든 센서가 살아 있으면 5행")
    void 전부_정상_5행() throws Exception {
        String json = """
                {"sequence":43,"measuredAt":"2026-07-29T23:23:27+09:00",
                 "temperature":24.02,"ph":8.18,
                 "waterLevel":{"tankNormal":true,"tankAbnormal":false,"freshwaterAvailable":true},
                 "ammonia":"SAFE"}""";

        Map<SensorType, SensorReading> rows = byType(map(json));

        assertThat(rows).hasSize(5);
        assertThat(rows.get(SensorType.PH).getValue()).isEqualByComparingTo("8.18");
        assertThat(rows.get(SensorType.PH).getUnit()).isEqualTo("pH");

        // 암모니아는 ppm 이 아니라 서수를 넣는다. SAFE → 0
        assertThat(rows.get(SensorType.AMMONIA).getValue()).isEqualByComparingTo("0");
        assertThat(rows.get(SensorType.AMMONIA).getUnit()).isEqualTo("LEVEL");
        assertThat(rows.get(SensorType.AMMONIA).getStatus()).isEqualTo("SAFE");

        assertThat(rows.get(SensorType.FRESHWATER_LEVEL).getValue()).isEqualByComparingTo("1");
        assertThat(rows.get(SensorType.FRESHWATER_LEVEL).getStatus()).isEqualTo("AVAILABLE");
    }

    // =====================================================================
    // 6. DTO 자체
    // =====================================================================

    @Test
    @DisplayName("모르는 필드가 들어와도 파싱이 깨지지 않는다")
    void 미지_필드_무시() throws Exception {
        String json = """
                {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00","temperature":24.02,
                 "schemaVersion":"2.0","uptimeSeconds":318,"errors":[]}""";

        assertThatCode(() -> map(json)).doesNotThrowAnyException();
        assertThat(map(json)).hasSize(1);
    }

    @Test
    @DisplayName("DTO 필드는 전부 래퍼 타입이어야 한다 — null 이 0.0 으로 채워지면 안 된다")
    void DTO_는_래퍼타입() throws Exception {
        TelemetryPayload p = om.readValue("""
                {"sequence":null,"measuredAt":"2026-07-29T23:23:27+09:00",
                 "temperature":null,"ph":null,"ammonia":null,"waterLevel":null}""",
                TelemetryPayload.class);

        // double 이었다면 여기가 0.0 이 되어 "수온 0도" 가 정상값처럼 저장된다.
        assertThat(p.temperature()).isNull();
        assertThat(p.ph()).isNull();
        assertThat(p.sequence()).isNull();
        assertThat(p.ammonia()).isNull();
        assertThat(p.waterLevel()).isNull();
    }

    // =====================================================================
    // 7. 염도 파생행 (S15P11E205-248)
    //
    //    하드웨어에 염도 센서가 없다 — topics.py TELEMETRY_FIELDS 에 salinity 가 없다.
    //    이 행만 payload 에 대응 필드가 없고, 같은 payload 의 waterLevel 과
    //    저장된 기준값에서 증발 보존으로 역산된다.
    // =====================================================================

    /** SG 1.023 을 ppt 로 환산한 값. 온보딩 기본값이 실제로 이 값으로 저장된다. */
    private static final BigDecimal BASELINE_PPT = new BigDecimal("30.5600");

    /**
     * 기준 염도로 3값을 만들어 넘긴다.
     *
     * <p>매퍼는 이제 기준값이 아니라 <b>등급별 3값</b>을 받는다({@code S15P11E205-271}) —
     * 곱셈이 {@code TankBaselineRepository.upsertBaselineFromSg} 로 옮겨 갔기 때문이다.
     * 이 헬퍼가 프로덕션과 같은 경로({@link SalinityGrades#of})로 3값을 만들므로,
     * 아래 테스트들이 기대하는 ppt 숫자는 그대로 유지된다.
     */
    private List<SensorReading> mapWithBaseline(String json, BigDecimal baselinePpt) throws Exception {
        SalinityGrades grades = SalinityGrades.of(baselinePpt).orElse(null);
        return TelemetryMapper.toReadings(
                om.readValue(json, TelemetryPayload.class), TANK_ID, RECEIVED_AT, grades);
    }

    /**
     * 두 센서 모두 물에 닿음 = 정상. 대표 높이가 기준 수위라 염도가 기준 그대로다.
     *
     * <p>🔴 {@code tankNormal} 이 <b>위</b>, {@code tankAbnormal} 이 <b>아래</b>고
     * {@code true} 가 "물에 닿음" 이다. 이름이 위치를 반대로 말한다({@code TankLevelState}).
     */
    private static final String 정상수위 = """
            {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00","temperature":25.0,
             "waterLevel":{"tankNormal":true,"tankAbnormal":true,"freshwaterAvailable":true}}""";

    /** 위만 마름 = 주의. 물이 줄어 염도가 기준보다 높다. 전체 이력에서 가장 많은 조합이다. */
    private static final String 주의수위 = """
            {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00","temperature":25.0,
             "waterLevel":{"tankNormal":false,"tankAbnormal":true,"freshwaterAvailable":true}}""";

    /** 둘 다 마름 = 위험. 더 줄어 염도가 더 높다. */
    private static final String 위험수위 = """
            {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00","temperature":25.0,
             "waterLevel":{"tankNormal":false,"tankAbnormal":false,"freshwaterAvailable":true}}""";

    /** 위는 닿았는데 아래가 마름 = 물리적으로 불가능. 센서 고장이고 페일세이프로 위험이다. */
    private static final String 센서모순 = """
            {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00","temperature":25.0,
             "waterLevel":{"tankNormal":true,"tankAbnormal":false,"freshwaterAvailable":true}}""";

    @Test
    @DisplayName("기준값이 있으면 SALINITY 행이 생긴다 — 단위는 ppt")
    void 염도_행_생성() throws Exception {
        Map<SensorType, SensorReading> rows = byType(mapWithBaseline(정상수위, BASELINE_PPT));

        assertThat(rows).containsKey(SensorType.SALINITY);

        SensorReading salinity = rows.get(SensorType.SALINITY);
        assertThat(salinity.getUnit())
                .as("ppt 여야 한다 — SG 면 marine_species(26.60~33.20) 와 비교가 성립하지 않는다")
                .isEqualTo("ppt");
        assertThat(salinity.getStatus())
                .as("측정값이 아니라 파생값이라는 표시")
                .isEqualTo("DERIVED");
    }

    @Test
    @DisplayName("🔴 기준값이 null 이면 SALINITY 행을 만들지 않는다 — 0 으로 채우면 알림까지 나간다")
    void 기준값_없으면_행_없음() throws Exception {
        assertThat(byType(mapWithBaseline(정상수위, null)))
                .doesNotContainKey(SensorType.SALINITY);
    }

    @Test
    @DisplayName("기존 3-인자 오버로드는 SALINITY 를 만들지 않는다 — 프로덕션은 4-인자를 쓴다")
    void 오버로드_호환() throws Exception {
        assertThat(byType(map(정상수위)))
                .doesNotContainKey(SensorType.SALINITY);
    }

    @Test
    @DisplayName("정상 등급에서는 기준값이 그대로 나온다 — 대표 높이가 기준 수위와 같다")
    void 정상수위_기준값_유지() throws Exception {
        // WaterLevelGeometry: NORMAL 대표높이 = BASELINE_LEVEL_CM = 29.0
        // S1 = S0 × 29.0/29.0 = S0
        //
        // 🔴 이 줄이 접점 상수를 고칠 때의 안전망이다. NORMAL 의 대표 높이를 h0 아닌 값으로
        //    (예: 두 접점의 중점) 바꾸면 여기가 깨진다 — 정상인데 염도가 기준과 다르게 나오는
        //    상태를 조용히 통과시키지 않는다.
        //
        // ⚠️ UPPER_CONTACT_CM 과는 무관하다. 2026-08-06 실측으로 baseline 이 위 접점보다
        //    3.0cm 높다는 것이 확인됐다 — 둘을 같게 맞춰서 이 테스트를 통과시키지 마라.
        assertThat(byType(mapWithBaseline(정상수위, BASELINE_PPT)).get(SensorType.SALINITY).getValue())
                .isEqualByComparingTo("30.5600");
    }

    @Test
    @DisplayName("주의 등급에서는 염도가 올라간다 — 물이 줄어도 소금은 남는다")
    void 주의수위_농축() throws Exception {
        // S1 = 30.56 × 29.0/23.75 = 37.3154
        BigDecimal ppt = byType(mapWithBaseline(주의수위, BASELINE_PPT)).get(SensorType.SALINITY).getValue();

        assertThat(ppt).isGreaterThan(BASELINE_PPT);
        assertThat(ppt).isEqualByComparingTo("37.3154");
    }

    @Test
    @DisplayName("위험 등급에서는 염도가 더 올라간다 — 방향이 뒤집히면 물리적으로 거짓이다")
    void 위험수위_더_농축() throws Exception {
        // S1 = 30.56 × 29.0/21.5 = 41.2205
        BigDecimal ppt = byType(mapWithBaseline(위험수위, BASELINE_PPT)).get(SensorType.SALINITY).getValue();

        assertThat(ppt).isEqualByComparingTo("41.2205");
    }

    @Test
    @DisplayName("🔴 세 등급의 염도가 정상 < 주의 < 위험 순이다 — 2026-08-05 까지 뒤집혀 있었다")
    void 세_등급이_단조롭게_오른다() throws Exception {
        BigDecimal 정 = byType(mapWithBaseline(정상수위, BASELINE_PPT)).get(SensorType.SALINITY).getValue();
        BigDecimal 주 = byType(mapWithBaseline(주의수위, BASELINE_PPT)).get(SensorType.SALINITY).getValue();
        BigDecimal 위 = byType(mapWithBaseline(위험수위, BASELINE_PPT)).get(SensorType.SALINITY).getValue();

        // 그전에는 정상에 세 값 중 가장 낮은 26.3927 이 들어갔다 —
        // "물이 줄었는데 염도가 내려간다" 를 저장하고 있었던 것이다.
        assertThat(정).isLessThan(주);
        assertThat(주).isLessThan(위);
        assertThat(정).as("정상은 기준 염도 그대로다").isEqualByComparingTo(BASELINE_PPT);
    }

    @Test
    @DisplayName("🔴 센서 모순 조합에서도 염도 행을 만든다 — 예전에는 여기서 값이 통째로 비었다")
    void 센서모순도_행을_만든다() throws Exception {
        Map<SensorType, SensorReading> rows = byType(mapWithBaseline(센서모순, BASELINE_PPT));

        // FAULT 가 있던 시절에는 이 조합에서 SALINITY 를 만들지 않았고, 등급이 뒤집혀 있어서
        // 실제로는 주의 구간 1148건까지 그 경로로 빠졌다. 이제 모든 조합이 값을 갖는다.
        assertThat(rows).containsKey(SensorType.SALINITY);
        assertThat(rows.get(SensorType.SALINITY).getValue())
                .as("페일세이프로 위험이라 염도도 가장 높게 추정한다").isEqualByComparingTo("41.2205");
        assertThat(rows.get(SensorType.WATER_LEVEL).getStatus()).isEqualTo("DANGER");
    }

    @Test
    @DisplayName("두 접점 중 하나라도 null 이면 SALINITY 행을 만들지 않는다")
    void 접점_결측이면_행_없음() throws Exception {
        String 접점하나 = """
                {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00","temperature":25.0,
                 "waterLevel":{"tankNormal":true,"tankAbnormal":null,"freshwaterAvailable":true}}""";

        assertThat(byType(mapWithBaseline(접점하나, BASELINE_PPT)))
                .doesNotContainKey(SensorType.SALINITY);
    }

    @Test
    @DisplayName("waterLevel 자체가 없으면 SALINITY 행을 만들지 않는다")
    void 수위_없으면_행_없음() throws Exception {
        String 수위없음 = """
                {"sequence":1,"measuredAt":"2026-07-29T23:23:27+09:00","temperature":25.0}""";

        assertThat(byType(mapWithBaseline(수위없음, BASELINE_PPT)))
                .doesNotContainKey(SensorType.SALINITY);
    }
}
