package com.smartfishtank.onboarding;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code -249} 장치 제어 API — 자동제어 축과 실제 전원을 한 응답에 합친다.
 *
 * <p>패키지 선택 이유는 {@link TankSettingApiTest} 클래스 주석과 같다 — 컨테이너 재사용.
 *
 * <h2>이 테스트가 지키는 것</h2>
 *
 * <pre>
 * ① 칸이 항상 3개다 (냉각팬 · 에어펌프 · 물펌프). HEATER·FEEDER 는 없다
 * ② autoEnabled 와 power 가 서로 다른 값일 수 있다 — 합치면 안 된다
 * ③ 장치 어휘 → 센서 축 변환이 백엔드에 있다 (airPump → phAmmonia)
 * </pre>
 */
@DisplayName("장치 제어 API")
class DeviceControlApiTest extends OnboardingTestSupport {

    private static final String PATH = "/api/v1/tanks/%d/devices";

    private static final String ALL_ON = """
            {"coolingFan":true,"airPump":true,"waterPump":true}
            """;

    private long tankId;
    private long ownerId;

    @BeforeEach
    void createFixture() {
        ownerId = createUser("device-owner-" + System.nanoTime() + "@e205.com", "장치주인");
        tankId = createTank(ownerId, "장치어항-" + System.nanoTime());
        addMember(tankId, ownerId);
    }

    private ResultActions putDevices(String body) throws Exception {
        return mockMvc.perform(put(PATH.formatted(tankId))
                .header("X-User-Id", ownerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions getDevices() throws Exception {
        return mockMvc.perform(get(PATH.formatted(tankId)).header("X-User-Id", ownerId));
    }

    // =================================================================
    // 응답 모양 — 고정 길이·고정 순서
    // =================================================================

    @Test
    @DisplayName("🔴 칸이 항상 3개다 — HEATER·FEEDER 는 없다")
    void alwaysThreeDevices() throws Exception {
        getDevices()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.devices", hasSize(3)))
                .andExpect(jsonPath("$.data.devices[0].device").value("COOLING_FAN"))
                .andExpect(jsonPath("$.data.devices[1].device").value("AIR_PUMP"))
                .andExpect(jsonPath("$.data.devices[2].device").value("WATER_PUMP"));
    }

    @Test
    @DisplayName("칸마다 키가 정확히 다섯 개다 — device · label · autoEnabled · power · updatedAt")
    void itemShapeIsLocked() throws Exception {
        // updatedAt 이 null 이면 Jackson 이 키를 지우지 않는다(NON_NULL 설정이 없다).
        // 화면이 "정보 없음" 을 구분해야 하므로 키가 사라지면 안 된다.
        getDevices()
                .andExpect(jsonPath("$.data").value(aMapWithSize(1)))
                .andExpect(jsonPath("$.data.devices[0]").value(aMapWithSize(5)))
                .andExpect(jsonPath("$.data.devices[0].label").value("냉각팬"))
                .andExpect(jsonPath("$.data.devices[1].label").value("에어펌프"))
                .andExpect(jsonPath("$.data.devices[2].label").value("물펌프"));
    }

    @Test
    @DisplayName("actuator 행이 없으면 power=UNKNOWN · updatedAt=null 이다 — 지어내지 않는다")
    void missingActuatorRowIsUnknown() throws Exception {
        // 이 어항에는 actuator 행이 없다(센서 어항 tank 1 만 시드가 있다).
        getDevices()
                .andExpect(jsonPath("$.data.devices[0].power").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.devices[0].updatedAt").doesNotExist());
    }

    // =================================================================
    // 장치 어휘 ↔ 센서 축 — 이 절이 이 티켓의 핵심이다
    // =================================================================

    @Test
    @DisplayName("🔴 airPump 는 phAmmonia 축으로 저장된다 — 매핑은 백엔드가 소유한다")
    void airPumpMapsToPhAmmoniaAxis() throws Exception {
        putDevices("""
                {"coolingFan":false,"airPump":true,"waterPump":false}
                """)
                .andExpect(status().isOk());

        // DB 에는 센서 축으로 들어간다.
        Boolean phAmmonia = jdbc.queryForObject(
                "SELECT auto_control_ph_ammonia FROM tank_setting WHERE tank_id = ?",
                Boolean.class, tankId);
        org.assertj.core.api.Assertions.assertThat(phAmmonia).isTrue();

        Boolean temperature = jdbc.queryForObject(
                "SELECT auto_control_temperature FROM tank_setting WHERE tank_id = ?",
                Boolean.class, tankId);
        org.assertj.core.api.Assertions.assertThat(temperature).isFalse();
    }

    /**
     * {@code V20260805_252} 가 정리한 컬럼 이름을 고정한다.
     *
     * <p>이 테스트는 <b>-249 의 1단계 검증을 대체한 것</b>이다. 그때는 통합 컬럼과 옛 컬럼에
     * 같은 값을 함께 쓰는 것을 검증했다(배포 롤백 대비). -249 가 배포되어 안정화돼서
     * 옛 컬럼을 DROP 했으므로, 이제는 <b>다시 생기지 않는 것</b>을 지켜야 한다.
     *
     * <p>값이 아니라 스키마를 보는 이유 — 옛 컬럼에 쓰는 코드를 누가 되살리면
     * {@code ERROR 1054} 로 <b>PUT 전체가 죽는다.</b> 그건 다른 테스트에서도 잡히지만
     * 원인이 "컬럼이 없다" 라는 것은 여기서만 드러난다.
     *
     * <p>{@code auto_control_feed} 도 함께 본다. 접두사가 {@code auto_control_} 이라
     * {@code AutoControlSettings} 로 끌어오고 싶어지는 이름인데, 그러면
     * {@code control/config} payload 에 다섯째 키가 생겨 <b>펌웨어가 메시지 전체를 거부</b>한다.
     * 이 어서션은 컬럼이 급여 도메인에 남아 있다는 사실의 표시다
     * ({@code FeedingSettingRepository} javadoc).
     */
    @Test
    @DisplayName("🔴 V20260805_252 — 옛 축 컬럼 2개는 없고 급여 축은 auto_control_feed 다")
    void legacyAxisColumnsAreDropped() {
        org.assertj.core.api.Assertions.assertThat(tankSettingColumns())
                .contains("auto_control_temperature",
                        "auto_control_ph_ammonia",
                        "auto_control_water_level",
                        "auto_control_feed")
                .doesNotContain("auto_control_ph", "auto_control_ammonia", "feed_active");
    }

    /** 현재 스키마의 {@code tank_setting} 컬럼 이름 전부. 소문자로 맞춘다. */
    private java.util.List<String> tankSettingColumns() {
        return jdbc.queryForList("""
                        SELECT LOWER(column_name)
                          FROM information_schema.columns
                         WHERE table_schema = DATABASE()
                           AND table_name = 'tank_setting'
                        """, String.class);
    }

    @Test
    @DisplayName("저장한 토글이 조회에서 되살아난다")
    void togglesAreRestored() throws Exception {
        putDevices("""
                {"coolingFan":true,"airPump":false,"waterPump":true}
                """);

        getDevices()
                .andExpect(jsonPath("$.data.devices[0].autoEnabled").value(true))
                .andExpect(jsonPath("$.data.devices[1].autoEnabled").value(false))
                .andExpect(jsonPath("$.data.devices[2].autoEnabled").value(true));
    }

    @Test
    @DisplayName("🔴 autoEnabled=true 여도 power 는 UNKNOWN 이다 — 두 값은 다른 것이다")
    void autoEnabledDoesNotChangePower() throws Exception {
        // 토글 ON 은 "조건이 되면 켜라" 이고 "지금 켜라" 가 아니다.
        // 실제 전원은 기기가 device/* 로 알려 줄 때까지 바뀌지 않는다.
        // 이 둘을 한 스위치로 합치면 "켰는데 왜 안 돌아?" 가 나온다.
        putDevices(ALL_ON)
                .andExpect(jsonPath("$.data.devices[0].autoEnabled").value(true))
                .andExpect(jsonPath("$.data.devices[0].power").value("UNKNOWN"));
    }

    // =================================================================
    // 검증 · 권한
    // =================================================================

    @Test
    @DisplayName("세 값 중 하나라도 빠지면 400 이다")
    void missingFieldIsRejected() throws Exception {
        putDevices("""
                {"coolingFan":true,"airPump":true}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));
    }

    @Test
    @DisplayName("소유자가 아니어도 구성원이면 저장할 수 있다")
    void memberWhoIsNotOwnerCanUpdate() throws Exception {
        long member = createUser("device-member-" + System.nanoTime() + "@e205.com", "구성원");
        addMember(tankId, member);

        mockMvc.perform(put(PATH.formatted(tankId))
                        .header("X-User-Id", member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ALL_ON))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("구성원이 아니면 403 이다")
    void nonMemberIsForbidden() throws Exception {
        long stranger = createUser("device-stranger-" + System.nanoTime() + "@e205.com", "남");

        mockMvc.perform(get(PATH.formatted(tankId)).header("X-User-Id", stranger))
                .andExpect(status().isForbidden());
    }

    // =================================================================
    // 픽스처
    // =================================================================

    private long createUser(String email, String nickname) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
        jdbc.update("""
                INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                VALUES (?, 'test-hash', ?, 'ACTIVE', ?, ?)
                """, email, nickname, now, now);

        return jdbc.queryForObject(
                "SELECT user_id FROM `user` WHERE email = ?", Long.class, email);
    }

    private long createTank(long owner, String name) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
        jdbc.update("""
                INSERT INTO tank (owner_id, name, created_at, updated_at)
                VALUES (?, ?, ?, ?)
                """, owner, name, now, now);

        return jdbc.queryForObject(
                "SELECT tank_id FROM tank WHERE name = ?", Long.class, name);
    }

    private void addMember(long tank, long user) {
        jdbc.update("""
                INSERT INTO tank_member (tank_id, user_id, created_at)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE tank_id = tank_id
                """, tank, user, Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC)));
    }
}
