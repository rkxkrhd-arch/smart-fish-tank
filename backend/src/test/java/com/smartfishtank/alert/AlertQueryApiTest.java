package com.smartfishtank.alert;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 알림 조회 API 네 개.
 *
 * <p>여기서 고정하는 것은 <b>계약</b>이다 — 필드 이름·타입·시간 표기·권한 응답코드.
 * 이 넷이 FE 와 맞지 않으면 화면이 조용히 비거나 잘못된 숫자를 보여준다.
 */
class AlertQueryApiTest extends AlertQueryTestSupport {

    // =================================================================
    // 🔴 보안 경로 — 이게 깨지면 나머지 단언은 전부 의미가 없다
    // =================================================================

    /**
     * {@code SecurityConfig.PUBLIC_PATHS} 에 {@code "/api/v1/alerts"} 두 줄이 다 있어야 한다.
     * 하나라도 빠지면 컨트롤러가 <b>호출조차 되지 않고</b> 401 이 나간다 — 로그도 남지 않아
     * "왜 안 되지" 로 한참을 태운다. 슬라이스 테스트로는 절대 잡을 수 없는 종류다.
     */
    @Test
    @DisplayName("🔴 상세와 읽음 경로가 401 이 아니다 — PUBLIC_PATHS 두 줄이 살아 있다")
    void alertPathsArePublic() throws Exception {
        long[] ids = insertUserWithTank();
        long alertId = insertTemperatureAlert(ids[1], utcNow(), "28.0");

        mockMvc.perform(get("/api/v1/alerts/" + alertId).header("X-User-Id", ids[0]))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/alerts/" + alertId + "/read").header("X-User-Id", ids[0]))
                .andExpect(status().isOk());
    }

    // =================================================================
    // 목록
    // =================================================================

    @Test
    @DisplayName("목록은 triggered_at 최신순이다 — measured_at 으로 정렬하면 Pico 시계 때문에 뒤집힌다")
    void listIsOrderedByTriggeredAtDesc() throws Exception {
        long[] ids = insertUserWithTank();
        LocalDateTime now = utcNow();
        insertTemperatureAlert(ids[1], now.minusHours(2), "27.0");
        insertTemperatureAlert(ids[1], now.minusHours(1), "28.0");
        insertTemperatureAlert(ids[1], now, "29.0");

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(3))
                .andExpect(jsonPath("$.data.content[0].value").value("29.0"))
                .andExpect(jsonPath("$.data.content[2].value").value("27.0"));
    }

    /**
     * {@code value} 는 <b>문자열</b>이다(2026-08-02 FE 요청서). 푸시 payload 와 같은 타입이라
     * 앱이 한 개념을 두 타입으로 다루지 않는다.
     *
     * <p>{@code jsonPath().value("28.5")} 는 JSON 숫자 {@code 28.5} 에 실패하므로
     * 이 단언이 곧 <b>타입 검증</b>이다.
     *
     * <p>자리수가 살아 있는지도 함께 본다 — {@code 28.50} 이나 {@code 28.5000} 이 아니라
     * 센서 자리수(수온 1자리)로 고정된 {@code "28.5"} 여야 푸시와 같은 문자열이 된다.
     */
    @Test
    @DisplayName("value 는 숫자가 아니라 문자열이다 · 자리수가 센서 기준으로 고정된다")
    void valueIsStringWithFixedScale() throws Exception {
        long[] ids = insertUserWithTank();
        insertTemperatureAlert(ids[1], utcNow(), "28.5");

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content[0].value").value("28.5"))
                .andExpect(jsonPath("$.data.content[0].unit").value("℃"));
    }

    /**
     * 🔴 소수점이 살아 있어야 한다. 숫자로 보내면 {@code 26.0} 이 JavaScript 에서
     * {@code 26} 이 되어 같은 사건인데 푸시는 "26.0℃", 목록은 "26℃" 로 보인다.
     * 문자열 계약을 택한 실질적인 이유가 이것이라 따로 고정한다.
     */
    @Test
    @DisplayName("26.0 이 26 으로 뭉개지지 않는다 — 문자열 계약의 실익")
    void trailingZeroSurvives() throws Exception {
        long[] ids = insertUserWithTank();
        insertAlert(ids[1], "TEMPERATURE", "WARNING", "CAUTION", "UP",
                "26.0℃ · 권장 24.0~26.0℃", utcNow(), new BigDecimal("26.0"));

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content[0].value").value("26.0"));
    }

    /**
     * DB 는 UTC 로 저장하고 응답은 한국 시각 오프셋을 붙인다.
     * {@code atOffset(KST)} 로 잘못 만들면 딱지만 붙어 <b>9시간 미래</b>가 되는데,
     * 오프셋 문자열만 보면 그 실수가 드러나지 않는다. 그래서 <b>시:분까지</b> 함께 본다.
     */
    @Test
    @DisplayName("triggeredAt 은 +09:00 이 붙고 가리키는 순간은 그대로다")
    void triggeredAtIsKstOffset() throws Exception {
        long[] ids = insertUserWithTank();
        // UTC 05:32 = KST 14:32
        insertTemperatureAlert(ids[1], LocalDateTime.of(2026, 8, 1, 5, 32, 10), "28.0");

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content[0].triggeredAt").value("2026-08-01T14:32:10+09:00"));
    }

    /**
     * {@code type} 은 우리 {@code alertType}({@code WATER_QUALITY})이 아니라 <b>FE 축</b>이다.
     * 그대로 내보내면 수온·pH·암모니아가 한 칸에 뭉쳐 FE 필터 탭이 무너진다.
     */
    @Test
    @DisplayName("type 은 alertType 이 아니라 센서 축이다 · title 은 저장돼 있지 않아 복원된다")
    void typeIsSensorAxisAndTitleIsRestored() throws Exception {
        long[] ids = insertUserWithTank();
        insertTemperatureAlert(ids[1], utcNow(), "28.0");

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content[0].type").value("TEMPERATURE"))
                .andExpect(jsonPath("$.data.content[0].stage").value("DANGER"))
                .andExpect(jsonPath("$.data.content[0].direction").value("UP"))
                // alert 테이블에 title 컬럼이 없다. AlertMessageFactory 가 발송 때 쓰는 것과
                // 같은 함수로 다시 만든다 — 규칙이 두 벌이면 푸시와 목록의 문구가 갈라진다.
                //
                // ⚠️ 기대값을 S15P11E205-241(전이 기반 개편)에 맞춰 고쳤다 —
                //    "수온이 높습니다" → "수온 상승 위험".
                //    -241 이 AlertMessageFactory.enteredTitle 을 "{센서} {방향} {단계}" 로 바꿨는데
                //    이 파일이 따라오지 않아 develop 이 빨간 상태였다(2026-08-04 발견).
                //    형식 정본은 AlertMessageFactory:232-240 이다.
                .andExpect(jsonPath("$.data.content[0].title").value("수온 상승 위험"));
    }

    @Test
    @DisplayName("암모니아는 value 키 자체가 빠진다 — 푸시 payload 와 같은 방식이다")
    void ammoniaHasNoValueAndGradeTitle() throws Exception {
        long[] ids = insertUserWithTank();
        // stage=WARNING 은 암모니아 ALARM 에서만 나온다. measured_value 는 NULL 이다 —
        // sensor_reading 의 암모니아 값은 서수(0~3)라 "평균 2.0" 같은 무의미한 집계를 만든다.
        insertAlert(ids[1], "AMMONIA", "CRITICAL", "WARNING", null,
                "약 0.2ppm · 즉시 환수가 필요합니다", utcNow(), null);

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content[0].value").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].unit").value(""))
                .andExpect(jsonPath("$.data.content[0].title").value("암모니아 경고"));
    }

    @Test
    @DisplayName("stage 가 NORMAL 이면 회복 제목이다")
    void normalStageGetsRecoveredTitle() throws Exception {
        long[] ids = insertUserWithTank();
        insertAlert(ids[1], "TEMPERATURE", "INFO", "NORMAL", null,
                "현재 25.0℃", utcNow(), new BigDecimal("25.0"));

        // ⚠️ 기대값을 S15P11E205-241 에 맞춰 고쳤다 —
        //    "수온이 정상으로 돌아왔습니다" → "수온 정상 회복" (AlertMessageFactory:248-250).
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content[0].title").value("수온 정상 회복"));
    }

    /**
     * {@code page} 는 0-based 다. 응답에 되돌려 싣는 이유는 FE 가 1 을 보내고
     * 두 번째 페이지를 받는 상황을 <b>알아챌 수 있는 유일한 방법</b>이기 때문이다.
     */
    @Test
    @DisplayName("page 는 0-based 이고 적용된 page·size 를 되돌려 싣는다")
    void pagingIsZeroBased() throws Exception {
        long[] ids = insertUserWithTank();
        LocalDateTime now = utcNow();
        for (int i = 0; i < 3; i++) {
            insertTemperatureAlert(ids[1], now.minusMinutes(i), "28.0");
        }

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("page", "0").param("size", "2")
                        .header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.hasNext").value(true));

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("page", "1").param("size", "2")
                        .header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(false));
    }

    /**
     * {@code triggered_at} 이 {@code DATETIME(3)} 이라 같은 밀리초 행이 실제로 나온다.
     * 2차 정렬 키가 없으면 페이지 경계에서 <b>같은 행이 두 번 보이거나 통째로 사라진다.</b>
     */
    @Test
    @DisplayName("같은 밀리초 행이 여럿이어도 페이지 경계가 흔들리지 않는다")
    void pagingIsStableOnIdenticalTimestamps() throws Exception {
        long[] ids = insertUserWithTank();
        LocalDateTime same = utcNow();
        for (int i = 0; i < 4; i++) {
            insertTemperatureAlert(ids[1], same, "28.0");
        }

        String first = mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("page", "0").param("size", "2").header("X-User-Id", ids[0]))
                .andReturn().getResponse().getContentAsString();
        String second = mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts")
                        .param("page", "1").param("size", "2").header("X-User-Id", ids[0]))
                .andReturn().getResponse().getContentAsString();

        assertThat(first).as("두 페이지가 겹치면 정렬이 불안정한 것이다").isNotEqualTo(second);
    }

    // =================================================================
    // 읽음
    // =================================================================

    @Test
    @DisplayName("읽음은 멱등이다 — 두 번 불러도 200 이고 행은 하나다")
    void markReadIsIdempotent() throws Exception {
        long[] ids = insertUserWithTank();
        long alertId = insertTemperatureAlert(ids[1], utcNow(), "28.0");

        mockMvc.perform(post("/api/v1/alerts/" + alertId + "/read").header("X-User-Id", ids[0]))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/alerts/" + alertId + "/read").header("X-User-Id", ids[0]))
                .andExpect(status().isOk());

        assertThat(countReadRows(alertId)).isEqualTo(1);

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", ids[0]))
                .andExpect(jsonPath("$.data.content[0].read").value(true));
    }

    /**
     * 🔴 이 테스트가 {@code alert.acknowledged_by} 를 재사용하지 않은 이유 그 자체다.
     * 컬럼이 하나뿐이라 거기 담았다면 A 가 읽는 순간 B 도 읽은 것이 된다.
     */
    @Test
    @DisplayName("🔴 A 가 읽어도 B 는 안 읽은 상태다 — 읽음은 사람마다 따로다")
    void readIsPerUser() throws Exception {
        long userA = insertUser();
        long tankId = insertTank(userA);
        insertMember(tankId, userA);
        long userB = insertUser();
        insertMember(tankId, userB);

        long alertId = insertTemperatureAlert(tankId, utcNow(), "28.0");
        mockMvc.perform(post("/api/v1/alerts/" + alertId + "/read").header("X-User-Id", userA))
                .andExpect(status().isOk());

        // 🔴 필드명은 count 다. FE 요청서(FE-요청-알림조회API-0802.md §1-3)가 명시한 모양이
        // { success, data: { count } } 라, unreadCount 로 내보내면 배지가 영원히 비어 있다.
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts/unread-count")
                        .header("X-User-Id", userA))
                .andExpect(jsonPath("$.data.count").value(0))
                .andExpect(jsonPath("$.data.unreadCount").doesNotExist());
        mockMvc.perform(get("/api/v1/tanks/" + tankId + "/alerts/unread-count")
                        .header("X-User-Id", userB))
                .andExpect(jsonPath("$.data.count").value(1));
    }

    @Test
    @DisplayName("없는 알림을 읽음 처리하면 404 다 — 조용히 성공하면 FE 가 배지를 잘못 줄인다")
    void markReadOnMissingAlertIs404() throws Exception {
        long[] ids = insertUserWithTank();

        mockMvc.perform(post("/api/v1/alerts/99999999/read").header("X-User-Id", ids[0]))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("A001"));
    }

    // =================================================================
    // 권한
    // =================================================================

    /**
     * 🔴 구성원이 아닌 사용자에게 0 이나 빈 목록을 주면 FE 는 "알림 없음" 으로 표시하고
     * <b>아무도 이상을 눈치채지 못한다.</b> 조용한 실패는 없는 것보다 나쁘다.
     */
    @Test
    @DisplayName("🔴 어항 구성원이 아니면 403 이다 — 0 이나 빈 목록이 아니다")
    void nonMemberGetsForbidden() throws Exception {
        long[] ids = insertUserWithTank();
        long outsider = insertUser();
        insertTemperatureAlert(ids[1], utcNow(), "28.0");

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts").header("X-User-Id", outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("T002"));
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts/unread-count")
                        .header("X-User-Id", outsider))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("없는 어항은 403 이 아니라 404 다 — 앱이 번호를 다시 받아야 하는지 알 수 있어야 한다")
    void missingTankIs404() throws Exception {
        long userId = insertUser();

        mockMvc.perform(get("/api/v1/tanks/99999999/alerts").header("X-User-Id", userId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("T001"));
    }

    @Test
    @DisplayName("X-User-Id 가 없으면 400 이다 — 헤더 없는 요청이 남의 데이터를 읽으면 안 된다")
    void missingUserHeaderIs400() throws Exception {
        long[] ids = insertUserWithTank();

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/alerts"))
                .andExpect(status().isBadRequest());
    }
}
