package com.smartfishtank.alert;

import com.smartfishtank.notification.infra.FcmSender;
import com.smartfishtank.notification.infra.SendResult;
import com.smartfishtank.sensor.service.TelemetryService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 🔴 전체 루프 — telemetry 한 건 투입부터 알림 대상 조회까지 사슬을 통째로 검증한다.
 *
 * <pre>
 * MQTT payload → sensor_reading 저장 → 도감 범위 조회 → 판정 → Redis 전이
 *              → alert 행 → AlertNotifier → findFcmTokensByTankId → FcmSender.sendAll
 * </pre>
 *
 * <h2>왜 루프여야 하나</h2>
 *
 * <b>사슬 중간이 끊어져도 각 조각의 테스트는 전부 통과한다.</b>
 * {@code tank_livestock} 시드 한 줄이 빠지면 판정이 조용히 건너뛰어지고,
 * {@code push_token} 이 없으면 {@code AlertNotifier} 는 <b>debug 로그만 남기고 정상 종료</b>한다 —
 * 예외가 안 난다. 끝점을 보지 않으면 알림 기능 전체가 죽어도 아무도 모른다.
 *
 * <p>그래서 마지막 단언은 반드시 {@code FcmSender.sendAll} 에 <b>우리 토큰이 실려 도착했는가</b> 다.
 *
 * <h2>구성</h2>
 *
 * MySQL 은 Testcontainers 다 — H2 로 바꾸면 ENUM·파티션·FK 동작이 달라 이 검증이 무의미해진다.
 * Redis 도 실물이다. 판정 상태가 실제로 이어지는지가 이 기능의 핵심이라 mock 으로 대체할 수 없다.
 * {@code FcmSender} 만 mock 이다 — 실제 발송은 서비스 계정 키가 필요하고, 여기서 보려는 것은
 * "발송기까지 도달했는가" 이지 구글이 응답하는가가 아니다.
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "mqtt.enabled=false",
        "fcm.enabled=false"
})
class AlertPipelineLoopTest {

    private static final long TANK_ID = 1L;
    private static final String TOKEN = "loop-test-fcm-token";

    /**
     * 싱글턴 컨테이너 — {@code @Testcontainers} + {@code @Container} 를 쓰지 않는다.
     * 그 조합은 수명이 클래스 단위라 캐시된 스프링 컨텍스트가 죽은 포트에 붙는 사고가 난다
     * ({@code OnboardingTestSupport} 에 그 실측이 적혀 있다).
     */
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static {
        MYSQL.start();
        REDIS.start();
    }

    /** Redis 는 {@code @ServiceConnection} 자동 인식에 기대지 않고 직접 꽂는다. */
    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.data.redis.password", () -> "");
    }

    @MockitoBean
    private FcmSender fcmSender;

    @Autowired
    private TelemetryService telemetryService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StringRedisTemplate redis;

    private int sequence;

    @BeforeEach
    void setUp() {
        when(fcmSender.sendAll(anyList(), anyString(), anyString(), any()))
                .thenReturn(new SendResult(1, 0, List.of()));

        // 🔴 배달을 먼저 지운다. alert_delivery.alert_id 가 alert 를 FK 로 잡고 있어
        //    순서를 바꾸면 무결성 위반으로 setUp 이 통째로 죽는다(V20260806_253).
        jdbc.update("DELETE FROM alert_delivery");
        jdbc.update("DELETE FROM alert");

        // 판정 상태(tank:1:judge)뿐 아니라 억제 창(fcm:dedup:*)도 지워야 한다.
        // 지속 알림이 억제 창에 걸리는 구조라, 창이 남아 있으면 다음 테스트의 첫 발송이
        // 조용히 막혀 "왜 안 나가지" 를 디버깅하게 된다.
        redis.getConnectionFactory().getConnection().serverCommands().flushDb();

        // 토큰이 없으면 AlertNotifier 가 조기 반환해 FcmSender 까지 가지도 못한다.
        // 루프의 끝점을 열려면 이 한 줄이 반드시 있어야 한다.
        jdbc.update("""
                INSERT INTO push_token (user_id, fcm_token, platform, created_at, updated_at)
                VALUES (1, ?, 'ANDROID', NOW(3), NOW(3))
                ON DUPLICATE KEY UPDATE updated_at = NOW(3)
                """, TOKEN);

        sequence = 0;
    }

    // =================================================================

    @Test
    @DisplayName("① 시드 확인 — tank 1 에 흰동가리가 있어야 판정이 돈다")
    void seedIsPresent() {
        // 마이그레이션 V20260801_1 이 채운다. 이게 0행이면 도감 범위를 못 뽑아
        // 판정이 통째로 조용히 건너뛰어진다 — 예외도 로그도 눈에 띄지 않는다.
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM tank_livestock l
                  JOIN marine_species s ON s.species_id = l.species_id
                 WHERE l.tank_id = 1 AND s.common_name = '흰동가리'
                """, Integer.class);

        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("② 루프 — 28.0도 투입 → alert 행 → 우리 토큰이 실려 FcmSender 에 도착한다")
    void telemetryToFcmSender() {
        telemetryService.handle(payload("28.0"), false);

        // ── sensor_reading 에 저장됐다
        assertThat(count("sensor_reading")).isPositive();

        // ── alert 행이 판정 시점의 값을 들고 생겼다
        Map<String, Object> alert = jdbc.queryForMap("SELECT * FROM alert");
        assertThat(alert.get("alert_type")).isEqualTo("WATER_QUALITY");
        assertThat(alert.get("sensor_type")).isEqualTo("TEMPERATURE");
        assertThat(alert.get("severity")).as("28.0 은 여유폭 27.0 도 넘는다").isEqualTo("CRITICAL");
        assertThat(alert.get("status")).isEqualTo("OPEN");
        assertThat((java.math.BigDecimal) alert.get("measured_value")).isEqualByComparingTo("28.0");
        assertThat(alert.get("measured_at")).isNotNull();
        assertThat((String) alert.get("message")).contains("28.0");

        // ── Redis 에 전이 상태가 남았다
        Object state = redis.opsForHash().get("tank:1:judge", "TEMPERATURE");
        assertThat((String) state).contains("\"sev\":\"CRITICAL\"");

        // ── 🔴 배달 행이 같은 트랜잭션에서 함께 생겼다 (-253)
        //    이게 없으면 alert 만 남고 아무의 알림함에도 안 들어간다 —
        //    예외도 로그도 없이 "알림이 안 온다" 하나로만 드러나는 종류의 실패다.
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM alert_delivery d JOIN alert a ON a.alert_id = d.alert_id
                 WHERE d.user_id = 1 AND d.read_at IS NULL AND d.hidden_at IS NULL
                """, Integer.class)).isEqualTo(1);

        // ── 🔴 끝점 — 알림 대상 조회에 우리 토큰이 잡혀 발송기까지 갔다.
        //    대상은 이제 배달 행에서 뽑는다(notifyDelivered) — 위 배달이 없으면 여기가 0명이다.
        verify(fcmSender).sendAll(eq(List.of(TOKEN)), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("③ payload 가 FE 표시 계약을 그대로 만족한다 — stage · UP/DOWN · ℃")
    void payloadMatchesFrontendContract() {
        telemetryService.handle(payload("28.0"), false);

        @SuppressWarnings("rawtypes")
        var captor = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(fcmSender).sendAll(anyList(), anyString(), anyString(), captor.capture());

        @SuppressWarnings("unchecked")
        Map<String, String> data = captor.getValue();
        assertThat(data)
                // 🔴 FE 축(센서명)이다. NotificationType(SENSOR_ABNORMAL)이 아니다.
                .containsEntry("type", "TEMPERATURE")
                .containsEntry("severity", "CRITICAL")   // 처리 긴급도(3단계)
                .containsEntry("stage", "DANGER")        // 화면 표시 등급(4단계)
                .containsEntry("sensorType", "TEMPERATURE")
                .containsEntry("value", "28.0")
                .containsEntry("unit", "℃")             // 표시 계약이다. 저장용 "C" 가 아니다
                .containsEntry("direction", "UP")        // 내부 ABOVE 를 변환한 값이다
                .containsEntry("thresholdMin", "24.0")   // 도감 범위. 여유폭이 아니다
                .containsEntry("thresholdMax", "26.0");
        assertThat(data).containsKey("alertId");

        // Pico 시계가 +9시간 미래라 measuredAt 은 틀린 값이다. 컬럼에는 저장하되 내보내지 않는다.
        assertThat(data).doesNotContainKey("measuredAt");

        // 화면에 쓸 시각은 서버가 판정한 triggeredAt 하나다. -189 목록 API 와 같은 이름이다.
        assertThat(data.get("triggeredAt")).isEqualTo(
                jdbc.queryForObject("SELECT triggered_at FROM alert", java.time.LocalDateTime.class)
                        .toInstant(java.time.ZoneOffset.UTC).toString());

        // 기기가 신고한 값은 컬럼에 그대로 남아 있다 — HW 가 시계를 고치면 살아난다.
        assertThat(jdbc.queryForMap("SELECT * FROM alert").get("measured_at")).isNotNull();
    }

    @Test
    @DisplayName("③-b alert 행에도 stage 와 UP/DOWN 이 들어간다 — 목록 조회와 푸시가 같은 어휘를 쓴다")
    void alertRowUsesContractVocabulary() {
        telemetryService.handle(payload("28.0"), false);

        Map<String, Object> alert = jdbc.queryForMap("SELECT * FROM alert");
        assertThat(alert.get("stage")).isEqualTo("DANGER");
        assertThat(alert.get("direction")).isEqualTo("UP");
    }

    @Test
    @DisplayName("④ 정상값으로 시작하면 아무 일도 없다 — 재시작마다 '정상 복귀' 가 뜨면 안 된다")
    void normalStartIsSilent() {
        telemetryService.handle(payload("25.0"), false);

        assertThat(count("alert")).isZero();
        verify(fcmSender, never()).sendAll(anyList(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("⑤ 지속 알림은 억제 창이 주기를 정한다 — 창 안에서는 시도만 하고 실제로는 안 나간다")
    void continuedAlertIsThrottledByCooldown() {
        telemetryService.handle(payload("28.0"), false);   // 전이 — 우회하고 나간다
        telemetryService.handle(payload("28.5"), false);   // 같은 CRITICAL — 지속, 창 안이라 막힌다
        telemetryService.handle(payload("29.0"), false);

        // 첫 발송이 markDelivered 로 수질 창(10분)을 확정한다. 그 뒤 두 번은 시도는 하되
        // NotificationDeduplicator 가 막는다 — 이게 "창 주기마다 한 번" 의 실제 구현이다.
        verify(fcmSender, times(1)).sendAll(anyList(), anyString(), anyString(), any());
        assertThat(count("alert")).as("지속 알림은 행을 만들지 않는다").isEqualTo(1);
    }

    @Test
    @DisplayName("⑤-b 억제 창이 지나면 지속 알림이 실제로 나간다")
    void continuedAlertPassesOnceWindowExpires() {
        telemetryService.handle(payload("28.0"), false);

        // 창을 인위적으로 만료시킨다 — 10분을 기다릴 수는 없다.
        redis.delete("fcm:dedup:1:SENSOR_ABNORMAL:TEMPERATURE");

        telemetryService.handle(payload("28.5"), false);   // 같은 등급이지만 창이 비었다

        verify(fcmSender, times(2)).sendAll(anyList(), anyString(), anyString(), any());
        assertThat(count("alert")).as("여전히 행은 전이에서만 생긴다").isEqualTo(1);

        // 🔴 지속 알림도 전이 때 만든 행의 id 를 그대로 가리켜야 한다.
        // 안 그러면 사용자가 두 번째 푸시를 눌렀을 때 열 상세가 없다.
        long alertId = jdbc.queryForObject("SELECT alert_id FROM alert", Long.class);

        @SuppressWarnings("rawtypes")
        var captor = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(fcmSender, times(2)).sendAll(anyList(), anyString(), anyString(), captor.capture());

        assertThat(captor.getAllValues())
                .extracting(data -> data.get("alertId"))
                .as("행은 하나, 푸시는 둘. 둘 다 같은 상세를 가리킨다")
                .containsExactly(String.valueOf(alertId), String.valueOf(alertId));
    }

    @Test
    @DisplayName("⑥ 회복하면 SENSOR_RECOVERED 가 나가고 자기 alert 행을 갖는다")
    void recovery() {
        telemetryService.handle(payload("28.0"), false);
        telemetryService.handle(payload("25.0"), false);

        assertThat(count("alert")).isEqualTo(2);
        String last = jdbc.queryForObject(
                "SELECT severity FROM alert ORDER BY alert_id DESC LIMIT 1", String.class);
        assertThat(last).isEqualTo("INFO");
    }

    @Test
    @DisplayName("⑦ retained 메시지는 판정하지 않는다 — 재시작할 때마다 옛 값으로 알림이 나가면 안 된다")
    void retainedIsNotJudged() {
        telemetryService.handle(payload("28.0"), true);

        // 저장은 한다. 판정만 건너뛴다.
        assertThat(count("sensor_reading")).isPositive();
        assertThat(count("alert")).isZero();
        verify(fcmSender, never()).sendAll(anyList(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("⑧ 🔴 떨림 27.1→26.9→27.1→26.9 는 4건이 나간다 — TASK.md 테스트 절과 충돌한다")
    void flapping() {
        telemetryService.handle(payload("27.1"), false);   // CRITICAL
        telemetryService.handle(payload("26.9"), false);   // WARNING
        telemetryService.handle(payload("27.1"), false);   // CRITICAL
        telemetryService.handle(payload("26.9"), false);   // WARNING

        // ⚠️ TASK.md "테스트에서 반드시 볼 것" 은 1건을 요구하지만, 그 숫자는
        //    "완화만 쿨타임 + 발송했을 때만 갱신" 규칙에서 나온다. E절이 그 두 규칙을
        //    명시적으로 폐기했다("되살리지 마라"). 폐기된 규칙 없이는 매 전이가 발송이다.
        //    E절이 더 나중이라 그쪽을 따랐다. 관제탑 확인이 필요하다.
        assertThat(count("alert")).isEqualTo(4);
        verify(fcmSender, times(4)).sendAll(anyList(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("⑨ 발송기가 터져도 telemetry 수신이 멈추지 않는다 — Paho 콜백까지 새면 연결이 끊긴다")
    void senderFailureDoesNotBreakIngestion() {
        when(fcmSender.sendAll(anyList(), anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("FCM 장애"));

        telemetryService.handle(payload("28.0"), false);

        // 예외가 나가지 않았고, 기록은 남았다.
        assertThat(count("alert")).isEqualTo(1);
        verify(fcmSender, atLeastOnce()).sendAll(anyList(), anyString(), anyString(), any());
    }

    // ================================================================= 헬퍼

    /** 5초 간격으로 이어지는 telemetry. measuredAt 이 겹치면 uq_reading 에 걸린다. */
    private String payload(String temperature) {
        String measuredAt = "2026-08-01T05:%02d:%02dZ".formatted(sequence / 12, (sequence % 12) * 5);
        sequence++;
        return """
                {"sequence": %d, "measuredAt": "%s", "temperature": %s}
                """.formatted(sequence, measuredAt, temperature);
    }

    private long count(String table) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }
}
