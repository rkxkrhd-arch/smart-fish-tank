package com.smartfishtank.onboarding;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code -190} 알림 설정 API 와 온보딩 기본행.
 *
 * <h2>왜 onboarding 패키지에 있나</h2>
 *
 * 검증 대상 셋이 <b>같은 컨텍스트를 필요로 한다</b> — 온보딩이 만드는 기본행, 사용자 하위
 * 경로의 HTTP 계층({@code SecurityConfig.PUBLIC_PATHS} 포함), 그리고 그 둘을 잇는 트랜잭션이다.
 * {@link OnboardingTestSupport} 가 이미 그 컨텍스트와 MySQL 컨테이너를 들고 있어서 그대로 쓴다.
 * 새 {@code @SpringBootTest} 를 만들면 MySQL 컨테이너가 하나 더 뜬다.
 *
 * <p>SQL 필터 자체는 여기가 아니라
 * {@code UserNotificationSettingRepositoryTest} 가 실제 MySQL 로 따로 확인한다.
 */
class NotificationSettingApiTest extends OnboardingTestSupport {

    // =================================================================
    // 온보딩 기본행
    // =================================================================

    /**
     * 온보딩이 전부 켜진 행을 만든다.
     *
     * <p>🔴 이 테스트에는 <b>두 번째 목적</b>이 있다. {@code OnboardingService} 는
     * JdbcTemplate 을 쓰는데 {@code NotificationSettingService} 는 JPA 다. 섞였을 때
     * flush 시점 차이로 FK 가 깨지지 않는지를 여기서 실제로 확인한다 —
     * 설계 단계에서 "확인 필요" 로 남겨둔 항목이다.
     */
    @Test
    @DisplayName("온보딩하면 전부 켜진 알림 설정 행이 생긴다")
    void onboardingCreatesAllEnabledRow() throws Exception {
        Session session = onboard(기본_온보딩_요청());

        mockMvc.perform(get(설정경로(session.userId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lowWaterRefill").value(true))
                .andExpect(jsonPath("$.data.temperature").value(true))
                .andExpect(jsonPath("$.data.salinity").value(true))
                .andExpect(jsonPath("$.data.ph").value(true))
                .andExpect(jsonPath("$.data.ammonia").value(true))
                .andExpect(jsonPath("$.data.feeding").value(true))
                .andExpect(jsonPath("$.data.behavior").value(true));

        assertThat(설정행수(session.userId())).as("행이 실제로 만들어져야 한다").isEqualTo(1);
    }

    /** 어종이 없어 온보딩이 롤백되면 알림 설정 행도 같이 사라져야 한다. */
    @Test
    @DisplayName("온보딩이 롤백되면 알림 설정 행도 남지 않는다")
    void rollbackLeavesNoSettingRow() throws Exception {
        long before = count("user_notification_setting");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"volumeLiter": 60, "livestock": [{"speciesId": %d, "quantity": 1}]}
                                """.formatted(missingSpeciesId())))
                .andExpect(status().is4xxClientError());

        assertThat(count("user_notification_setting")).isEqualTo(before);
    }

    // =================================================================
    // 조회
    // =================================================================

    /**
     * 온보딩을 거치지 않은 사용자에게도 전부 켜진 값이 나간다(fail-open).
     *
     * <p>발송 필터가 같은 답을 준다 — 두 곳이 어긋나면 화면에는 켜져 보이는데 알림은 안 오는
     * 상태가 되고, 사용자가 설정 화면 자체를 믿지 못하게 된다.
     */
    @Test
    @DisplayName("설정 행이 없어도 전부 켜진 값이 나간다")
    void missingRowReturnsAllEnabled() throws Exception {
        long userId = 온보딩_없이_사용자를_만든다();

        mockMvc.perform(get(설정경로(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.temperature").value(true))
                .andExpect(jsonPath("$.data.behavior").value(true));

        // 조회가 행을 만들지 않는다 — GET 이 쓰기를 하면 홈 화면이 부를 때마다 INSERT 경합이 난다.
        assertThat(설정행수(userId)).isZero();
    }

    /** 지워진 계정을 살아 있다고 오해하지 않게 한다. */
    @Test
    @DisplayName("없는 사용자면 404")
    void unknownUserReturns404() throws Exception {
        mockMvc.perform(get(설정경로(없는_사용자())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("U001"));
    }

    // =================================================================
    // 저장
    // =================================================================

    @Test
    @DisplayName("저장한 값이 그대로 조회된다")
    void updatePersists() throws Exception {
        Session session = onboard(기본_온보딩_요청());

        mockMvc.perform(put(설정경로(session.userId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lowWaterRefill": false, "temperature": true, "salinity": false,
                                 "ph": true, "ammonia": true, "feeding": false, "behavior": true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lowWaterRefill").value(false))
                .andExpect(jsonPath("$.data.feeding").value(false));

        mockMvc.perform(get(설정경로(session.userId())))
                .andExpect(jsonPath("$.data.lowWaterRefill").value(false))
                .andExpect(jsonPath("$.data.salinity").value(false))
                .andExpect(jsonPath("$.data.feeding").value(false))
                .andExpect(jsonPath("$.data.temperature").value(true));
    }

    /** 온보딩 이전 사용자가 처음 저장하면 행이 생긴다. */
    @Test
    @DisplayName("설정 행이 없던 사용자도 저장하면 행이 생긴다")
    void updateCreatesRowWhenMissing() throws Exception {
        long userId = 온보딩_없이_사용자를_만든다();

        mockMvc.perform(put(설정경로(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(전부(false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.temperature").value(false));

        assertThat(설정행수(userId)).isEqualTo(1);
    }

    /**
     * 값이 빠지면 400 이다.
     *
     * <p>{@code boolean} 원시형으로 두면 빠진 값이 조용히 {@code false} 가 되어
     * <b>사용자가 끈 적 없는 알림을 잃는다.</b> 그래서 {@code Boolean} + {@code @NotNull} 이다.
     */
    @Test
    @DisplayName("일곱 개 중 하나라도 빠지면 400")
    void missingFieldIsRejected() throws Exception {
        Session session = onboard(기본_온보딩_요청());

        mockMvc.perform(put(설정경로(session.userId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"lowWaterRefill": true, "temperature": true, "salinity": true,
                                 "ph": true, "ammonia": true, "feeding": true}
                                """))                       // behavior 없음
                .andExpect(status().isBadRequest());

        // 거부됐으니 기존 값이 그대로여야 한다 — 부분 저장은 없다.
        mockMvc.perform(get(설정경로(session.userId())))
                .andExpect(jsonPath("$.data.behavior").value(true));
    }

    @Test
    @DisplayName("없는 사용자에게 저장하면 404")
    void updateUnknownUserReturns404() throws Exception {
        mockMvc.perform(put(설정경로(없는_사용자()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(전부(true)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("U001"));
    }

    // ---------- 픽스처 ----------

    private String 설정경로(long userId) {
        return "/api/v1/users/" + userId + "/notification-settings";
    }

    private String 기본_온보딩_요청() {
        return """
                {"salinity": 1.023, "volumeLiter": 60,
                 "livestock": [{"speciesId": %d, "quantity": 1}]}
                """.formatted(speciesIds(1).get(0));
    }

    private String 전부(boolean value) {
        return """
                {"lowWaterRefill": %1$b, "temperature": %1$b, "salinity": %1$b, "ph": %1$b,
                 "ammonia": %1$b, "feeding": %1$b, "behavior": %1$b}
                """.formatted(value);
    }

    /** 온보딩을 거치지 않은 사용자 — 설정 행이 없는 상태를 만든다. */
    private long 온보딩_없이_사용자를_만든다() {
        String email = "pre-onboarding-" + java.util.UUID.randomUUID() + "@test.local";
        jdbc.update("""
                INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                VALUES (?, 'N/A', '기존사용자', 'ACTIVE', NOW(3), NOW(3))
                """, email);
        Long userId = jdbc.queryForObject(
                "SELECT user_id FROM `user` WHERE email = ?", Long.class, email);
        assertThat(userId).isNotNull();
        return userId;
    }

    /** 확실히 없는 번호. 최대값에서 띄운다 — 번호를 박으면 다른 환경에서 조용히 깨진다. */
    private long 없는_사용자() {
        Long id = jdbc.queryForObject(
                "SELECT COALESCE(MAX(user_id), 0) + 1000 FROM `user`", Long.class);
        return id == null ? 1000L : id;
    }

    private long 설정행수(long userId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_notification_setting WHERE user_id = ?",
                Long.class, userId);
        return count == null ? 0 : count;
    }
}
