package com.smartfishtank.alert.repository;

import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.AlertType;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.service.AlertTypeResolver.AlertTypeFilter;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * 알림 조회·읽음·숨김 저장소.
 *
 * <h2>🔴 숨김은 <b>읽는 쿼리 전부</b>가 알아야 한다</h2>
 *
 * 사용자별 삭제({@code alert_hidden})를 만들면 조회 네 곳이 함께 바뀐다. 하나라도 빠지면
 * <b>예외도 로그도 없이</b> 화면만 어긋난다.
 *
 * <pre>
 * findPage      숨긴 건 목록에서 뺀다
 * countVisible  숨긴 건 총 개수에서 뺀다   ← 안 고치면 목록은 비었는데 totalElements 가 남는다
 * countUnread   숨긴 건 세지 않는다        ← 안 고치면 목록은 비었는데 배지에 숫자가 남는다
 * findById      상세는 <b>빼지 않고</b> 숨김 여부를 실어 보낸다(사유는 아래)
 * </pre>
 *
 * <p>{@code countVisible} 은 원래 {@code countByTank(tankId)} 였다. 숨김이 사용자별이라
 * <b>{@code userId} 가 없으면 셀 수가 없어</b> 시그니처를 바꿨다. 그대로 뒀다면 목록
 * {@code content} 는 비어 있는데 {@code totalPages}·{@code hasNext} 가 살아남아
 * FE 무한스크롤이 빈 페이지를 계속 부른다.
 *
 * <h2>왜 JPA 가 아니라 {@link JdbcTemplate} 인가</h2>
 *
 * 이 계층의 모든 질의가 <b>엔티티가 없는 테이블</b>을 건드린다.
 *
 * <pre>
 * alert_read    엔티티가 없다. 복합 PK 이고 upsert 가 MySQL 전용 문법이라 어차피 네이티브다
 * alert_hidden  같다. alert_read 를 본떠 만들었다(V20260803_244)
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
     *
     * <p>{@code is_hidden} 도 같은 방식이다. 목록은 이 값이 참인 행을 <b>걸러내고</b>,
     * 상세는 <b>실어 보낸다</b>. 같은 컬럼을 두 쿼리가 다르게 쓴다.
     */
    private static final String COLUMNS = """
            a.alert_id, a.tank_id, a.alert_type, a.sensor_type, a.severity, a.stage,
            a.direction, a.message, a.triggered_at, a.measured_value,
            (ar.alert_id IS NOT NULL) AS is_read,
            (ah.alert_id IS NOT NULL) AS is_hidden
            """;

    /**
     * 읽음·숨김 조인.
     *
     * <p>둘 다 <b>사람마다 다르다.</b> 조인 조건에 사용자를 넣지 않으면 남의 읽음·남의 삭제가 섞인다 —
     * 한 어항을 여러 사람이 보므로 이건 이론이 아니라 기본 상황이다.
     *
     * <p>⚠️ 물음표가 <b>둘</b>이다. {@code JdbcTemplate} 은 위치 파라미터라
     * 이 조인을 쓰는 쿼리는 {@code userId} 를 <b>두 번</b>, {@code WHERE} 절 값보다 <b>먼저</b>
     * 넘겨야 한다. 순서를 틀리면 예외 없이 조용히 빈 결과가 나온다.
     */
    private static final String JOINS = """
            LEFT JOIN alert_read   ar ON ar.alert_id = a.alert_id AND ar.user_id = ?
            LEFT JOIN alert_hidden ah ON ah.alert_id = a.alert_id AND ah.user_id = ?
            """;

    /** 내가 숨긴 알림인가. 쓰기 쿼리처럼 조인을 붙일 수 없는 자리에서 쓴다. */
    private static final String NOT_HIDDEN = """
            NOT EXISTS (SELECT 1 FROM alert_hidden ah
                         WHERE ah.alert_id = a.alert_id AND ah.user_id = ?)
            """;

    private final JdbcTemplate jdbc;

    /*
     * 🔴 카테고리(type) 필터가 붙는 쿼리는 넷이다 — 목록 · 총개수 · 안읽은개수 · 전체읽기 · 전체삭제.
     *
     * 다섯 곳 전부 AlertTypeResolver.filterOf 가 만든 같은 절을 그대로 이어 붙인다.
     * 절을 여기서 따로 짜면 안 된다. 정방향(resolve)과 두 벌이 되는 순간
     * "목록에는 보이는데 삭제는 안 되는" 알림이 생기고, 그건 예외도 로그도 없이
     * 사용자가 지워지지 않는 항목을 보고서야 드러난다.
     *
     * 절이 a.sensor_type · a.alert_type 을 쓰므로 아래 쿼리들은 alert 의 별칭이 반드시 a 다.
     * 위치 파라미터라 filter.params() 를 절이 놓인 자리와 같은 순서로 끼워 넣어야 한다 —
     * LIMIT/OFFSET 처럼 뒤에 오는 값보다 먼저다.
     */

    /** 어항의 알림 한 페이지. 최신순이고 <b>내가 숨긴 것은 빠진다.</b> */
    public List<AlertRow> findPage(long tankId, long userId, AlertTypeFilter filter, int page, int size) {
        String sql = "SELECT " + COLUMNS + " FROM alert a " + JOINS
                + " WHERE a.tank_id = ? AND ah.alert_id IS NULL" + filter.sqlClause()
                + " ORDER BY a.triggered_at DESC, a.alert_id DESC"
                + " LIMIT ? OFFSET ?";
        List<Object> args = new ArrayList<>(List.of(userId, userId, tankId));
        args.addAll(filter.params());
        args.add(size);
        args.add((long) page * size);
        return jdbc.query(sql, MAPPER, args.toArray());
    }

    /**
     * 페이지 계산용 총 개수. <b>내가 숨긴 것은 빼고</b> 센다.
     *
     * <p>🔴 여기를 빼먹으면 {@code findPage} 만 고친 것과 같다. {@code content} 는 비어 있는데
     * {@code totalElements}·{@code totalPages}·{@code hasNext} 가 살아남아 FE 가 없는 페이지를
     * 계속 부른다. 배지 사고({@link #countUnread})와 증상이 같다 — 조용하다.
     *
     * <p>읽음 조인은 여전히 필요 없다. 숨김만 알면 된다.
     *
     * <p>필터가 걸리면 <b>그 탭의</b> 총 개수다. 목록과 같은 절을 쓰지 않으면
     * 수온 탭에 3건이 보이는데 {@code totalElements} 는 200 이 된다.
     */
    public long countVisible(long tankId, long userId, AlertTypeFilter filter) {
        List<Object> args = new ArrayList<>(List.of(tankId, userId));
        args.addAll(filter.params());
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM alert a WHERE a.tank_id = ? AND " + NOT_HIDDEN
                        + filter.sqlClause(),
                Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    /**
     * 알림 하나. 소유 어항 확인은 호출자가 {@link AlertRow#tankId()} 로 한다.
     *
     * <p>🔴 <b>숨겼다고 걸러내지 않는다.</b> 목록과 다른 점이고, 의도한 것이다.
     * 근거는 {@code AlertQueryService.getAlert} 에 적어 두었다 — 요약하면 푸시를 탭해서
     * 들어오는 경로라 404 를 주면 앱이 오류 화면을 띄우기 때문이다.
     * 대신 {@link AlertRow#hidden()} 으로 사실을 그대로 올려보낸다.
     */
    public Optional<AlertRow> findById(long alertId, long userId) {
        String sql = "SELECT " + COLUMNS + " FROM alert a " + JOINS + " WHERE a.alert_id = ?";
        return jdbc.query(sql, MAPPER, userId, userId, alertId).stream().findFirst();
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
     *
     * <h2>🔴 숨긴 알림은 세지 않는다</h2>
     *
     * 이 절이 빠지는 것이 이 기능에서 가장 흔한 사고다. 목록에서는 사라졌는데 배지에는
     * 숫자가 남아 사용자가 <b>"지웠는데 안 지워졌다"</b> 고 느낀다.
     * 예외도 로그도 나지 않아 신고를 받고서야 알게 된다.
     *
     * <p>숨김을 읽음으로 대신 처리하지 않는 이유이기도 하다. 지울 때 {@code alert_read} 행을
     * 만들어 버리면 배지는 맞지만 <b>"안 읽고 지운" 알림이 읽은 것으로 집계된다.</b>
     * 두 사건은 끝까지 분리해 두고, 여기서 절 하나로 합쳐 센다.
     */
    public long countUnread(long tankId, long userId, AlertTypeFilter filter) {
        String sql = """
                SELECT COUNT(*)
                  FROM alert a
                  JOIN tank_member tm ON tm.tank_id = a.tank_id AND tm.user_id = ?
                 WHERE a.tank_id = ?
                   AND NOT EXISTS (SELECT 1 FROM alert_read ar
                                    WHERE ar.alert_id = a.alert_id AND ar.user_id = ?)
                   AND \s""" + NOT_HIDDEN + filter.sqlClause();
        List<Object> args = new ArrayList<>(List.of(userId, tankId, userId, userId));
        args.addAll(filter.params());
        Long count = jdbc.queryForObject(sql, Long.class, args.toArray());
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

    // ---------------------------------------------------------------- 일괄 처리·숨김

    /*
     * 🔴 아래 셋은 왜 INSERT IGNORE 이고, 왜 markRead 처럼 ON DUPLICATE KEY UPDATE 가 아닌가
     *
     * ① 반환값이 정확해야 한다. FE 는 응답의 count 로 화면을 갱신한다.
     *    INSERT IGNORE 의 affected-rows 는 "실제로 들어간 행 수" 하나뿐이다(중복은 0).
     *    ON DUPLICATE KEY UPDATE 는 삽입 1 · 갱신 2 · 무변경 0 을 섞어 돌려주므로
     *    "몇 건 처리했나" 를 그것으로 셀 수 없다.
     * ② 멱등이 공짜로 따라온다. 두 번 눌러도 PK 가 중복을 삼키고 200 · count 0 이다.
     * ③ NOT EXISTS 로 미리 걸러 세는 방법도 있지만, 그러면 INSERT 대상 테이블을
     *    같은 문장의 서브쿼리에서 읽게 된다. 중복 판정은 PK 에 맡기는 편이 단순하다.
     *
     * ⚠️ INSERT IGNORE 는 FK 위반도 경고로 낮춘다. 여기서는 안전하다 —
     *    user_id 는 호출 전에 TankAccessGuard 가 구성원임을 확인했고(구성원이면 user 행이 있다),
     *    alert_id 는 alert 테이블 자신에서 SELECT 해 온 값이다. 남는 실패는 중복뿐이다.
     *
     * 성능: 어느 것도 행을 하나씩 읽어 루프 돌지 않는다. 수천 건이어도 왕복 한 번이다.
     */

    /**
     * 어항의 안 읽은 알림을 <b>한 문장으로</b> 전부 읽음 처리한다.
     *
     * <p>숨긴 알림은 건너뛴다. 사용자에게 보이지도 않는 것을 읽음으로 만들면
     * 응답 {@code count} 가 화면에서 사라진 배지 숫자보다 커져 FE 가 갱신을 잘못한다.
     *
     * <p>필터가 걸리면 <b>그 탭만</b> 읽음 처리한다. 사용자 결정이다 —
     * 화면에서 수온 탭을 보고 있는데 pH 알림까지 읽음이 되면 그건 누른 적 없는 동작이다.
     *
     * @param readAt 모든 행이 <b>같은 시각</b>을 갖는다. 한 번의 사용자 동작이므로 그게 맞다
     * @return 새로 읽음 처리된 건수. 이미 다 읽었으면 0 이다
     */
    public int markAllRead(long tankId, long userId, AlertTypeFilter filter, LocalDateTime readAt) {
        String sql = """
                INSERT IGNORE INTO alert_read (user_id, alert_id, read_at)
                SELECT ?, a.alert_id, ?
                  FROM alert a
                 WHERE a.tank_id = ?
                   AND \s""" + NOT_HIDDEN + filter.sqlClause();
        List<Object> args = new ArrayList<>(List.of(userId, readAt, tankId, userId));
        args.addAll(filter.params());
        return jdbc.update(sql, args.toArray());
    }

    /**
     * 알림 하나를 <b>나에게만</b> 숨긴다. 행은 지우지 않는다(사유는 {@code V20260803_244}).
     *
     * @return 새로 숨겼으면 1, 이미 숨긴 것이면 0
     */
    public int hide(long alertId, long userId, LocalDateTime hiddenAt) {
        return jdbc.update("""
                INSERT IGNORE INTO alert_hidden (user_id, alert_id, hidden_at) VALUES (?, ?, ?)
                """, userId, alertId, hiddenAt);
    }

    /**
     * 어항의 알림 전부를 <b>나에게만</b> 숨긴다.
     *
     * <p>이미 숨긴 것은 PK 가 삼킨다. 여기에 {@code NOT EXISTS} 를 덧붙이면 INSERT 대상
     * 테이블을 같은 문장에서 다시 읽게 되는데, 얻는 것 없이 계획만 복잡해진다.
     *
     * <h2>🔴 필터가 걸리면 그 탭만 지운다</h2>
     *
     * 사용자 결정이다. 탭 필터가 지금은 100% 클라이언트 필터라 서버에 {@code type} 이 간 적이
     * 없고, 무한스크롤이 없어 화면에는 최신 20건만 떠 있다. 사용자가 3건을 보고 전체 삭제를
     * 눌렀는데 서버가 어항 전체 200건을 지우면 <b>예외도 로그도 없이 데이터가 사라진다.</b>
     * 되돌릴 수 없는 동작에서 가장 나쁜 조합이다.
     *
     * <p>⚠️ 다만 탭 <b>안에서는</b> 화면 밖 것도 지운다(20건 너머까지).
     * 그건 "수온 알림 전체 삭제" 라는 말과 일치한다 — 어긋나는 축은 타입이지 개수가 아니다.
     *
     * @return 새로 숨긴 건수
     */
    public int hideAll(long tankId, long userId, AlertTypeFilter filter, LocalDateTime hiddenAt) {
        String sql = """
                INSERT IGNORE INTO alert_hidden (user_id, alert_id, hidden_at)
                SELECT ?, a.alert_id, ?
                  FROM alert a
                 WHERE a.tank_id = ?
                """ + filter.sqlClause();
        List<Object> args = new ArrayList<>(List.of(userId, hiddenAt, tankId));
        args.addAll(filter.params());
        return jdbc.update(sql, args.toArray());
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
                rs.getBoolean("is_read"),
                rs.getBoolean("is_hidden"));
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
