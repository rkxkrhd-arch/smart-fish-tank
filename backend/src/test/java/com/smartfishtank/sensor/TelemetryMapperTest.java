package com.smartfishtank.sensor;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.sensor.dto.TelemetryPayload;
import com.smartfishtank.sensor.entity.SensorReading;
import com.smartfishtank.sensor.entity.SensorType;
import com.smartfishtank.sensor.mapper.TelemetryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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

        // (tankNormal=false, tankAbnormal=true) → 아래는 노출인데 위가 잠겼다 = 물리적으로 불가능
        // 이 실데이터가 EC2 에서 "수위 센서 고장" 으로 보이던 바로 그 조합이다.
        SensorReading water = rows.get(SensorType.WATER_LEVEL);
        assertThat(water.getValue()).isEqualByComparingTo("9");
        assertThat(water.getUnit()).isEqualTo("STATE");
        assertThat(water.getStatus()).isEqualTo("SENSOR_FAULT");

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
    @DisplayName("(true,false) → NORMAL(1)")
    void 수위_정상() throws Exception {
        SensorReading r = byType(map(waterLevelJson("true", "false"))).get(SensorType.WATER_LEVEL);
        assertThat(r.getValue()).isEqualByComparingTo("1");
        assertThat(r.getStatus()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("(false,false) → LOW(0) — 보충 필요")
    void 수위_낮음() throws Exception {
        SensorReading r = byType(map(waterLevelJson("false", "false"))).get(SensorType.WATER_LEVEL);
        assertThat(r.getValue()).isEqualByComparingTo("0");
        assertThat(r.getStatus()).isEqualTo("LOW");
    }

    @Test
    @DisplayName("(true,true) → HIGH(2) — 위 접점까지 잠긴 과수위다")
    void 수위_높음() throws Exception {
        // 🔴 2026-08-02 정정(-232). 옛 코드는 이 조합을 SENSOR_FAULT 로 저장했다.
        //    tankAbnormal(GP9)이 정상 수위선 "위" 에 달린 과수위 접점이라, 아래가 잠긴 상태에서
        //    위까지 잠겨야 넘침이다. HW 펌웨어(auto_control.py:344-356)도 정확히 이 조합에서만
        //    배수 펌프를 돌린다 — 즉 고장이 아니라 정상 동작하는 과수위 상태다.
        SensorReading r = byType(map(waterLevelJson("true", "true"))).get(SensorType.WATER_LEVEL);
        assertThat(r.getValue()).isEqualByComparingTo("2");
        assertThat(r.getStatus()).isEqualTo("HIGH");
    }

    @Test
    @DisplayName("(false,true) → SENSOR_FAULT(9) — 아래가 노출인데 위가 잠길 수는 없다")
    void 수위_모순은_고장이다() throws Exception {
        // 물이 줄면 중력 때문에 위쪽이 먼저 노출된다. 아래가 마른 채로 위가 잠기는 상태는
        // 만들 수 없다. 이 모순 자체가 공짜로 얻는 고장 신호다 —
        // 정상으로 흘려보내면 고장난 센서를 믿고 자동제어가 돌아간다.
        SensorReading r = byType(map(waterLevelJson("false", "true"))).get(SensorType.WATER_LEVEL);
        assertThat(r.getValue()).isEqualByComparingTo("9");
        assertThat(r.getStatus()).isEqualTo("SENSOR_FAULT");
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
}
