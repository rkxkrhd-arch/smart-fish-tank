package com.smartfishtank.alert;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;

/**
 * 알림 조회 테스트 공통 바탕 — 컨테이너 하나·컨텍스트 하나를 하위 클래스가 나눠 쓴다.
 *
 * <h2>왜 슬라이스가 아니라 {@code @SpringBootTest} 인가</h2>
 *
 * 이 기능의 위험이 계층 <b>사이</b>에 있기 때문이다. 가장 큰 것 하나만 적으면 —
 * {@code SecurityConfig.PUBLIC_PATHS} 에 {@code "/api/v1/alerts"} 두 줄 중 하나만 빠져도
 * <b>컨트롤러가 아예 호출되지 않는다.</b> 로그도 남지 않는다.
 * 슬라이스 테스트는 보안 체인을 안 띄우므로 그것을 절대 잡지 못한다.
 *
 * <p>{@code @DataJpaTest} 도 맞지 않는다. 조회 계층이 {@code JdbcTemplate} 이고
 * {@code alert_read}·{@code tank_member}·{@code tank} 는 엔티티가 없다.
 *
 * <p>DB 는 {@code OnboardingTestSupport}·{@code PushTokenRepositoryTest} 와 같은 관례로
 * Testcontainers MySQL 이다. H2 로 바꾸면 ENUM·외래키·{@code ON DUPLICATE KEY UPDATE} 가
 * 달라져 <b>읽음 멱등성 검증이 통째로 무의미</b>해진다.
 * MQTT·FCM 은 끈다 — 브로커가 없으면 시작 시 연결 실패 로그가 뜨고, 이 테스트와 무관하다.
 *
 * <p>⚠️ 이 바탕을 쓰는 테스트는 <b>메모리를 많이 쓴다</b>(MySQL 컨테이너 + 전체 컨텍스트).
 * 랩탑 여유가 1.5G 수준이라 여러 세션이 동시에 돌리면 WSL 전체가 멎는다.
 * 실행은 반드시 관제탑이 순서를 잡아준 뒤에 한다.
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "mqtt.enabled=false",
        "fcm.enabled=false"
})
@AutoConfigureMockMvc
abstract class AlertQueryTestSupport {

    /**
     * 싱글턴 컨테이너 — {@code @Testcontainers} + {@code @Container} 를 쓰지 않는다.
     * 그 조합은 수명이 클래스 단위라, 먼저 끝난 클래스가 컨테이너를 내려버리면
     * 캐시된 컨텍스트만 남은 다음 클래스가 죽은 포트로 붙는다
     * ({@code OnboardingTestSupport} 가 같은 사고를 기록해 두었다).
     */
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    static {
        MYSQL.start();
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbc;

    // ---------------------------------------------------------------- 픽스처

    /**
     * 사용자 하나. 이메일은 매번 새로 만든다 — {@code uq_user_email} 때문에
     * 고정값을 쓰면 두 번째 테스트부터 무결성 위반으로 죽는다.
     */
    protected long insertUser() {
        String email = "test-" + UUID.randomUUID() + "@e205.local";
        jdbc.update("""
                INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                VALUES (?, 'x', '테스트', 'ACTIVE', NOW(3), NOW(3))
                """, email);
        return lastId();
    }

    protected long insertTank(long ownerId) {
        jdbc.update("""
                INSERT INTO tank (owner_id, name, created_at, updated_at)
                VALUES (?, '테스트 어항', NOW(3), NOW(3))
                """, ownerId);
        return lastId();
    }

    protected void insertMember(long tankId, long userId) {
        jdbc.update("INSERT INTO tank_member (tank_id, user_id, created_at) VALUES (?, ?, NOW(3))",
                tankId, userId);
    }

    /** 사용자 + 어항 + 구성원을 한 번에. 대부분의 테스트가 이 조합으로 시작한다. */
    protected long[] insertUserWithTank() {
        long userId = insertUser();
        long tankId = insertTank(userId);
        insertMember(tankId, userId);
        return new long[]{userId, tankId};
    }

    /**
     * 수질 알림 하나.
     *
     * @param triggeredAt <b>UTC</b> 로 넣는다. 응답에서 {@code +09:00} 으로 변환되는지 보려면
     *                    저장값이 UTC 라는 전제가 지켜져야 한다
     */
    protected long insertAlert(long tankId, String sensorType, String severity, String stage,
                               String direction, String message, LocalDateTime triggeredAt,
                               BigDecimal measuredValue) {
        jdbc.update("""
                INSERT INTO alert (tank_id, alert_type, sensor_type, severity, stage, direction,
                                   status, message, triggered_at, last_alert_at, created_at,
                                   measured_value)
                VALUES (?, 'WATER_QUALITY', ?, ?, ?, ?, 'OPEN', ?, ?, ?, ?, ?)
                """, tankId, sensorType, severity, stage, direction, message,
                triggeredAt, triggeredAt, triggeredAt, measuredValue);
        return lastId();
    }

    /** 수온 위험 알림. 값과 시각만 다르게 여러 건 만들 때 쓴다. */
    protected long insertTemperatureAlert(long tankId, LocalDateTime triggeredAt, String value) {
        return insertAlert(tankId, "TEMPERATURE", "CRITICAL", "DANGER", "UP",
                "28.0℃ · 권장 24.0~26.0℃ · 쿨러와 환기를 확인해 주세요",
                triggeredAt, new BigDecimal(value));
    }

    /**
     * 🔴 어종 번호를 <b>이름으로</b> 찾는다. 상수로 박으면 안 된다 —
     * {@code species_id} 는 {@code AUTO_INCREMENT} 라 환경마다 다르다(로컬 36 · EC2 39).
     */
    protected long speciesIdByName(String commonName) {
        return jdbc.queryForObject(
                "SELECT species_id FROM marine_species WHERE common_name = ? LIMIT 1",
                Long.class, commonName);
    }

    protected void insertLivestock(long tankId, long speciesId) {
        jdbc.update("""
                INSERT INTO tank_livestock (tank_id, species_id, quantity, added_at, created_at)
                VALUES (?, ?, 1, NOW(3), NOW(3))
                """, tankId, speciesId);
    }

    /** 밀리초로 자른 UTC 현재 시각. {@code DATETIME(3)} 이라 그 아래는 저장되지 않는다. */
    protected LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    protected long countReadRows(long alertId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM alert_read WHERE alert_id = ?", Long.class, alertId);
    }

    private long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
