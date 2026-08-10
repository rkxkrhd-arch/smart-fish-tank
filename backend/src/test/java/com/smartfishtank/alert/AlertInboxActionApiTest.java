package com.smartfishtank.alert;

import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 알림함 관리 API 세 개 — 전체 확인 · 개별 삭제 · 전체 삭제.
 *
 * <p>여기서 고정하는 것은 <b>세 가지 계약</b>이다.
 *
 * <pre>
 * ① 삭제는 사용자별이다        A 가 지워도 B 에게는 남아 있다
 * ② 조회 네 곳이 함께 움직인다   목록 · 총개수 · 안읽은개수 가 같은 답을 준다
 * ③ 카테고리는 왕복한다        목록이 준 type 을 그대로 되돌려 보내면 그 항목만 잡힌다
 * </pre>
 *
 * <p>셋 다 깨져도 <b>예외가 나지 않는다.</b> 화면에 잘못된 숫자가 보이거나 지운 항목이
 * 남아 있을 뿐이라, 테스트가 아니면 사용자 신고로만 발견된다.
 */
class AlertInboxActionApiTest extends AlertQueryTestSupport {

    // =================================================================
    // 🔴 이 티켓의 핵심 계약 — 삭제는 사용자별이다
    // =================================================================

    /**
     * 🔴 <b>이 테스트 하나가 물리 삭제와 사용자별 숨김을 가른다.</b>
     *
     * <p>한 사용자로만 테스트하면 {@code DELETE FROM alert} 로 구현해도 전부 통과한다.
     * 그러면 가족 중 한 명이 알림을 지우는 순간 나머지 전원의 알림함에서도 사라진다 —
     * 알림은 {@code tank_member} 전원에게 발송되는데(AlertNotifier) 삭제만 전역이 되는 것이다.
     */
    @Test
    @DisplayName("🔴 A 가 지워도 B 에게는 남아 있다 — 삭제는 사용자별 숨김이지 물리 삭제가 아니다")
    void deleteIsPerUser() throws Exception {
        long userA = insertUser();
        long tankId = insertTank(userA);
        insertMember(tankId, userA);
        long userB = insertUser();
        insertMember(tankId, userB);

        long alertId = insertTemperatureAlert(tankId, utcNow(), "28.0");

        mockMvc.perform(delete("/api/v1/alerts/" + alertId).header("X-User-Id", userA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1));

        // A: 목록에서도 배지에서도 사라졌다
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts").header("X-User-Id", userA))
                .andExpect(jsonPath("$.data.content.length()").value(0))
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts/unread-count")
                        .header("X-User-Id", userA))
                .andExpect(jsonPath("$.data.count").value(0));

        // B: 그대로 있다
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts").header("X-User-Id", userB))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts/unread-count")
                        .header("X-User-Id", userB))
                .andExpect(jsonPath("$.data.count").value(1));

        // alert 행 자체는 살아 있다. Redis JudgeState.alertId 와 ai_report.alert_id 가 참조한다.
        assertThat(countAlertRows(alertId)).as("물리 삭제하면 안 된다").isEqualTo(1);
    }

    @Test
    @DisplayName("🔴 전체 삭제도 사용자별이다 — A 가 다 지워도 B 의 알림함은 그대로다")
    void deleteAllIsPerUser() throws Exception {
        long userA = insertUser();
        long tankId = insertTank(userA);
        insertMember(tankId, userA);
        long userB = insertUser();
        insertMember(tankId, userB);

        insertTemperatureAlert(tankId, utcNow(), "28.0");
        insertTemperatureAlert(tankId, utcNow(), "29.0");

        mockMvc.perform(delete("/api/v1/tanks/" + tankId + "/alerts").header("X-User-Id", userA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(2));

        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts").header("X-User-Id", userA))
                .andExpect(jsonPath("$.data.content.length()").value(0));
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts").header("X-User-Id", userB))
                .andExpect(jsonPath("$.data.content.length()").value(2));
    }

    // =================================================================
    // 🔴 조회 네 곳이 함께 움직인다 — 가장 잘 깨지는 곳
    // =================================================================

    /**
     * 🔴 <b>이 기능에서 가장 흔한 사고를 잡는 테스트다.</b>
     *
     * <p>목록 쿼리만 고치고 {@code countUnread} 를 안 고치면 목록은 비어 있는데 배지에
     * 숫자가 남는다. 사용자는 "지웠는데 안 지워졌다" 고 느끼는데
     * <b>예외도 로그도 나지 않아</b> 신고를 받기 전까지 아무도 모른다.
     *
     * <p>{@code totalElements} 도 함께 본다. {@code countVisible} 을 빠뜨리면
     * {@code content} 는 비었는데 {@code hasNext} 가 살아남아 FE 가 없는 페이지를 계속 부른다.
     */
    @Test
    @DisplayName("🔴 개별 삭제 뒤 목록·총개수·안읽은개수가 함께 줄어든다")
    void deleteUpdatesListAndUnreadCountTogether() throws Exception {
        long[] ids = insertUserWithTank();
        long userId = ids[0];
        long tankId = ids[1];
        LocalDateTime now = utcNow();
        long first = insertTemperatureAlert(tankId, now, "28.0");
        long second = insertTemperatureAlert(tankId, now.minusMinutes(1), "29.0");

        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts/unread-count")
                        .header("X-User-Id", userId))
                .andExpect(jsonPath("$.data.count").value(2));

        mockMvc.perform(delete("/api/v1/alerts/" + first).header("X-User-Id", userId))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts").header("X-User-Id", userId))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].alertId").value((int) second))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(false));
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts/unread-count")
                        .header("X-User-Id", userId))
                .andExpect(jsonPath("$.data.count").value(1));
    }

    @Test
    @DisplayName("전체 확인 뒤 unread-count 가 0 이다")
    void readAllClearsBadge() throws Exception {
        long[] ids = insertUserWithTank();
        for (int i = 0; i < 3; i++) {
            insertTemperatureAlert(ids[1], utcNow().minusMinutes(i), "28.0");
        }

        mockMvc.perform(post("/api/v1/tanks/" + ids[1] + "/alerts/read-all").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(3));

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts/unread-count")
                        .header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(0));
        // 읽었다고 사라지지는 않는다. 읽음과 삭제는 다른 사건이다.
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(3))
                .andExpect(jsonPath("$.data.content[0].read").value(true));
    }

    /**
     * 🔴 읽음과 숨김을 한 테이블에 섞지 않은 이유 그 자체다.
     *
     * <p>지울 때 {@code alert_read} 행을 만들어 배지를 맞추는 구현도 가능한데, 그러면
     * <b>"안 읽고 지운" 알림이 읽은 것으로 집계된다.</b> 두 사건은 끝까지 분리하고
     * 배지에서만 두 조건을 함께 본다.
     */
    @Test
    @DisplayName("🔴 삭제는 읽음 행을 만들지 않는다 — 안 읽고 지운 것과 읽은 것은 다른 사건이다")
    void deleteDoesNotMarkAsRead() throws Exception {
        long[] ids = insertUserWithTank();
        long alertId = insertTemperatureAlert(ids[1], utcNow(), "28.0");

        mockMvc.perform(delete("/api/v1/alerts/" + alertId).header("X-User-Id", ids[0]))
                .andExpect(status().isOk());

        assertThat(countReadRows(alertId)).as("숨김이 읽음으로 새면 안 된다").isZero();
        assertThat(countHiddenRows(alertId)).isEqualTo(1);
    }

    /** 전체 확인은 숨긴 알림을 건드리지 않는다. 안 그러면 count 가 배지 감소분보다 커진다. */
    @Test
    @DisplayName("전체 확인은 이미 지운 알림을 읽음 처리하지 않는다")
    void readAllSkipsHiddenAlerts() throws Exception {
        long[] ids = insertUserWithTank();
        long hidden = insertTemperatureAlert(ids[1], utcNow(), "28.0");
        insertTemperatureAlert(ids[1], utcNow().minusMinutes(1), "29.0");

        mockMvc.perform(delete("/api/v1/alerts/" + hidden).header("X-User-Id", ids[0]));

        mockMvc.perform(post("/api/v1/tanks/" + ids[1] + "/alerts/read-all").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(1));
        assertThat(countReadRows(hidden)).isZero();
    }

    // =================================================================
    // 멱등 — 두 번 눌러도 200 이고 결과가 같다
    // =================================================================

    @Test
    @DisplayName("세 동작 모두 두 번 눌러도 200 이고 두 번째 count 는 0 이다")
    void allThreeActionsAreIdempotent() throws Exception {
        long[] ids = insertUserWithTank();
        long alertId = insertTemperatureAlert(ids[1], utcNow(), "28.0");

        // 전체 확인
        mockMvc.perform(post("/api/v1/tanks/" + ids[1] + "/alerts/read-all").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1));
        mockMvc.perform(post("/api/v1/tanks/" + ids[1] + "/alerts/read-all").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(0));
        assertThat(countReadRows(alertId)).isEqualTo(1);

        // 개별 삭제
        mockMvc.perform(delete("/api/v1/alerts/" + alertId).header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1));
        mockMvc.perform(delete("/api/v1/alerts/" + alertId).header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(0));
        assertThat(countHiddenRows(alertId)).isEqualTo(1);

        // 전체 삭제 — 이미 개별로 지운 뒤라 처음부터 0 이다
        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(0));
    }

    // =================================================================
    // 🔴 카테고리 필터 — type 은 컬럼이 아니라 파생값이다
    // =================================================================

    /**
     * 🔴 이 티켓의 핵심. 수온 탭에서 전체 삭제를 눌렀는데 pH 알림까지 사라지면
     * <b>사용자가 누른 적 없는 동작</b>이다. 되돌릴 수도 없다.
     */
    @Test
    @DisplayName("🔴 type=TEMPERATURE 로 전체 삭제하면 수온만 사라지고 pH 는 남는다")
    void deleteAllIsScopedToTab() throws Exception {
        long[] ids = insertUserWithTank();
        insertTemperatureAlert(ids[1], utcNow(), "28.0");
        insertAlert(ids[1], "PH", "CRITICAL", "DANGER", "DOWN", "pH 7.2", utcNow().minusMinutes(1), null);

        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "TEMPERATURE").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1));

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].type").value("PH"));
    }

    @Test
    @DisplayName("전체 확인도 탭 범위다 — 수온만 읽음이 되고 pH 는 안 읽음으로 남는다")
    void readAllIsScopedToTab() throws Exception {
        long[] ids = insertUserWithTank();
        insertTemperatureAlert(ids[1], utcNow(), "28.0");
        insertAlert(ids[1], "PH", "CRITICAL", "DANGER", "DOWN", "pH 7.2", utcNow().minusMinutes(1), null);

        mockMvc.perform(post("/api/v1/tanks/" + ids[1] + "/alerts/read-all")
                        .param("type", "TEMPERATURE").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(1));

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts/unread-count")
                        .header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(1));
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts/unread-count")
                        .param("type", "PH").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(1));
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts/unread-count")
                        .param("type", "TEMPERATURE").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(0));
    }

    /**
     * 🔴 <b>정방향과 역방향이 갈라졌는지 잡는 테스트다.</b>
     *
     * <p>{@code AlertTypeResolver.resolve} 가 {@code FRESHWATER_LEVEL}(보충통)을
     * {@code WATER_LEVEL} 로 <b>접는다.</b> 그래서 보충수 알림은 목록에서 {@code type} 이
     * {@code WATER_LEVEL} 로 보이는데, 역매핑이 {@code sensor_type = 'WATER_LEVEL'} 이면
     * 수위 탭의 전체 삭제에서 <b>빠진다.</b>
     *
     * <p>증상은 "수위 탭에서 전체 삭제를 눌렀는데 항목이 하나 남아 있다" 뿐이다.
     * 예외도 로그도 없고, 눈으로 코드를 봐서는 두 함수가 다른 파일에 있으면 알아채기 어렵다.
     */
    @Test
    @DisplayName("🔴 type=WATER_LEVEL 은 보충통(FRESHWATER_LEVEL) 알림도 잡는다 — resolve 가 둘을 접는다")
    void waterLevelFilterCoversFreshwaterLevel() throws Exception {
        long[] ids = insertUserWithTank();
        insertAlert(ids[1], "WATER_LEVEL", "CRITICAL", "DANGER", "DOWN", "수위 20%", utcNow(), null);
        insertAlert(ids[1], "FRESHWATER_LEVEL", "CRITICAL", "DANGER", "DOWN",
                "보충수 10%", utcNow().minusMinutes(1), null);

        // 먼저 목록에서 둘 다 WATER_LEVEL 로 보이는지 확인한다 — 이게 성립해야 왕복이 성립한다.
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "WATER_LEVEL").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].type").value("WATER_LEVEL"))
                .andExpect(jsonPath("$.data.content[1].type").value("WATER_LEVEL"));

        // 목록이 준 그 type 을 그대로 되돌려 보내면 둘 다 지워져야 한다.
        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "WATER_LEVEL").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(2));

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(0));
    }

    /**
     * 🔴 {@code resolve} 는 {@code sensorType} 이 <b>없을 때만</b> {@code alertType} 을 본다.
     * 역매핑에 {@code sensor_type IS NULL} 이 빠지면 {@code WATER_QUALITY} 필터에
     * 수온·pH·암모니아가 전부 딸려 들어온다 — 지금 실제로 쌓이는 알림 전부다.
     */
    @Test
    @DisplayName("🔴 type=WATER_QUALITY 는 수온 알림을 잡지 않는다 — sensor_type 이 있으면 type 이 다르다")
    void alertTypeFilterRequiresNullSensorType() throws Exception {
        long[] ids = insertUserWithTank();
        // alert_type=WATER_QUALITY · sensor_type=TEMPERATURE → 목록의 type 은 TEMPERATURE 다
        insertTemperatureAlert(ids[1], utcNow(), "28.0");
        // alert_type=WATER_QUALITY · sensor_type=NULL → 목록의 type 이 WATER_QUALITY 다
        insertAlert(ids[1], null, "INFO", "NORMAL", null, "센서 무관 수질 알림",
                utcNow().minusMinutes(1), null);

        // 목록이 각각 무슨 type 을 주는지부터 고정한다 — 왕복의 전제다
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content[0].type").value("TEMPERATURE"))
                .andExpect(jsonPath("$.data.content[1].type").value("WATER_QUALITY"));

        // sensor_type IS NULL 이 빠지면 여기에 수온 알림까지 딸려 들어와 2 가 된다
        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "WATER_QUALITY").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(1));

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].type").value("TEMPERATURE"));
    }

    @Test
    @DisplayName("type 을 생략하면 전부가 대상이다")
    void omittedTypeMeansAll() throws Exception {
        long[] ids = insertUserWithTank();
        insertTemperatureAlert(ids[1], utcNow(), "28.0");
        insertAlert(ids[1], "PH", "CRITICAL", "DANGER", "DOWN", "pH 7.2", utcNow().minusMinutes(1), null);
        insertAlert(ids[1], "AMMONIA", "CRITICAL", "WARNING", null, "암모니아", utcNow().minusMinutes(2), null);

        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(3));
    }

    /**
     * 🔴 <b>가장 위험한 회귀.</b> 모르는 값을 조용히 "전체" 로 떨어뜨리면
     * 오타 하나로 "수온만 지우기" 가 <b>"전부 지우기"</b> 가 된다. 되돌릴 수 없다.
     *
     * <p>{@code GraphInterval.from} 과 같은 이유로 {@code IllegalArgumentException} 이 아니라
     * {@code BusinessException} 이다 — 전자는 핸들러가 안 잡아 500 이 된다.
     */
    @Test
    @DisplayName("🔴 모르는 type 은 400 이고 아무것도 지워지지 않는다")
    void unknownTypeIs400AndDeletesNothing() throws Exception {
        long[] ids = insertUserWithTank();
        insertTemperatureAlert(ids[1], utcNow(), "28.0");

        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "TEMPERATUER")   // 오타
                        .header("X-User-Id", ids[0]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));

        mockMvc.perform(post("/api/v1/tanks/" + ids[1] + "/alerts/read-all")
                        .param("type", "없는값").header("X-User-Id", ids[0]))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "없는값").header("X-User-Id", ids[0]))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts/unread-count")
                        .param("type", "없는값").header("X-User-Id", ids[0]))
                .andExpect(status().isBadRequest());

        // 🔴 아무것도 사라지지 않았다
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(1));
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts/unread-count")
                        .header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(1));
    }

    /**
     * 🔴 2026-08-05 에 뒤집힌 테스트다({@code S15P11E205-259}).
     *
     * <p>그 전까지 이 자리는 <i>"서버는 BEHAVIOR 를 영원히 만들지 않으므로 언제나 빈 결과"</i> 를
     * 지켰다. {@code alert_type} ENUM 에서 제거된 값이었기 때문이다(V20260730_1 · -107).
     * 컬럼과 ENUM 을 되살리면서 <b>이제 실제로 만들어진다.</b>
     *
     * <p>여기서 보는 것은 {@code AlertTypeResolver} 의 <b>정방향·역방향이 어긋나지 않았는가</b> 다.
     * 한쪽만 고치면 "AI 행동 탭 목록에는 보이는데 그 탭의 전체 삭제에서는 빠지는" 상태가 되고,
     * 그건 예외도 로그도 없이 화면에서만 드러난다.
     */
    @Test
    @DisplayName("type=BEHAVIOR 왕복 — 목록에 잡히는 알림은 그 탭의 전체 삭제에도 잡힌다")
    void behaviorTabRoundTrips() throws Exception {
        long[] ids = insertUserWithTank();
        insertTemperatureAlert(ids[1], utcNow(), "28.0");
        insertBehaviorAlert(ids[1], utcNow(), "DOWN");

        // 정방향 — sensor_type 이 NULL 이라 alert_type 이 응답 type 을 정한다.
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "BEHAVIOR").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].type").value("BEHAVIOR"))
                // 방향이 없으면 사용자가 무엇을 할지 모른다. 저활동은 반드시 DOWN 이다.
                .andExpect(jsonPath("$.data.content[0].direction").value("DOWN"))
                .andExpect(jsonPath("$.data.content[0].title").value("활동량이 크게 줄었습니다"));

        // 🔴 수온 탭 전체 삭제에 딸려 들어가면 안 된다. 두 축이 섞였다는 뜻이다.
        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "TEMPERATURE").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1));

        // 역방향 — 목록에 잡혔으니 그 탭의 전체 삭제에도 잡혀야 한다.
        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "BEHAVIOR").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1));

        // 두 탭을 각각 지웠으니 알림함이 비어야 한다. 한 건이라도 남으면 어느 한쪽 필터가
        // 자기 알림을 못 잡은 것이다.
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(0));
    }

    /** 필터를 건 목록 건수와 필터를 건 안읽은개수가 같은 답을 준다. 둘이 다른 절을 쓰면 어긋난다. */
    @Test
    @DisplayName("type 필터를 건 unread-count 가 같은 필터의 목록 건수와 일치한다")
    void filteredUnreadCountMatchesFilteredList() throws Exception {
        long[] ids = insertUserWithTank();
        insertAlert(ids[1], "WATER_LEVEL", "CRITICAL", "DANGER", "DOWN", "수위 20%", utcNow(), null);
        insertAlert(ids[1], "FRESHWATER_LEVEL", "CRITICAL", "DANGER", "DOWN",
                "보충수 10%", utcNow().minusMinutes(1), null);
        insertTemperatureAlert(ids[1], utcNow().minusMinutes(2), "28.0");

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("type", "WATER_LEVEL").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.totalElements").value(2));
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts/unread-count")
                        .param("type", "WATER_LEVEL").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.count").value(2));
    }

    // =================================================================
    // 상세 — 숨겨도 404 가 아니다
    // =================================================================

    /**
     * 🔴 <b>의도한 동작이다.</b> 지운 알림을 열어도 200 이고 {@code hidden: true} 가 붙는다.
     *
     * <pre>
     * ① 푸시 딥링크가 이 경로의 주된 진입점이다. 알림함에서 지워도 안드로이드 알림 서랍의
     *    옛 푸시는 남아 있고, 그걸 탭하면 여기가 불린다. 404 면 앱이 오류 화면을 띄운다.
     * ② A001(404)은 이미 "그 행이 없다" 는 뜻이다. 두 사유를 겹치면 FE 가
     *    "낡은 alertId" 와 "내가 지운 것" 을 구별할 수 없다.
     * ③ 숨김은 알림의 생명주기가 아니라 목록 뷰의 사용자 설정이다.
     * ④ 200 이면 FE 가 "알림함에서 삭제한 알림입니다" 를 띄울 수 있다. 404 면 못 한다.
     * </pre>
     *
     * <p>뒤집으려면 이 테스트를 고쳐야 한다. 그때 위 넷을 다시 읽어라.
     */
    @Test
    @DisplayName("🔴 지운 알림의 상세는 404 가 아니라 200 + hidden=true 다 — 푸시 딥링크가 살아 있어야 한다")
    void hiddenAlertDetailIs200NotNotFound() throws Exception {
        long[] ids = insertUserWithTank();
        long alertId = insertTemperatureAlert(ids[1], utcNow(), "28.0");

        mockMvc.perform(get("/api/v1/alerts/" + alertId).header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.hidden").value(false));

        mockMvc.perform(delete("/api/v1/alerts/" + alertId).header("X-User-Id", ids[0]))
                .andExpect(status().isOk());

        // 🔴 제목 문자열을 여기서 단언하지 않는다. 이 테스트의 관심사는 "숨겨도 상세가 살아 있다"
        //    이지 문구가 아니다. 제목은 S15P11E205-241 이 소유하고 AlertMessageFactoryTest 가
        //    완전 일치로 고정한다. 여기서 한 번 더 박으면 문구를 고칠 때마다 무관한 테스트가
        //    깨진다 — 실제로 -241 이 "수온이 높습니다" 를 "수온 상승 위험" 으로 바꾸면서 깨졌다.
        //    본문이 채워져 있다는 것까지만 본다.
        mockMvc.perform(get("/api/v1/alerts/" + alertId).header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hidden").value(true))
                .andExpect(jsonPath("$.data.title").isNotEmpty())
                .andExpect(jsonPath("$.data.value").value("28.0"));
    }

    /** 다른 구성원에게는 숨김이 아니다. hidden 은 <b>부른 사람</b> 기준이어야 한다. */
    @Test
    @DisplayName("A 가 지운 알림도 B 의 상세에서는 hidden=false 다")
    void hiddenFlagIsPerUser() throws Exception {
        long userA = insertUser();
        long tankId = insertTank(userA);
        insertMember(tankId, userA);
        long userB = insertUser();
        insertMember(tankId, userB);

        long alertId = insertTemperatureAlert(tankId, utcNow(), "28.0");
        mockMvc.perform(delete("/api/v1/alerts/" + alertId).header("X-User-Id", userA));

        mockMvc.perform(get("/api/v1/alerts/" + alertId).header("X-User-Id", userB))
                .andExpect(jsonPath("$.data.hidden").value(false));
    }

    // =================================================================
    // 권한
    // =================================================================

    /**
     * 🔴 남의 어항 알림을 지울 수 있으면 안 된다. 세 동작 모두 검사한다 —
     * 조회만 막고 쓰기를 열어두는 것이 흔한 누락이다.
     */
    @Test
    @DisplayName("🔴 남의 어항이면 403 이다 — 세 동작 모두")
    void nonMemberGetsForbidden() throws Exception {
        long[] ids = insertUserWithTank();
        long outsider = insertUser();
        long alertId = insertTemperatureAlert(ids[1], utcNow(), "28.0");

        mockMvc.perform(post("/api/v1/tanks/" + ids[1] + "/alerts/read-all").header("X-User-Id", outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("T002"));
        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("T002"));
        mockMvc.perform(delete("/api/v1/alerts/" + alertId).header("X-User-Id", outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("T002"));

        // 아무것도 지워지지 않았다
        assertThat(countHiddenRows(alertId)).isZero();
    }

    @Test
    @DisplayName("없는 어항은 403 이 아니라 404 다 — 앱이 번호를 다시 받아야 하는지 알 수 있어야 한다")
    void missingTankIs404() throws Exception {
        long userId = insertUser();

        mockMvc.perform(post("/api/v1/tanks/99999999/alerts/read-all").header("X-User-Id", userId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("T001"));
        mockMvc.perform(delete("/api/v1/tanks/99999999/alerts").header("X-User-Id", userId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("T001"));
    }

    @Test
    @DisplayName("없는 알림을 지우면 404 다 — 조용히 성공하면 FE 가 목록에서 잘못 지운다")
    void deletingMissingAlertIs404() throws Exception {
        long[] ids = insertUserWithTank();

        mockMvc.perform(delete("/api/v1/alerts/99999999").header("X-User-Id", ids[0]))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("A001"));
    }

    @Test
    @DisplayName("X-User-Id 가 없으면 400 이다 — 헤더 없는 요청이 남의 알림을 지우면 안 된다")
    void missingUserHeaderIs400() throws Exception {
        long[] ids = insertUserWithTank();
        long alertId = insertTemperatureAlert(ids[1], utcNow(), "28.0");

        mockMvc.perform(delete("/api/v1/alerts/" + alertId))
                .andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/v1/tanks/" + ids[1] + "/alerts"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/tanks/" + ids[1] + "/alerts/read-all"))
                .andExpect(status().isBadRequest());

        assertThat(countHiddenRows(alertId)).isZero();
    }

    // ---------------------------------------------------------------- 도우미

    /*
     * countHiddenRows 는 AlertQueryTestSupport 로 올라갔다(-253).
     * 숨김 축이 alert_hidden 에서 alert_delivery.hidden_at 으로 옮겨가면서
     * 배달 픽스처를 아는 그 파일에 두는 편이 맞게 됐고, 배달 테스트도 같은 것을 본다.
     */

    /** 🔴 물리 삭제가 아님을 확인하는 데 쓴다. */
    private long countAlertRows(long alertId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM alert WHERE alert_id = ?", Long.class, alertId);
    }
}
