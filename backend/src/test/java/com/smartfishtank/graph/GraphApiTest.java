package com.smartfishtank.graph;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 그래프 API 두 개. <b>여기서 고정하는 것은 계약</b>이다 — 경로·필드 이름·권한 응답코드.
 *
 * <h2>왜 슬라이스가 아니라 {@code @SpringBootTest} 인가</h2>
 *
 * 이 티켓의 위험이 <b>계층 사이</b>에 있기 때문이다. -228 은 조회 계층을 1,000줄 넘게 만들었지만
 * 프로덕션 호출자가 0건이라 <b>한 번도 실행되지 않았다.</b> 그 상태로도 컴파일과 단위 테스트는
 * 전부 통과했다. 이 클래스가 막으려는 것이 정확히 그것이다 —
 * <b>컨트롤러가 스프링에 실제로 잡히고, 보안 체인을 통과하고, 서비스까지 닿는가.</b>
 *
 * <p>{@code SecurityConfig.PUBLIC_PATHS} 에 {@code "/api/v1/tanks/**"} 가 이미 있어 이 경로는
 * 그대로 통과한다. 그래서 <b>SecurityConfig 를 고치지 않는다.</b> 다만 "이미 열려 있다" 는 가정이
 * 조용히 깨지면 401 이 나가고 컨트롤러는 <b>호출조차 되지 않는다</b> — 로그도 안 남는다.
 * 슬라이스 테스트로는 절대 잡을 수 없어 첫 번째 테스트가 그것을 지킨다.
 *
 * <p>⚠️ 이 클래스는 <b>메모리를 많이 쓴다</b>(MySQL 컨테이너 + 전체 컨텍스트).
 * 실행은 {@code /tmp/e205/runtest.sh} 로만 한다 — flock 이 세션을 줄 세운다.
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "mqtt.enabled=false",
        "fcm.enabled=false",
        // 기동 재집계는 이 테스트와 무관하고 컨텍스트 기동만 느리게 한다.
        "sensor.rollup.rebuild-on-startup=false"
})
@AutoConfigureMockMvc
class GraphApiTest {

    /**
     * 싱글턴 컨테이너 — {@code @Testcontainers} + {@code @Container} 를 쓰지 않는다.
     * 그 조합은 수명이 클래스 단위라, 먼저 끝난 클래스가 컨테이너를 내려버리면
     * 캐시된 컨텍스트만 남은 다음 클래스가 죽은 포트로 붙는다
     * ({@code AlertQueryTestSupport}·{@code OnboardingTestSupport} 가 같은 사고를 기록해 두었다).
     */
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    static {
        MYSQL.start();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    // ---------------------------------------------------------------- 픽스처

    private long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 이메일은 매번 새로 만든다 — {@code uq_user_email} 때문에 고정값은 두 번째부터 죽는다. */
    private long insertUser() {
        jdbc.update("""
                INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                VALUES (?, 'x', '그래프테스트', 'ACTIVE', NOW(3), NOW(3))
                """, "graph-" + UUID.randomUUID() + "@e205.local");
        return lastId();
    }

    /** 사용자 + 어항 + 구성원. {@code [userId, tankId]} */
    private long[] insertUserWithTank() {
        long userId = insertUser();
        jdbc.update("""
                INSERT INTO tank (owner_id, name, created_at, updated_at)
                VALUES (?, '그래프 어항', NOW(3), NOW(3))
                """, userId);
        long tankId = lastId();
        jdbc.update("INSERT INTO tank_member (tank_id, user_id, created_at) VALUES (?, ?, NOW(3))",
                tankId, userId);
        return new long[]{userId, tankId};
    }

    /** measured_at 은 실제 기기처럼 +9시간 미래로 둔다 — 상한을 거는 쿼리가 있으면 여기서 걸린다. */
    private void insertReading(long tankId, String sensorType, String value, LocalDateTime receivedAt) {
        jdbc.update("""
                INSERT INTO sensor_reading
                       (tank_id, sensor_type, `value`, unit, status, measured_at, received_at)
                VALUES (?, ?, ?, 'C', 'RAW', ?, ?)
                """, tankId, sensorType, new BigDecimal(value), receivedAt.plusHours(9), receivedAt);
    }

    /** Jetson 시계는 정확해 detected_at 을 보정 없이 넣는다. */
    private void insertVision(long tankId, int activityLevel, LocalDateTime detectedAt) {
        jdbc.update("""
                INSERT INTO vision_result (tank_id, activity_level, object_count, model,
                                           detected_at, created_at)
                VALUES (?, ?, 3, 'test', ?, NOW(3))
                """, tankId, activityLevel, detectedAt);
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    private String summaryPath(long tankId) {
        return "/api/v1/tanks/" + tankId + "/graph/summary";
    }

    private String historyPath(long tankId) {
        return "/api/v1/tanks/" + tankId + "/graph/history";
    }

    // =================================================================
    // 🔴 배선 — 이게 깨지면 나머지 단언은 전부 의미가 없다
    // =================================================================

    @Test
    @DisplayName("🔴 두 경로가 401 이 아니다 — 컨트롤러가 스프링에 잡히고 보안 체인을 통과한다")
    void graphPathsAreReachable() throws Exception {
        long[] ids = insertUserWithTank();

        mockMvc.perform(get(summaryPath(ids[1])).param("metric", "TEMPERATURE")
                        .header("X-User-Id", ids[0]))
                .andExpect(status().isOk());
        mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                        .header("X-User-Id", ids[0]))
                .andExpect(status().isOk());
    }

    @Nested
    @DisplayName("권한과 입력값")
    class 권한과입력값 {

        @Test
        @DisplayName("X-User-Id 가 없으면 400 이다 — required=false 로 두면 남의 어항이 열린다")
        void missingUserHeaderIsBadRequest() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(summaryPath(ids[1])).param("metric", "TEMPERATURE"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("없는 어항은 404 다 — 앱이 저장한 어항 번호가 낡았다는 뜻이다")
        void unknownTankIsNotFound() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(summaryPath(999_999L)).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("남의 어항은 403 이다 — 404 로 합치면 앱이 무한 재시도에 빠진다")
        void otherUsersTankIsForbidden() throws Exception {
            long[] ids = insertUserWithTank();
            long 남 = insertUser();

            mockMvc.perform(get(summaryPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", 남))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", 남))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("지원하지 않는 metric 은 400 이다 — 조용히 기본값으로 떨어뜨리지 않는다")
        void unsupportedMetricIsBadRequest() throws Exception {
            long[] ids = insertUserWithTank();

            // WATER_LEVEL 은 SensorType 이지만 그래프 탭이 아니다. 별도 enum 이라 자동으로 400 이다.
            mockMvc.perform(get(summaryPath(ids[1])).param("metric", "WATER_LEVEL")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("SALINITY 는 이제 지원한다 — 그래프 탭이 하나 늘었다(S15P11E205-258)")
        void salinityMetricIsSupported() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(historyPath(ids[1])).param("metric", "SALINITY")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.metric").value("SALINITY"))
                    // FE 가 지표 이름을 하드코딩하지 않고 이 값으로 렌더링을 고른다.
                    .andExpect(jsonPath("$.data.valueKind").value("STEP"));
        }

        @Test
        @DisplayName("metric 을 빠뜨리면 400 이다")
        void missingMetricIsBadRequest() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(summaryPath(ids[1])).header("X-User-Id", ids[0]))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("지원하지 않는 interval 은 400 이다 — 오타 난 요청이 '왜 그래프가 다르지' 로 돌아오면 안 된다")
        void unsupportedIntervalIsBadRequest() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                            .param("interval", "WEEK")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("interval 을 생략하면 HOUR 다")
        void intervalDefaultsToHour() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.interval").value("HOUR"));
        }
    }

    @Nested
    @DisplayName("요약 계약")
    class 요약계약 {

        @Test
        @DisplayName("창은 화면 토글과 무관하게 24시간이다 — interval 을 줘도 안 변한다")
        void windowIsTwentyFourHoursRegardlessOfInterval() throws Exception {
            long[] ids = insertUserWithTank();

            String 시간 = mockMvc.perform(get(summaryPath(ids[1])).param("metric", "TEMPERATURE")
                            .param("interval", "HOUR").header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            String 일 = mockMvc.perform(get(summaryPath(ids[1])).param("metric", "TEMPERATURE")
                            .param("interval", "DAY").header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertThat(창길이(시간)).isEqualTo(Duration.ofHours(24));
            assertThat(창길이(일))
                    .as("토글을 바꿨더니 최고 수온이 변하면 사용자는 값을 못 믿는다")
                    .isEqualTo(Duration.ofHours(24));
        }

        @Test
        @DisplayName("🔴 표본이 없어도 avg 필드가 JSON 에서 사라지지 않는다 — null 이 보여야 한다")
        void nullsStayVisibleInJson() throws Exception {
            long[] ids = insertUserWithTank();

            String 본문 = mockMvc.perform(get(summaryPath(ids[1])).param("metric", "PH")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.sampleCount").value(0))
                    .andReturn().getResponse().getContentAsString();

            // 필드를 통째로 빼면 클라이언트가 "오타" 와 "값 없음" 을 구분하지 못한다.
            assertThat(본문).contains("\"avg\":null").contains("\"max\":null").contains("\"min\":null");
            assertThat(본문).as("0 을 주면 pH 카드에 산성 폭주가 뜬다").doesNotContain("\"avg\":0");
        }

        @Test
        @DisplayName("aiSummary 는 주지 않는다 — S15P11E205-194(ai_report) 영역이고 아직 없다")
        void noAiSummaryField() throws Exception {
            long[] ids = insertUserWithTank();

            String 본문 = mockMvc.perform(get(summaryPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andReturn().getResponse().getContentAsString();

            assertThat(본문)
                    .as("null 로 채우지도 않는다 — 없는 것은 아예 없어야 한다")
                    .doesNotContain("aiSummary");
        }

        @Test
        @DisplayName("실제 수온 행이 통계에 잡힌다 — 단위는 GraphMetric 이 정한 값이다")
        void temperatureSummaryReflectsRows() throws Exception {
            long[] ids = insertUserWithTank();
            LocalDateTime 지금 = utcNow();
            insertReading(ids[1], "TEMPERATURE", "24.0", 지금.minusMinutes(20));
            insertReading(ids[1], "TEMPERATURE", "26.0", 지금.minusMinutes(10));

            String 본문 = mockMvc.perform(get(summaryPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.tankId").value(ids[1]))
                    .andExpect(jsonPath("$.data.metric").value("TEMPERATURE"))
                    .andExpect(jsonPath("$.data.unit").value("C"))
                    .andExpect(jsonPath("$.data.sampleCount").value(2))
                    .andExpect(jsonPath("$.data.lastReceivedAt").exists())
                    .andReturn().getResponse().getContentAsString();

            // 숫자는 원문으로 본다 — DECIMAL(10,4) 라 자릿수까지가 계약이다.
            assertThat(본문).contains("\"avg\":25.0000").contains("\"min\":24.0000").contains("\"max\":26.0000");
        }

        @Test
        @DisplayName("암모니아는 등급 칸을 채우고 연속형 칸은 null 로 둔다")
        void ammoniaSummaryFillsLevelSide() throws Exception {
            long[] ids = insertUserWithTank();
            LocalDateTime 지금 = utcNow();
            insertReading(ids[1], "AMMONIA", "0", 지금.minusMinutes(30));
            insertReading(ids[1], "AMMONIA", "2", 지금.minusMinutes(20));   // ALARM

            String 본문 = mockMvc.perform(get(summaryPath(ids[1])).param("metric", "AMMONIA")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.worstLevel").value("ALARM"))
                    .andExpect(jsonPath("$.data.abnormalCount").value(1))
                    .andExpect(jsonPath("$.data.sampleCount").value(2))
                    .andReturn().getResponse().getContentAsString();

            assertThat(본문).as("등급의 평균은 물리적 의미가 없다").contains("\"avg\":null");
        }

        @Test
        @DisplayName("🔴 염도는 계단형이라 avg 가 null 이다 — 접점이 둘뿐이라 중간값이 존재하지 않는다")
        void salinitySummaryDropsAverage() throws Exception {
            long[] ids = insertUserWithTank();
            LocalDateTime 지금 = utcNow();
            // 2026-08-05 실측 두 값 — 과수위(26.3927)와 저수위(36.2900)가 같은 시간대에 오갔다.
            insertReading(ids[1], "SALINITY", "26.3927", 지금.minusMinutes(30));
            insertReading(ids[1], "SALINITY", "36.2900", 지금.minusMinutes(20));

            String 본문 = mockMvc.perform(get(summaryPath(ids[1])).param("metric", "SALINITY")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.valueKind").value("STEP"))
                    .andExpect(jsonPath("$.data.unit").value("ppt"))
                    .andExpect(jsonPath("$.data.sampleCount").value(2))
                    .andReturn().getResponse().getContentAsString();

            assertThat(본문)
                    .as("31.3414 는 어떤 수위에서도 관측되지 않는다")
                    .contains("\"avg\":null");
            assertThat(본문).as("양 끝은 실제로 관측된 값이라 그대로 준다")
                    .contains("\"max\":36.2900").contains("\"min\":26.3927");
        }

        @Test
        @DisplayName("활동량은 vision_result 에서 온다 — sensor_reading 에는 그 행이 없다")
        void activitySummaryComesFromVision() throws Exception {
            long[] ids = insertUserWithTank();
            LocalDateTime 지금 = utcNow();
            insertVision(ids[1], 40, 지금.minusMinutes(20));
            insertVision(ids[1], 60, 지금.minusMinutes(10));

            String 본문 = mockMvc.perform(get(summaryPath(ids[1])).param("metric", "ACTIVITY")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.sampleCount").value(2))
                    .andReturn().getResponse().getContentAsString();

            assertThat(본문).contains("\"avg\":50.0000");
        }

        private Duration 창길이(String 본문) {
            return Duration.between(
                    LocalDateTime.parse(json문자열(본문, "from")),
                    LocalDateTime.parse(json문자열(본문, "to")));
        }

        private String json문자열(String 본문, String 필드) {
            int 시작 = 본문.indexOf("\"" + 필드 + "\":\"") + 필드.length() + 4;
            return 본문.substring(시작, 본문.indexOf('"', 시작));
        }
    }

    @Nested
    @DisplayName("본문 계약")
    class 본문계약 {

        @Test
        @DisplayName("한 페이지는 기본 10칸이고 창은 커서에서 역산한다")
        void defaultPageIsTenBuckets() throws Exception {
            long[] ids = insertUserWithTank();

            String 본문 = mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.tankId").value(ids[1]))
                    .andExpect(jsonPath("$.data.metric").value("TEMPERATURE"))
                    .andExpect(jsonPath("$.data.interval").value("HOUR"))
                    .andReturn().getResponse().getContentAsString();

            assertThat(Duration.between(
                    LocalDateTime.parse(json문자열(본문, "from")),
                    LocalDateTime.parse(json문자열(본문, "to"))))
                    .isEqualTo(Duration.ofHours(10));
        }

        @Test
        @DisplayName("🔴 데이터가 없어도 창이 나온다 — 커서가 시간 격자를 따라가기 때문이다")
        void emptyMetricStillReturnsWindow() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(historyPath(ids[1])).param("metric", "PH")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.points").isArray())
                    .andExpect(jsonPath("$.data.points").isEmpty())
                    .andExpect(jsonPath("$.data.pointCount").value(0))
                    .andExpect(jsonPath("$.data.from").exists())
                    .andExpect(jsonPath("$.data.to").exists());
        }

        @Test
        @DisplayName("🔴 더 과거가 없으면 nextCursor 가 null 이다 — 죽은 센서의 무한 스와이프를 막는다")
        void deadSensorStopsPaging() throws Exception {
            long[] ids = insertUserWithTank();

            String 본문 = mockMvc.perform(get(historyPath(ids[1])).param("metric", "PH")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.hasMore").value(false))
                    .andReturn().getResponse().getContentAsString();

            assertThat(본문).contains("\"nextCursor\":null");
        }

        @Test
        @DisplayName("칸에는 bucketStart 만 있고 라벨은 없다 — 축 라벨은 FE 의 buildAxisLabels 몫이다")
        void pointsCarryTimestampsNotLabels() throws Exception {
            long[] ids = insertUserWithTank();
            LocalDateTime 지금 = utcNow();
            insertReading(ids[1], "TEMPERATURE", "25.0", 지금.minusMinutes(10));

            String 본문 = mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.pointCount").value(1))
                    .andExpect(jsonPath("$.data.points[0].bucketStart").exists())
                    .andExpect(jsonPath("$.data.points[0].count").value(1))
                    .andReturn().getResponse().getContentAsString();

            assertThat(본문).contains("\"avg\":25.0000");
            assertThat(본문)
                    .as("우리가 라벨을 만들면 FE 의 앵커 계산과 두 벌이 된다")
                    .doesNotContain("\"label\"");
        }

        @Test
        @DisplayName("암모니아 칸은 등급이고 연속형 칸은 null 이다")
        void ammoniaPointsCarryLevel() throws Exception {
            long[] ids = insertUserWithTank();
            LocalDateTime 지금 = utcNow();

            // 🔴 두 값이 같은 시간 버킷에 있어야 한다.
            //
            //    진행 중인 버킷만 원본(sensor_reading)을 직접 읽고, 닫힌 버킷은
            //    sensor_reading_1h 롤업을 읽는다(SensorGraphRepository:87). 테스트에서는
            //    롤업 잡이 돌지 않으므로 닫힌 버킷에 넣으면 아무것도 조회되지 않는다.
            //
            //    ⚠️ minusMinutes(20)·minusMinutes(10) 은 매시 10~19분에 실행하면
            //    두 값이 서로 다른 시간으로 갈라진다(예: 02:10:30 → 01:50 과 02:00).
            //    그러면 points[0] 이 오래된 SAFE 버킷이 되어 시간당 10분, 약 16.7% 확률로 깨졌다.
            //    (2026-08-04 02:10:30 실패 관측 · S15P11E205-249 에서 고침)
            LocalDateTime 버킷시작 = 지금.truncatedTo(ChronoUnit.HOURS);
            insertReading(ids[1], "AMMONIA", "0", 버킷시작);
            insertReading(ids[1], "AMMONIA", "3", 지금);   // TOXIC

            String 본문 = mockMvc.perform(get(historyPath(ids[1])).param("metric", "AMMONIA")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.points[0].level").value("TOXIC"))
                    .andReturn().getResponse().getContentAsString();

            assertThat(본문).as("등급 칸에 평균을 채우면 물리적 의미가 없는 값이 뜬다")
                    .contains("\"avg\":null");
        }

        @Test
        @DisplayName("활동량 본문도 vision_result 에서 온다")
        void activityHistoryComesFromVision() throws Exception {
            long[] ids = insertUserWithTank();
            insertVision(ids[1], 88, utcNow().minusMinutes(10));

            String 본문 = mockMvc.perform(get(historyPath(ids[1])).param("metric", "ACTIVITY")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.pointCount").value(1))
                    .andReturn().getResponse().getContentAsString();

            assertThat(본문).contains("\"avg\":88.0000");
        }

        @Test
        @DisplayName("cursor 를 그대로 되돌려 보낼 수 있다 — nextCursor 왕복이 성립한다")
        void cursorRoundTrips() throws Exception {
            long[] ids = insertUserWithTank();
            LocalDateTime 지금 = utcNow();
            insertReading(ids[1], "TEMPERATURE", "25.0", 지금.minusHours(30));

            // 첫 페이지: 30시간 전 데이터는 창(10시간) 밖이라 hasMore 가 true 여야 한다
            String 첫장 = mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.hasMore").value(true))
                    .andReturn().getResponse().getContentAsString();

            String 다음커서 = json문자열(첫장, "nextCursor");

            mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                            .param("cursor", 다음커서)
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.to").value(다음커서));
        }

        @Test
        @DisplayName("일 단위는 KST 자정으로 갈린다 — UTC 자정으로 자르면 그래프가 9시간 밀린다")
        void dayBucketsSplitOnKstMidnight() throws Exception {
            long[] ids = insertUserWithTank();

            String 본문 = mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                            .param("interval", "DAY").header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.interval").value("DAY"))
                    .andReturn().getResponse().getContentAsString();

            // 창의 양 끝이 UTC 15:00 = KST 자정에 정렬돼 있어야 한다.
            assertThat(LocalDateTime.parse(json문자열(본문, "from")).getHour()).isEqualTo(15);
            assertThat(LocalDateTime.parse(json문자열(본문, "to")).getHour()).isEqualTo(15);
        }

        @Test
        @DisplayName("size 는 보정한다 — 그래프가 안 보이는 것이 가장 나쁘다")
        void sizeIsClamped() throws Exception {
            long[] ids = insertUserWithTank();

            String 본문 = mockMvc.perform(get(historyPath(ids[1])).param("metric", "TEMPERATURE")
                            .param("size", "0").header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertThat(Duration.between(
                    LocalDateTime.parse(json문자열(본문, "from")),
                    LocalDateTime.parse(json문자열(본문, "to"))))
                    .as("0 이면 창이 없어져 언제나 빈 그래프가 된다")
                    .isEqualTo(Duration.ofHours(1));
        }

        private String json문자열(String 본문, String 필드) {
            int 시작 = 본문.indexOf("\"" + 필드 + "\":\"") + 필드.length() + 4;
            return 본문.substring(시작, 본문.indexOf('"', 시작));
        }
    }

    // =================================================================
    // AI 요약 (S15P11E205-251)
    // =================================================================

    /**
     * 세 번째 엔드포인트. <b>{@code @SpringBootTest} 를 새로 만들지 않고 이 클래스에 붙인다</b> —
     * {@code properties} 를 건드리지 않으면 컨텍스트 캐시 키가 같아 <b>MySQL 컨테이너가 늘지 않는다.</b>
     * 랩탑 여유 메모리가 1~2G 이고 세션이 여럿 도는 환경이라 이 차이가 크다.
     *
     * <h2>여기서 LLM 은 꺼져 있다</h2>
     *
     * {@code llm.enabled} 기본값이 {@code false} 라 {@code DisabledLlmClient} 가 등록된다.
     * 그래서 이 테스트는 <b>외부 호출을 하지 않고</b> 폴백 경로를 검증한다 — 키가 없는 CI 와
     * 다른 팀원 환경에서도 같은 결과가 나와야 한다.
     *
     * <h2>🔴 이 묶음이 막는 것</h2>
     *
     * {@code -240} 이 만든 순수 함수 계층은 <b>프로덕션 호출자가 0건</b>이었다. 컴파일도 되고
     * 단위 테스트도 통과하는데 실행되는 경로가 없었다. 새 컨트롤러가 스프링에 실제로 잡히고
     * 보안 체인을 통과해 서비스까지 닿는지는 <b>슬라이스 테스트로 절대 잡을 수 없다.</b>
     */
    @Nested
    @DisplayName("AI 요약")
    class AI요약 {

        private String aiPath(long tankId) {
            return "/api/v1/tanks/" + tankId + "/graph/ai-summary";
        }

        @Test
        @DisplayName("🔴 경로가 401 이 아니다 — 컨트롤러가 스프링에 잡히고 보안 체인을 통과한다")
        void aiSummaryPathIsReachable() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(aiPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("🔴 LLM 이 꺼져 있어도 200 이고 summary 가 비어 있지 않다 — 빈 카드는 실패가 성공처럼 보인다")
        void neverReturnsBlankSummary() throws Exception {
            long[] ids = insertUserWithTank();
            insertReading(ids[1], "TEMPERATURE", "25.5", utcNow().minusHours(1));

            mockMvc.perform(get(aiPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary").isNotEmpty())
                    .andExpect(jsonPath("$.data.source").value("FALLBACK"));
        }

        @Test
        @DisplayName("표본이 0건이면 모델을 부르지 않고 NO_DATA 문구가 나간다")
        void zeroSampleIsNoData() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(aiPath(ids[1])).param("metric", "ACTIVITY")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.source").value("NO_DATA"))
                    .andExpect(jsonPath("$.data.summary").isNotEmpty());
        }

        @Test
        @DisplayName("요청한 interval 을 그대로 되돌려준다 — 어느 토글의 답인지 확인할 수 있어야 한다")
        void echoesRequestedInterval() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(aiPath(ids[1])).param("metric", "TEMPERATURE")
                            .param("interval", "DAY").header("X-User-Id", ids[0]))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.interval").value("DAY"));
        }

        @Test
        @DisplayName("남의 어항은 403 이다 — 요약 실패와 달리 이건 200 으로 삼키지 않는다")
        void otherUsersTankIsForbidden() throws Exception {
            long[] ids = insertUserWithTank();
            long 남 = insertUser();

            mockMvc.perform(get(aiPath(ids[1])).param("metric", "TEMPERATURE")
                            .header("X-User-Id", 남))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("없는 어항은 404 다")
        void unknownTankIsNotFound() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(aiPath(999_999L)).param("metric", "TEMPERATURE")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("X-User-Id 가 없으면 400 이다")
        void missingUserHeaderIsBadRequest() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(aiPath(ids[1])).param("metric", "TEMPERATURE"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("지원하지 않는 metric·interval 은 400 이다 — 조용히 기본값으로 떨어뜨리지 않는다")
        void invalidParamsAreBadRequest() throws Exception {
            long[] ids = insertUserWithTank();

            mockMvc.perform(get(aiPath(ids[1])).param("metric", "WATER_LEVEL")
                            .header("X-User-Id", ids[0]))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get(aiPath(ids[1])).param("metric", "TEMPERATURE")
                            .param("interval", "WEEK").header("X-User-Id", ids[0]))
                    .andExpect(status().isBadRequest());
        }
    }
}
