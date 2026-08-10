package com.smartfishtank.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.smartfishtank.alert.repository.AlertDeliveryRepository;
import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.repository.PushTokenRepository;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 배달({@code alert_delivery}) — 누가 이 알림을 받는가. {@code S15P11E205-253}.
 *
 * <h2>이 파일이 지키는 계약</h2>
 *
 * <pre>
 * 설정을 끄면 목록·배지·푸시에서 <b>함께</b> 빠진다   판단이 배달 한 곳이라 셋이 어긋날 수 없다
 * 설정을 꺼도 상세는 열린다                          푸시를 탭해서 들어오는 경로다
 * 설정 행이 없으면 켜진 것으로 본다(fail-open)       실측: 설정 6행 · 사용자 10명
 * 기기 문제는 설정과 무관하게 전원에게 간다          CASE 에 넣으면 아무에게도 안 가는 함정
 * 가입 전 알림은 보이지 않는다                       이 티켓이 푼 문제 ②
 * </pre>
 *
 * <p>설정이 걸리는 쿼리는 <b>실제 {@link AlertDeliveryRepository}</b> 로 돌린다. 픽스처가
 * 그 SQL 을 흉내내면 검증할 대상이 사라진다({@code AlertQueryTestSupport.insertAlert} 는
 * 설정을 보지 않고 전원에게 배달한다 — 그쪽은 "배달된 상태" 를 만드는 도구다).
 *
 * <p>컨테이너·컨텍스트는 {@link AlertQueryTestSupport} 것을 그대로 쓴다.
 * 새 {@code @SpringBootTest} 를 만들면 MySQL 컨테이너가 하나 더 뜬다.
 */
@DisplayName("알림 배달(alert_delivery)")
class AlertDeliveryApiTest extends AlertQueryTestSupport {

    @Autowired
    private AlertDeliveryRepository deliveryRepository;

    @Autowired
    private PushTokenRepository pushTokenRepository;

    // =================================================================
    // 설정
    // =================================================================

    @Test
    @DisplayName("🔴 설정을 끈 종류는 배달되지 않는다 — 목록도 배지도 0 이다")
    void settingOffIsNotDelivered() throws Exception {
        long[] ids = insertUserWithTank();
        long userId = ids[0];
        long tankId = ids[1];
        insertSetting(userId, "ammonia", false);

        long alertId = insertAlertWithoutDelivery(tankId, "AMMONIA", "CRITICAL", "DANGER", null,
                "암모니아 경보", utcNow(), null);
        int delivered = deliveryRepository.fanOut(alertId, tankId, PushType.AMMONIA);

        assertThat(delivered).as("설정을 껐으므로 배달 대상이 없다").isZero();
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts").header("X-User-Id", userId))
                .andExpect(jsonPath("$.data.content.length()").value(0))
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts/unread-count")
                        .header("X-User-Id", userId))
                .andExpect(jsonPath("$.data.count").value(0));
    }

    @Test
    @DisplayName("🔴 설정을 꺼도 상세는 열린다 — 푸시를 탭한 경로에 404 를 주면 오류 화면이 뜬다")
    void detailOpensWithoutDelivery() throws Exception {
        long[] ids = insertUserWithTank();
        long alertId = insertAlertWithoutDelivery(ids[1], "AMMONIA", "CRITICAL", "DANGER", null,
                "암모니아 경보", utcNow(), null);

        mockMvc.perform(get("/api/v1/alerts/" + alertId).header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                // 사실을 그대로 올려보낸다. 안 읽었고 안 지웠다.
                .andExpect(jsonPath("$.data.read").value(false))
                .andExpect(jsonPath("$.data.hidden").value(false));
    }

    @Test
    @DisplayName("🔴 배달받지 않은 알림은 읽음 처리로 되살아나지 않는다")
    void readingUndeliveredAlertDoesNotCreateDelivery() throws Exception {
        long[] ids = insertUserWithTank();
        long alertId = insertAlertWithoutDelivery(ids[1], "AMMONIA", "CRITICAL", "DANGER", null,
                "암모니아 경보", utcNow(), null);

        // 상세를 열고 읽음까지 눌렀다 — 그래도 알림함에는 들어오지 않는다.
        // 여기서 배달 행을 만들면 "가입 전 알림은 안 보인다" 가 상세 진입 한 번으로 무너진다.
        mockMvc.perform(post("/api/v1/alerts/" + alertId + "/read").header("X-User-Id", ids[0]))
                .andExpect(status().isOk());

        assertThat(countDeliveries(alertId)).isZero();
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(0));
    }

    @Test
    @DisplayName("🔴 fail-open — 설정 행이 없는 사용자에게도 배달한다")
    void failOpenWhenNoSettingRow() throws Exception {
        long[] ids = insertUserWithTank();
        // 설정을 한 번도 건드린 적 없는 사용자다. 실측(2026-08-04)으로 10명 중 4명이 여기 해당한다.
        long alertId = insertAlertWithoutDelivery(ids[1], "AMMONIA", "CRITICAL", "DANGER", null,
                "암모니아 경보", utcNow(), null);

        assertThat(deliveryRepository.fanOut(alertId, ids[1], PushType.AMMONIA)).isEqualTo(1);
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(1));
    }

    @Test
    @DisplayName("켠 사람에게만 간다 — 같은 어항의 두 사람이 다르게 설정했다")
    void deliversOnlyToUsersWhoKeptItOn() {
        long[] ids = insertUserWithTank();
        long 켠사람 = ids[0];
        long 끈사람 = insertUser();
        insertMember(ids[1], 끈사람);
        insertSetting(끈사람, "temperature", false);

        long alertId = insertAlertWithoutDelivery(ids[1], "TEMPERATURE", "CRITICAL", "DANGER", "UP",
                "28.0℃", utcNow(), null);
        deliveryRepository.fanOut(alertId, ids[1], PushType.TEMPERATURE);

        assertThat(deliveredUserIds(alertId)).containsExactly(켠사람);
    }

    @Test
    @DisplayName("수위 토글 하나가 센서 둘을 덮는다 — WATER_LEVEL 은 low_water_refill 을 본다")
    void waterLevelFollowsRefillToggle() {
        long[] ids = insertUserWithTank();
        insertSetting(ids[0], "low_water_refill", false);

        long alertId = insertAlertWithoutDelivery(ids[1], "FRESHWATER_LEVEL", "CRITICAL", "DANGER",
                "DOWN", "보충통 잔량 20%", utcNow(), null);

        // PushType.WATER_LEVEL 이 어항 수위와 보충통 잔량을 이미 한 값으로 접는다.
        assertThat(deliveryRepository.fanOut(alertId, ids[1], PushType.WATER_LEVEL)).isZero();
    }

    // =================================================================
    // 끌 수 없는 종류
    // =================================================================

    @Test
    @DisplayName("🔴 기기 알림은 설정과 무관하게 전원에게 배달된다")
    void nonConfigurableGoesToEveryone() {
        long[] ids = insertUserWithTank();
        long 둘째 = insertUser();
        insertMember(ids[1], 둘째);
        // 이 사람은 켤 수 있는 것을 전부 껐다. 그래도 기기 문제는 받아야 한다 —
        // "수온 알림 끄기" 는 온도계가 죽어도 알리지 말라는 뜻이 아니다.
        insertSettingAllOff(둘째);

        long alertId = insertAlertWithoutDelivery(ids[1], null, "WARNING", "CAUTION", null,
                "기기 연결을 확인해 주세요", utcNow(), null);

        assertThat(deliveryRepository.fanOutToAllMembers(alertId, ids[1])).isEqualTo(2);
        assertThat(deliveredUserIds(alertId)).containsExactlyInAnyOrder(ids[0], 둘째);
    }

    @Test
    @DisplayName("🔴 끌 수 없는 종류를 설정 조인에 넣으면 크게 실패한다 — 조용히 0명이 되면 안 된다")
    void nonConfigurableTypeIsRejectedByFanOut() {
        long[] ids = insertUserWithTank();
        long alertId = insertAlertWithoutDelivery(ids[1], null, "WARNING", "CAUTION", null,
                "기기 연결을 확인해 주세요", utcNow(), null);

        // CASE 의 WHEN 목록에 없는 값이라 NULL 로 떨어져 아무에게도 배달되지 않는다.
        // 그 결과가 "정상 동작" 처럼 보이는 것이 이 함정의 본질이라 예외로 막는다.
        //
        // ⚠️ 던지는 것은 IllegalArgumentException 인데 여기까지 그 타입으로 오지 않는다.
        //    @Repository 빈이라 PersistenceExceptionTranslation 이 감싸기 때문이다.
        //    타입이 아니라 "크게 실패한다" 가 이 테스트의 대상이므로 원인과 메시지로 본다.
        assertThatThrownBy(
                () -> deliveryRepository.fanOut(alertId, ids[1], PushType.DEVICE_OFFLINE))
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fanOutToAllMembers");
        assertThat(countDeliveries(alertId)).isZero();
    }

    // =================================================================
    // 가입 시점
    // =================================================================

    @Test
    @DisplayName("🔴 가입 전에 발생한 알림은 보이지 않는다 — 첫 실행에 101건이 쌓여 있던 문제")
    void alertsBeforeJoiningAreInvisible() throws Exception {
        long[] ids = insertUserWithTank();

        // 알림이 먼저 발생했다. 그 시점의 구성원에게만 배달된다.
        insertAlert(ids[1], "TEMPERATURE", "CRITICAL", "DANGER", "UP", "28.0℃", utcNow(), null);

        // 그 뒤에 들어온 사람.
        long 늦게가입 = insertUser();
        insertMember(ids[1], 늦게가입);

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", 늦게가입))
                .andExpect(jsonPath("$.data.content.length()").value(0))
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts/unread-count")
                        .header("X-User-Id", 늦게가입))
                .andExpect(jsonPath("$.data.count").value(0));

        // 원래 구성원에게는 그대로 보인다.
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(1));
    }

    @Test
    @DisplayName("가입 후에 발생한 알림은 보인다")
    void alertsAfterJoiningAreVisible() throws Exception {
        long[] ids = insertUserWithTank();
        long 늦게가입 = insertUser();
        insertMember(ids[1], 늦게가입);

        insertAlert(ids[1], "TEMPERATURE", "CRITICAL", "DANGER", "UP", "28.0℃", utcNow(), null);

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", 늦게가입))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    @DisplayName("🔴 총개수와 목록이 어긋나지 않는다 — 어긋나면 FE 무한스크롤이 빈 페이지를 부른다")
    void totalMatchesContent() throws Exception {
        long[] ids = insertUserWithTank();
        long 늦게가입 = insertUser();

        insertAlert(ids[1], "TEMPERATURE", "CRITICAL", "DANGER", "UP", "28.0℃", utcNow(), null);
        insertMember(ids[1], 늦게가입);
        insertAlert(ids[1], "TEMPERATURE", "CRITICAL", "DANGER", "UP", "29.0℃", utcNow(), null);

        // 배달 하나만 받은 사람이다. 목록과 totalElements 가 같은 조인을 써야 둘 다 1 이다.
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", 늦게가입))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.totalElements").value(1));
    }

    // =================================================================
    // 푸시 대상 (결정 ③)
    // =================================================================

    @Test
    @DisplayName("🔴 푸시 대상이 배달 대상과 같다 — 설정을 끈 사람에게는 푸시도 안 간다")
    void pushTargetsMatchDeliveries() {
        long[] ids = insertUserWithTank();
        long 켠사람 = ids[0];
        long 끈사람 = insertUser();
        insertMember(ids[1], 끈사람);
        insertSetting(끈사람, "temperature", false);
        insertPushToken(켠사람, "token-on");
        insertPushToken(끈사람, "token-off");

        long alertId = insertAlertWithoutDelivery(ids[1], "TEMPERATURE", "CRITICAL", "DANGER", "UP",
                "28.0℃", utcNow(), null);
        deliveryRepository.fanOut(alertId, ids[1], PushType.TEMPERATURE);

        // 배달된 사람 = 푸시 받는 사람. 설정 판단이 한 곳이라 정의상 어긋날 수 없다.
        assertThat(pushTokenRepository.findFcmTokensByAlertId(alertId))
                .containsExactly("token-on");
    }

    @Test
    @DisplayName("가입 전 알림은 푸시 대상에도 안 잡힌다 — 새 구성원에게 옛 사건이 가지 않는다")
    void pushSkipsMembersWhoJoinedLater() {
        long[] ids = insertUserWithTank();
        insertPushToken(ids[0], "token-old");

        long alertId = insertAlert(ids[1], "TEMPERATURE", "CRITICAL", "DANGER", "UP",
                "28.0℃", utcNow(), null);

        long 늦게가입 = insertUser();
        insertMember(ids[1], 늦게가입);
        insertPushToken(늦게가입, "token-new");

        assertThat(pushTokenRepository.findFcmTokensByAlertId(alertId))
                .containsExactly("token-old");
    }

    // ---------------------------------------------------------------- 도우미

    private long countDeliveries(long alertId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM alert_delivery WHERE alert_id = ?", Long.class, alertId);
    }

    private List<Long> deliveredUserIds(long alertId) {
        return jdbc.queryForList(
                "SELECT user_id FROM alert_delivery WHERE alert_id = ? ORDER BY user_id",
                Long.class, alertId);
    }

    /** 한 항목만 끄고 나머지는 켠 설정 행. 컬럼명은 SQL 상수와 같은 어휘여야 한다. */
    private void insertSetting(long userId, String column, boolean value) {
        jdbc.update("""
                INSERT INTO user_notification_setting
                       (user_id, low_water_refill, temperature, salinity, ph, ammonia,
                        feeding, behavior, created_at, updated_at)
                VALUES (?, TRUE, TRUE, TRUE, TRUE, TRUE, TRUE, TRUE, NOW(3), NOW(3))
                """, userId);
        // 컬럼 이름은 호출자가 상수로 넘긴다(사용자 입력이 아니다).
        jdbc.update("UPDATE user_notification_setting SET " + column + " = ? WHERE user_id = ?",
                value, userId);
    }

    private void insertSettingAllOff(long userId) {
        jdbc.update("""
                INSERT INTO user_notification_setting
                       (user_id, low_water_refill, temperature, salinity, ph, ammonia,
                        feeding, behavior, created_at, updated_at)
                VALUES (?, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, NOW(3), NOW(3))
                """, userId);
    }

    private void insertPushToken(long userId, String token) {
        jdbc.update("""
                INSERT INTO push_token (user_id, fcm_token, platform, created_at, updated_at)
                VALUES (?, ?, 'ANDROID', NOW(3), NOW(3))
                """, userId, token);
    }
}
