package com.smartfishtank.onboarding;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code -249} 급여 설정 API — {@code tank_setting} 으로 흡수한 급여 시각·양·사용 여부.
 *
 * <p>패키지 선택 이유는 {@link TankSettingApiTest} 클래스 주석과 같다 —
 * {@link OnboardingTestSupport} 의 MySQL 컨테이너를 재사용해 랩탑 메모리를 지킨다.
 *
 * <p>MQTT 는 {@code OnboardingTestSupport} 가 꺼 두었다. 발행 여부는
 * {@code FeedingSchedulePublisher} 단위 테스트가 맡고, 여기서는 <b>저장·조회·권한·검증</b>만 본다.
 */
@DisplayName("급여 설정 API")
class FeedingSettingApiTest extends OnboardingTestSupport {

    private static final String PATH = "/api/v1/tanks/%d/feeding";

    private static final String VALID = """
            {"feedTime":"18:00","amountG":5.00,"active":true}
            """;

    private long tankId;
    private long ownerId;

    @BeforeEach
    void createTank() {
        ownerId = createUser("feeding-owner-" + System.nanoTime() + "@e205.com", "급여주인");
        tankId = createTank(ownerId, "급여어항-" + System.nanoTime());
        addMember(tankId, ownerId);
    }

    private ResultActions putFeeding(String body) throws Exception {
        return mockMvc.perform(put(PATH.formatted(tankId))
                .header("X-User-Id", ownerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions getFeeding() throws Exception {
        return mockMvc.perform(get(PATH.formatted(tankId)).header("X-User-Id", ownerId));
    }

    // =================================================================
    // 저장 · 조회 왕복
    // =================================================================

    @Test
    @DisplayName("저장한 값이 그대로 되살아난다")
    void savedValuesAreRestored() throws Exception {
        putFeeding(VALID).andExpect(status().isOk());

        getFeeding()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.feedTime").value("18:00"))
                .andExpect(jsonPath("$.data.amountG").value(5.00))
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.publishable").value(true));
    }

    @Test
    @DisplayName("설정한 적 없으면 null 이고 active·publishable 이 false 다 — 서버가 기본값을 지어내지 않는다")
    void unsetReturnsNulls() throws Exception {
        getFeeding()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.feedTime").doesNotExist())
                .andExpect(jsonPath("$.data.amountG").doesNotExist())
                .andExpect(jsonPath("$.data.active").value(false))
                .andExpect(jsonPath("$.data.publishable").value(false));
    }

    @Test
    @DisplayName("🔴 feedTime 은 벽시계다 — 9시간 밀리지 않는다")
    void feedTimeIsWallClock() throws Exception {
        // V20260803_243 이 22개 컬럼을 -9시간 시프트할 때 feed_time 을 일부러 제외했다.
        // "매일 18:00" 은 순간이 아니라 반복 규칙이라 타임존 변환 대상이 아니다.
        // 여기가 "09:00" 으로 나오면 어딘가에서 UTC 변환이 끼어든 것이다.
        putFeeding(VALID).andExpect(jsonPath("$.data.feedTime").value("18:00"));

        String stored = jdbc.queryForObject(
                "SELECT TIME_FORMAT(feed_time, '%H:%i') FROM tank_setting WHERE tank_id = ?",
                String.class, tankId);
        assertThat(stored).as("DB 에도 벽시계 그대로 들어가야 한다").isEqualTo("18:00");
    }

    @Test
    @DisplayName("🔴 active=false 여도 값이 갖춰졌으면 publishable 이다 (S15P11E205-257)")
    void inactiveIsStillPublishable() throws Exception {
        // 이전에는 active=false 면 publishable=false 였고, 그래서 자동 급여를 끌 때
        // config/feeder/schedules 에 빈 배열이 발행됐다. 계약서 99-100행이 그것을 금지한다 —
        // 빈 배열은 기기에 저장된 급여량까지 지우고, 수동 급여 명령에는 급여량이 실리지 않으므로
        // (계약서 129행) 저장값이 사라지면 수동 급여도 못 한다.
        //
        // 이제 publishable 은 "내려보낼 값이 갖춰졌는가" 이고 ON/OFF 는 control/config 가 맡는다.
        putFeeding("""
                {"feedTime":"09:30","amountG":3.00,"active":false}
                """)
                .andExpect(jsonPath("$.data.active").value(false))
                .andExpect(jsonPath("$.data.publishable").value(true))
                // 값 자체는 남는다 — 다시 켤 때 사용자가 재입력하지 않아도 된다.
                .andExpect(jsonPath("$.data.feedTime").value("09:30"));
    }

    @Test
    @DisplayName("두 번 저장하면 덮어쓴다 — 어항당 한 행이다")
    void secondSaveOverwrites() throws Exception {
        putFeeding(VALID);
        putFeeding("""
                {"feedTime":"07:15","amountG":1.50,"active":true}
                """);

        getFeeding()
                .andExpect(jsonPath("$.data.feedTime").value("07:15"))
                .andExpect(jsonPath("$.data.amountG").value(1.50));

        Long rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM tank_setting WHERE tank_id = ?", Long.class, tankId);
        assertThat(rows).isEqualTo(1L);
    }

    // =================================================================
    // 응답 모양 고정
    // =================================================================

    @Test
    @DisplayName("응답 키는 정확히 네 개다 — feedTime · amountG · active · publishable")
    void responseShapeIsLocked() throws Exception {
        putFeeding(VALID)
                .andExpect(jsonPath("$.data").value(aMapWithSize(4)))
                .andExpect(jsonPath("$.data.feedTime").exists())
                .andExpect(jsonPath("$.data.amountG").exists())
                .andExpect(jsonPath("$.data.active").exists())
                .andExpect(jsonPath("$.data.publishable").exists());
    }

    // =================================================================
    // 검증
    // =================================================================

    @Test
    @DisplayName("세 값 중 하나라도 빠지면 400 이다 — 전체 교체이므로 부분 전송을 받지 않는다")
    void missingFieldIsRejected() throws Exception {
        putFeeding("""
                {"feedTime":"18:00","amountG":5.00}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));

        putFeeding("""
                {"amountG":5.00,"active":true}
                """)
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("급여량이 0 이하면 400 이다 — 0초를 보낼지 무한을 보낼지 정할 수 없다")
    void nonPositiveAmountIsRejected() throws Exception {
        putFeeding("""
                {"feedTime":"18:00","amountG":0,"active":true}
                """)
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("시각 형식이 HH:mm 이 아니면 400 이다")
    void badTimeFormatIsRejected() throws Exception {
        putFeeding("""
                {"feedTime":"오후 6시","amountG":5.00,"active":true}
                """)
                .andExpect(status().isBadRequest());
    }

    // =================================================================
    // 권한 — 이 절이 이 티켓에서 중요하다
    // =================================================================

    @Test
    @DisplayName("🔴 소유자가 아니어도 구성원이면 저장할 수 있다")
    void memberWhoIsNotOwnerCanUpdate() throws Exception {
        // 삭제된 FeedingScheduleService 는 소유자 기준이었다. 그러면 센서 어항(tank 1,
        // owner=로그인 불가 자리표시자)에서 실사용자 전원이 403 을 받아 기능이 통째로 죽는다.
        // TankAccessGuard.verifyMember 로 바꾼 것을 이 테스트가 고정한다.
        long member = createUser("feeding-member-" + System.nanoTime() + "@e205.com", "구성원");
        addMember(tankId, member);

        mockMvc.perform(put(PATH.formatted(tankId))
                        .header("X-User-Id", member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.feedTime").value("18:00"));
    }

    @Test
    @DisplayName("구성원이 아니면 403 이다")
    void nonMemberIsForbidden() throws Exception {
        long stranger = createUser("feeding-stranger-" + System.nanoTime() + "@e205.com", "남");

        mockMvc.perform(get(PATH.formatted(tankId)).header("X-User-Id", stranger))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("없는 어항이면 404 다")
    void unknownTankIsNotFound() throws Exception {
        mockMvc.perform(get(PATH.formatted(999_999L)).header("X-User-Id", ownerId))
                .andExpect(status().isNotFound());
    }

    // =================================================================
    // 픽스처 — TankSettingApiTest 와 같은 방식이다.
    //   LAST_INSERT_ID() 는 커넥션 단위라 풀에서 다른 커넥션이 나오면 틀린 값을 준다.
    //   유니크 값으로 되찾는 것이 안전하다.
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
