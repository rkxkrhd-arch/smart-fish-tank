package com.smartfishtank.alert.repository;

import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.AlertType;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * 알림 조회·읽음 저장소.
 *
 * <h2>왜 JPA 가 아니라 {@link JdbcTemplate} 인가</h2>
 *
 * 이 계층의 모든 질의가 <b>엔티티가 없는 테이블</b>을 건드린다.
 *
 * <pre>
 * alert_read    엔티티가 없다. 복합 PK 이고 upsert 가 MySQL 전용 문법이라 어차피 네이티브다
 * tank_member   엔티티가 없다(어항 도메인은 이 브랜치 소유가 아니다)
 * tank          엔티티가 없다
 * </pre>
 *
 * JPA 로 가도 전부 {@code nativeQuery = true} 가 되므로 얻는 것이 없고,
 * {@code alert_read} 를 위해 가짜 엔티티를 만들면 {@code ddl-auto: validate} 대상만 늘어난다.
 * {@code OnboardingRepository} 가 같은 이유로 {@code JdbcTemplate} 을 쓰는 선례가 있다.
 *
 * <h2>정렬은 {@code triggered_at} 이다</h2>
 *
 * {@code measured_at} 을 쓰면 안 된다. Pico 가 한국 시각을 UTC 라벨로 보내
 * 정확히 +9시간 미래다(실측 {@code clockSkewSeconds = 32398}). 그 축으로 정렬하면 순서가 뒤집힌다.
 * {@code triggered_at} 은 서버가 찍는 값이라 기기 시계에 면역이다.
 *
 * <p>2차 정렬 키로 {@code alert_id} 를 붙인다. {@code triggered_at} 이 {@code DATETIME(3)} 이라
 * <b>같은 밀리초 행이 실제로 나올 수 있고</b>, 그때 정렬이 불안정하면 페이지 경계에서
 * 같은 행이 두 번 보이거나 통째로 사라진다.
 *
 * <p>⚠️ {@code (tank_id, triggered_at)} 인덱스는 없다. 현재 인덱스는
 * {@code idx_alert_tank_status} 와 {@code idx_alert_dedup} 뿐이라 정렬이 filesort 를 탄다.
 * 행이 전이 때만 쌓여 규모가 작아 지금은 문제가 되지 않고, 인덱스 추가는 {@code alert} 테이블
 * {@code ALTER} 라 별도 티켓으로 뺐다(관제탑 승인).
 */
@Repository
@RequiredArgsConstructor
public class AlertQueryRepository {

    /**
     * 조회 컬럼 목록.
     *
     * <p>{@code ar.alert_id IS NOT NULL} 이 읽음 여부다. {@code LEFT JOIN} 이라
     * 내 읽음 행이 없으면 {@code NULL} 이 된다. <b>{@code alert.status} 를 쓰지 않는다</b> —
     * 그 컬럼은 전부 {@code OPEN} 이라 모든 알림이 안 읽음으로 나온다.
     */
    private static final String COLUMNS = """
            a.alert_id, a.tank_id, a.alert_type, a.sensor_type, a.severity, a.stage,
            a.direction, a.message, a.triggered_at, a.measured_value,
            (ar.alert_id IS NOT NULL) AS is_read
            """;

    /** 읽음 여부는 <b>사람마다 다르다.</b> 조인 조건에 사용자를 넣지 않으면 남의 읽음이 섞인다. */
    private static final String READ_JOIN =
            "LEFT JOIN alert_read ar ON ar.alert_id = a.alert_id AND ar.user_id = ?";

    private final JdbcTemplate jdbc;

    /** 어항의 알림 한 페이지. 최신순이다. */
    public List<AlertRow> findPage(long tankId, long userId, int page, int size) {
        String sql = "SELECT " + COLUMNS + " FROM alert a " + READ_JOIN
                + " WHERE a.tank_id = ?"
                + " ORDER BY a.triggered_at DESC, a.alert_id DESC"
                + " LIMIT ? OFFSET ?";
        return jdbc.query(sql, MAPPER, userId, tankId, size, (long) page * size);
    }

    /** 페이지 계산용 총 개수. 읽음 조인이 필요 없어 붙이지 않는다. */
    public long countByTank(long tankId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM alert WHERE tank_id = ?", Long.class, tankId);
        return count == null ? 0 : count;
    }

    /** 알림 하나. 소유 어항 확인은 호출자가 {@link AlertRow#tankId()} 로 한다. */
    public Optional<AlertRow> findById(long alertId, long userId) {
        String sql = "SELECT " + COLUMNS + " FROM alert a " + READ_JOIN + " WHERE a.alert_id = ?";
        return jdbc.query(sql, MAPPER, userId, alertId).stream().findFirst();
    }

    /**
     * 안 읽은 개수.
     *
     * <p>{@code tank_member} 조인은 권한이 아니라 <b>알림 수신 대상과 개수를 일치시키는</b> 장치다.
     * 권한 자체는 호출 전에 따로 검사한다 — 여기서만 걸면 권한 없는 사용자가 403 이 아니라
     * <b>0</b> 을 받고, FE 는 그것을 "알림 없음" 으로 표시해 아무도 이상을 눈치채지 못한다.
     *
     * <p>{@code NOT EXISTS} 는 {@code LEFT JOIN ... IS NULL} 보다 의도가 그대로 드러나고,
     * PK {@code (user_id, alert_id)} 를 그대로 타서 행을 찾는 즉시 멈춘다.
     */
    public long countUnread(long tankId, long userId) {
        String sql = """
                SELECT COUNT(*)
                  FROM alert a
                  JOIN tank_member tm ON tm.tank_id = a.tank_id AND tm.user_id = ?
                 WHERE a.tank_id = ?
                   AND NOT EXISTS (SELECT 1 FROM alert_read ar
                                    WHERE ar.alert_id = a.alert_id AND ar.user_id = ?)
                """;
        Long count = jdbc.queryForObject(sql, Long.class, userId, tankId, userId);
        return count == null ? 0 : count;
    }

    /**
     * 읽음으로 표시한다. <b>멱등이다</b> — 두 번 불러도 행은 하나고 {@code read_at} 도 그대로다.
     *
     * <p>{@code ON DUPLICATE KEY UPDATE read_at = read_at} 은 아무것도 바꾸지 않는 UPDATE 다.
     * 처음 읽은 시각을 보존하려는 것이다 — 다시 열 때마다 갱신되면 "언제 처음 봤나" 를 잃는다.
     *
     * <p>이 절이 실제로 발동한다. PK {@code (user_id, alert_id)} 가 있기 때문이다.
     * ({@code V20260801_1} 이 {@code tank_livestock} 에서 겪은 "제약이 없어 절이 죽어 있는" 상황과 다르다.)
     */
    public void markRead(long alertId, long userId, LocalDateTime readAt) {
        jdbc.update("""
                INSERT INTO alert_read (user_id, alert_id, read_at) VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE read_at = read_at
                """, userId, alertId, readAt);
    }

    // 어항 존재·구성원 확인은 TankAccessRepository 가 한다.
    // 임계값 조회도 같은 확인이 필요해서, 알림 저장소에 묶어 두면 그쪽이 알림을 의존하게 된다.

    // ---------------------------------------------------------------- 매핑

    private static final RowMapper<AlertRow> MAPPER = AlertQueryRepository::mapRow;

    private static AlertRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new AlertRow(
                rs.getLong("alert_id"),
                rs.getLong("tank_id"),
                enumOf(AlertType.class, rs.getString("alert_type")),
                enumOf(SensorType.class, rs.getString("sensor_type")),
                enumOf(Severity.class, rs.getString("severity")),
                enumOf(Stage.class, rs.getString("stage")),
                enumOf(AlertDirection.class, rs.getString("direction")),
                rs.getString("message"),
                timestamp(rs, "triggered_at"),
                rs.getBigDecimal("measured_value"),
                rs.getBoolean("is_read"));
    }

    /**
     * NULL 을 허용하는 ENUM 변환.
     *
     * <p>모르는 값이 오면 {@code null} 로 둔다. DB 에 값이 하나 늘었다는 이유로 조회 API 전체가
     * 500 으로 죽는 것보다, 그 알림 한 줄이 덜 정확한 편이 낫다 —
     * 알림 화면은 사용자가 문제를 확인하러 오는 곳이라 <b>안 뜨는 것이 가장 나쁘다.</b>
     */
    private static <E extends Enum<E>> E enumOf(Class<E> type, String value) {
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * {@code DATETIME(3)} → {@code LocalDateTime}.
     *
     * <p>{@code getObject(..., LocalDateTime.class)} 를 쓴다. {@code getTimestamp} 는
     * <b>JVM 기본 시간대로 해석</b>하는데 DB 연결 URL 에 {@code serverTimezone=Asia/Seoul} 이
     * 걸려 있어(공유 {@code application.yml}) UTC 로 저장한 값이 9시간 밀려 돌아올 수 있다.
     * {@code LocalDateTime} 으로 받으면 시간대 해석 없이 벽시계 값 그대로 온다.
     */
    private static LocalDateTime timestamp(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, LocalDateTime.class);
    }
}
