package com.smartfishtank.onboarding;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code sensorTankId} 대비책 — {@code device} 에 ACTIVE 행이 없을 때.
 *
 * <p>운영 DB 에는 V20260730_1 이 심은 JETSON 디바이스가 항상 ACTIVE 라 이 분기는
 * <b>아직 아무도 밟아보지 않았다.</b> 기기를 폐기(REVOKED)하거나 DB 를 갈아엎으면 바로 여기로 온다.
 *
 * <p>{@link OnboardingTestSupport} 를 물려받지 않고 컨테이너를 따로 띄우는 이유 —
 * 이 클래스는 {@code device} 를 REVOKED 로 바꾸고 어항을 하나 더 심어야 한다.
 * 그 상태가 루프 테스트 쪽으로 새면 그쪽 기대값(정상 경로의 sensorTankId)이
 * 실행 순서에 따라 흔들린다. DB 를 아예 분리하는 편이 싸다.
 *
 * <p>설정값을 기본값 1 이 아닌 {@link #CONFIGURED_SENSOR_TANK_ID} 로 두는 것도 의도다.
 * 1 로 두면 "설정값을 읽었다" 와 "우연히 1번 어항이 나왔다" 를 구분할 수 없다.
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "mqtt.enabled=false",
        "fcm.enabled=false",
        "app.sensor-tank-id=777"
})
@AutoConfigureMockMvc
@Testcontainers
class OnboardingSensorTankFallbackTest {

    private static final long CONFIGURED_SENSOR_TANK_ID = 777L;

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void revokeDevicesAndPrepareConfiguredTank() {
        // 어떤 device 도 ACTIVE 가 아닌 상태 = 대비책이 발동하는 조건.
        jdbc.update("UPDATE device SET status = 'REVOKED'");

        // 설정값이 가리키는 어항은 실제로 있어야 한다 — tank_member 에 FK 가 걸려 있다.
        // 데모 시드 사용자(user_id=1)를 소유자로 쓴다.
        jdbc.update("""
                INSERT INTO tank (tank_id, owner_id, name, created_at, updated_at)
                VALUES (?, 1, '설정값 센서 어항', NOW(3), NOW(3))
                ON DUPLICATE KEY UPDATE tank_id = tank_id
                """, CONFIGURED_SENSOR_TANK_ID);
    }

    @Test
    @DisplayName("ACTIVE 기기가 없으면 설정값으로 떨어진다")
    void fallsBackToConfiguredTankWhenNoActiveDevice() throws Exception {
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM device WHERE status = 'ACTIVE'", Integer.class)).isZero();

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(onboardingBody()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.sensorTankId").value(CONFIGURED_SENSOR_TANK_ID));
    }

    /** 대비책으로 떨어진 뒤에도 알림 배선(센서 어항 구성원)은 그대로 걸려야 한다. */
    @Test
    @DisplayName("대비책 어항에도 구성원으로 등록된다")
    void becomesMemberOfFallbackTank() throws Exception {
        String body = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(onboardingBody()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        long userId = ((Number) JsonPath.parse(body).read("$.data.userId")).longValue();

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM tank_member WHERE tank_id = ? AND user_id = ?",
                Integer.class, CONFIGURED_SENSOR_TANK_ID, userId)).isEqualTo(1);
    }

    /**
     * 설정값이 <b>없는 어항</b>을 가리키면 4번 INSERT({@code tank_member}) 가 외래키 위반으로 터진다.
     * 그 시점에는 {@code user} 와 {@code tank} 가 이미 들어가 있으므로,
     * <b>여기서 진짜 트랜잭션 롤백이 일어나야 한다.</b>
     *
     * <p>다른 롤백 테스트는 어종 검증이 INSERT 앞에 있어 되돌릴 것이 애초에 없다 —
     * 즉 {@code @Transactional} 자체는 검증되지 않는다. 이 테스트가 그 구멍을 메운다.
     * 애노테이션을 떼면 여기서 고아 user·tank 가 남는다.
     *
     * <p>⚠️ 응답이 5xx(C500)인 것은 <b>보고 대상</b>이다. 설정 실수인데 서버 오류로 나간다.
     *    다만 이 테스트가 고정하는 것은 응답 코드가 아니라 "아무 행도 남지 않는다" 쪽이다.
     */
    @Test
    @DisplayName("설정값 어항이 없으면 이미 넣은 user 와 tank 까지 되돌아간다")
    void rollsBackUserAndTankWhenConfiguredTankMissing() throws Exception {
        jdbc.update("DELETE FROM tank_member WHERE tank_id = ?", CONFIGURED_SENSOR_TANK_ID);
        jdbc.update("DELETE FROM tank_setting WHERE tank_id = ?", CONFIGURED_SENSOR_TANK_ID);
        jdbc.update("DELETE FROM tank WHERE tank_id = ?", CONFIGURED_SENSOR_TANK_ID);

        long usersBefore = count("`user`");
        long tanksBefore = count("tank");
        long membersBefore = count("tank_member");
        long settingsBefore = count("tank_setting");

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(onboardingBody()))
                .andExpect(status().is5xxServerError());

        assertThat(count("`user`")).as("고아 user 가 남으면 안 된다").isEqualTo(usersBefore);
        assertThat(count("tank")).as("고아 tank 가 남으면 안 된다").isEqualTo(tanksBefore);
        assertThat(count("tank_member")).isEqualTo(membersBefore);
        assertThat(count("tank_setting")).isEqualTo(settingsBefore);
    }

    /** ACTIVE 기기가 다시 생기면 설정값이 아니라 DB 를 따라간다 — 대비책은 대비책일 뿐이다. */
    @Test
    @DisplayName("ACTIVE 기기가 있으면 설정값을 무시하고 그 어항을 쓴다")
    void activeDeviceWinsOverConfiguredValue() throws Exception {
        jdbc.update("UPDATE device SET status = 'ACTIVE' WHERE device_type = 'JETSON'");
        Long activeDeviceTankId = jdbc.queryForObject("""
                SELECT tank_id FROM device WHERE status = 'ACTIVE' ORDER BY device_id LIMIT 1
                """, Long.class);
        assertThat(activeDeviceTankId).isNotEqualTo(CONFIGURED_SENSOR_TANK_ID);

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(onboardingBody()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.sensorTankId").value(activeDeviceTankId));
    }

    /** 어종 번호는 DB 에서 가져온다 — AUTO_INCREMENT 라 환경마다 다르다. */
    private String onboardingBody() {
        Long speciesId = jdbc.queryForObject(
                "SELECT species_id FROM marine_species ORDER BY species_id LIMIT 1", Long.class);
        return """
                {"salinity": 1.023, "volumeLiter": 60, "livestock": [{"speciesId": %d, "quantity": 1}]}
                """.formatted(speciesId);
    }

    private long count(String table) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }
}
