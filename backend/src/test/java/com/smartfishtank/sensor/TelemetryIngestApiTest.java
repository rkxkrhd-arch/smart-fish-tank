package com.smartfishtank.sensor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * telemetry 주입 엔드포인트. <b>여기서 고정하는 것은 도달 가능성</b>이다.
 *
 * <h2>왜 슬라이스가 아니라 {@code @SpringBootTest} 인가</h2>
 *
 * 이 엔드포인트의 위험은 로직이 아니라 <b>보안 체인</b>에 있다. {@code /api/v1/ingest/**} 는
 * {@code SecurityConfig.deviceFilterChain}(@Order 1) 이 가로채고, 앱용 JWT 체인과 다른
 * 인증({@code X-Device-Key})을 쓴다. 체인이 조용히 어긋나면 <b>컨트롤러는 호출조차 되지 않고</b>
 * 401 만 나간다 — 로그도 안 남는다. 슬라이스 테스트로는 절대 잡히지 않는다.
 *
 * <p>-228 이 조회 계층을 1,000줄 넘게 만들고도 프로덕션 호출자가 0건이라 한 번도 실행되지 않은 채
 * 모든 검사를 통과한 적이 있다. 이 클래스가 막으려는 것이 정확히 그것이다.
 *
 * <p>⚠️ 이 클래스는 <b>메모리를 많이 쓴다</b>(MySQL 컨테이너 + 전체 컨텍스트).
 * 실행은 {@code /tmp/e205/runtest.sh} 로만 한다 — flock 이 세션을 줄 세운다.
 *
 * <p>⚠️ {@code device.api-key} 는 기본값이 빈 문자열이라 필터가 무조건 통과시킨다
 * ({@code DeviceApiKeyFilter} 가 경고 로그만 남긴다). 그래서 이 테스트는 헤더 없이 부른다.
 * 키가 <b>설정된</b> 상태에서 틀린 키가 401 이 되는지는 별도 컨텍스트가 필요해 여기서 다루지 않는다.
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "mqtt.enabled=false",
        "fcm.enabled=false",
        "sensor.rollup.rebuild-on-startup=false"
})
@AutoConfigureMockMvc
class TelemetryIngestApiTest {

    /** 싱글턴 컨테이너 — {@code @Testcontainers} 의 클래스 단위 수명은 캐시된 컨텍스트를 죽은 포트에 붙인다. */
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    static {
        MYSQL.start();
    }

    private static final String PATH = "/api/v1/ingest/telemetry";

    /** {@code TelemetryService.DEMO_TANK_ID}. 주입 대상 어항은 본문으로 고를 수 없다. */
    private static final long DEMO_TANK_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * 매번 다른 측정 시각을 쓴다. {@code uq_reading (tank_id, sensor_type, measured_at)} 때문에
     * 같은 값으로 두 번 넣으면 두 번째가 조용히 무시되고(중복 로그만 남는다) 단언이 무너진다.
     */
    private static String uniqueMeasuredAt() {
        return OffsetDateTime.now(ZoneOffset.UTC)
                .minusSeconds(ThreadLocalRandom.current().nextLong(1, 100_000))
                .truncatedTo(ChronoUnit.MILLIS)
                .toString();
    }

    private static String payload(String measuredAt, double temperature) {
        return """
                {
                  "sequence": 900001,
                  "measuredAt": "%s",
                  "temperature": %s,
                  "ph": 8.1,
                  "ammonia": "SAFE",
                  "waterLevel": {
                    "tankNormal": true,
                    "tankAbnormal": true,
                    "freshwaterAvailable": true
                  }
                }
                """.formatted(measuredAt, temperature);
    }

    private long countReadings(String measuredAt) {
        // 저장은 UTC LocalDateTime 이라 오프셋을 떼고 비교한다.
        String utc = OffsetDateTime.parse(measuredAt)
                .withOffsetSameInstant(ZoneOffset.UTC)
                .toLocalDateTime()
                .toString()
                .replace('T', ' ');
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM sensor_reading WHERE tank_id = ? AND measured_at = ?",
                Long.class, DEMO_TANK_ID, utc);
    }

    @Test
    @DisplayName("경로가 스프링에 잡히고 디바이스 체인을 통과한다 — X-User-Id 없이 200")
    void reachable() throws Exception {
        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(uniqueMeasuredAt(), 25.4)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @DisplayName("주입한 telemetry 가 실제로 sensor_reading 이 된다")
    void persists() throws Exception {
        String measuredAt = uniqueMeasuredAt();
        assertThat(countReadings(measuredAt)).isZero();

        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(measuredAt, 29.7)))
                .andExpect(status().isOk());

        // 수온·pH·암모니아·어항수위·보충통 — 매퍼가 만드는 행 수만큼 들어간다.
        assertThat(countReadings(measuredAt)).isGreaterThan(0);
    }

    @Test
    @DisplayName("깨진 JSON 도 500 이 아니라 200 이다 — handle() 이 삼키고 로그만 남긴다")
    void brokenJsonDoesNotBlowUp() throws Exception {
        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ this is not json"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("measuredAt 이 없으면 아무 행도 만들지 않는다 — 그래도 200")
    void missingMeasuredAtStoresNothing() throws Exception {
        long before = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sensor_reading WHERE tank_id = ?", Long.class, DEMO_TANK_ID);

        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sequence": 900002, "temperature": 25.0}
                                """))
                .andExpect(status().isOk());

        long after = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sensor_reading WHERE tank_id = ?", Long.class, DEMO_TANK_ID);
        assertThat(after).isEqualTo(before);
    }
}
