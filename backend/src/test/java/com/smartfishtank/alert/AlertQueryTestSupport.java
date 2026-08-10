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
     * 수질 알림 하나. <b>그 어항 구성원 전원에게 배달까지 한다</b>(S15P11E205-253).
     *
     * <h2>🔴 배달을 함께 하는 이유</h2>
     *
     * 조회가 {@code alert_delivery} 를 {@code INNER JOIN} 하므로, {@code alert} 행만 넣으면
     * <b>목록·배지·전체읽기·전체삭제가 전부 0건</b>이 된다. 운영에서는
     * {@code AlertRecorder} 가 저장과 배달을 한 메서드로 묶어 두 곳이 갈라지지 않게 하는데,
     * 픽스처가 그것을 흉내내지 않으면 테스트가 <b>실제와 다른 세계</b>를 만든다.
     *
     * <p>여기서는 설정을 보지 않고 전원에게 배달한다({@code fanOutToAllMembers} 와 같은 모양).
     * 설정이 걸리는 경로는 실제 {@code AlertDeliveryRepository} 로 검증한다
     * ({@code AlertDeliveryApiTest}) — 픽스처가 그 SQL 을 흉내내면 검증할 대상이 사라진다.
     *
     * <p>배달 없는 상황(가입 전 알림 · 설정을 끈 종류)이 필요하면
     * {@link #insertAlertWithoutDelivery} 를 쓴다.
     *
     * @param triggeredAt <b>UTC</b> 로 넣는다. 응답에서 {@code +09:00} 으로 변환되는지 보려면
     *                    저장값이 UTC 라는 전제가 지켜져야 한다
     */
    protected long insertAlert(long tankId, String sensorType, String severity, String stage,
                               String direction, String message, LocalDateTime triggeredAt,
                               BigDecimal measuredValue) {
        long alertId = insertAlertWithoutDelivery(tankId, sensorType, severity, stage, direction,
                message, triggeredAt, measuredValue);
        deliverToAllMembers(alertId, tankId);
        return alertId;
    }

    /**
     * {@code alert} 행만 만든다. <b>아무에게도 배달되지 않는다.</b>
     *
     * <pre>
     * 가입 전에 발생한 알림          알림 → 그 뒤에 구성원 추가
     * 설정을 꺼 둔 종류              배달 대상에서 빠진 상태
     * </pre>
     *
     * 두 경우 모두 목록·배지에서 빠지고 <b>상세는 열린다</b>(그 판단은 {@code findById} 참고).
     */
    protected long insertAlertWithoutDelivery(long tankId, String sensorType, String severity,
                                              String stage, String direction, String message,
                                              LocalDateTime triggeredAt, BigDecimal measuredValue) {
        jdbc.update("""
                INSERT INTO alert (tank_id, alert_type, sensor_type, severity, stage, direction,
                                   status, message, triggered_at, last_alert_at, created_at,
                                   measured_value)
                VALUES (?, 'WATER_QUALITY', ?, ?, ?, ?, 'OPEN', ?, ?, ?, ?, ?)
                """, tankId, sensorType, severity, stage, direction, message,
                triggeredAt, triggeredAt, triggeredAt, measuredValue);
        return lastId();
    }

    /** 그 어항 구성원 전원에게 배달한다. 설정을 보지 않는다. */
    protected int deliverToAllMembers(long alertId, long tankId) {
        return jdbc.update("""
                INSERT INTO alert_delivery (user_id, alert_id)
                SELECT tm.user_id, ? FROM tank_member tm WHERE tm.tank_id = ?
                """, alertId, tankId);
    }

    /** 한 사람에게만 배달한다. "A 는 받고 B 는 못 받은" 상황을 만들 때 쓴다. */
    protected void deliverTo(long alertId, long userId) {
        jdbc.update("INSERT INTO alert_delivery (user_id, alert_id) VALUES (?, ?)",
                userId, alertId);
    }

    /** 수온 위험 알림. 값과 시각만 다르게 여러 건 만들 때 쓴다. */
    protected long insertTemperatureAlert(long tankId, LocalDateTime triggeredAt, String value) {
        return insertAlert(tankId, "TEMPERATURE", "CRITICAL", "DANGER", "UP",
                "28.0℃ · 권장 24.0~26.0℃ · 쿨러와 환기를 확인해 주세요",
                triggeredAt, new BigDecimal(value));
    }

    /**
     * AI 이상 행동 알림({@code S15P11E205-259}). <b>{@code sensor_type} 이 {@code NULL} 이다.</b>
     *
     * <p>활동량은 센서가 아니라 비전 결과다. 그래서 {@code AlertTypeResolver.resolve} 가
     * 센서 분기를 건너뛰고 {@code alert_type} 으로 응답 {@code type} 을 정한다 —
     * 이 픽스처가 {@code sensor_type} 을 채우면 그 경로를 검증하지 못한다.
     *
     * <p>{@code measured_value} 도 {@code NULL} 이다. 활동량은 무차원이라
     * {@code AlertQueryService.value()} 가 {@code sensor_type} 이 없으면 어차피 키를 뺀다.
     *
     * @param direction {@code "DOWN"} 저활동 · {@code "UP"} 과활동 · {@code null} 회복
     */
    protected long insertBehaviorAlert(long tankId, LocalDateTime triggeredAt, String direction) {
        boolean recovered = direction == null;
        jdbc.update("""
                INSERT INTO alert (tank_id, alert_type, sensor_type, severity, stage, direction,
                                   status, message, triggered_at, last_alert_at, created_at)
                VALUES (?, 'BEHAVIOR', NULL, ?, ?, ?, 'OPEN', ?, ?, ?, ?)
                """,
                tankId,
                recovered ? "INFO" : "WARNING",
                recovered ? "NORMAL" : "WARNING",
                direction,
                recovered ? "활동이 정상으로 돌아왔습니다"
                        : "DOWN".equals(direction) ? "활동량이 크게 줄었습니다" : "활동량이 크게 늘었습니다",
                triggeredAt, triggeredAt, triggeredAt);

        long alertId = lastId();
        deliverToAllMembers(alertId, tankId);
        return alertId;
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

    /**
     * 읽음 처리된 배달 행 수.
     *
     * <p>{@code -253} 에서 {@code alert_read} 행 수 → {@code read_at} 이 채워진 배달 행 수로
     * 바뀌었다. 뜻은 그대로다 — <b>몇 사람이 이 알림을 읽었나.</b>
     * 옛 테이블은 롤백 대비로 남아 있을 뿐 아무도 쓰지 않는다.
     */
    protected long countReadRows(long alertId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM alert_delivery WHERE alert_id = ? AND read_at IS NOT NULL",
                Long.class, alertId);
    }

    /** 숨김 처리된 배달 행 수. {@link #countReadRows} 와 같은 이유로 축이 바뀌었다. */
    protected long countHiddenRows(long alertId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM alert_delivery WHERE alert_id = ? AND hidden_at IS NOT NULL",
                Long.class, alertId);
    }

    private long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
