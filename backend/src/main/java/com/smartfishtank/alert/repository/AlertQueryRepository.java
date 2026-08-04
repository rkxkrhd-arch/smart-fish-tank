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
 * <h2>🔴 이 계층의 축은 {@code alert_delivery} 다 (S15P11E205-253)</h2>
 *
 * 예전에는 {@code alert} 를 어항 단위로 읽고 {@code alert_read}·{@code alert_hidden} 을
 * 사용자별로 덧댔다. 지금은 <b>배달 행이 곧 내 알림함</b>이다.
 *
 * <pre>
 * 사건   alert            어항 단위. 전이 하나 = 행 하나. 그대로다
 * 배달   alert_delivery   (user_id, alert_id) + read_at·hidden_at
 * </pre>
 *
 * <p>그래서 조회에서 <b>{@code tank_member} 조인이 사라졌다</b> — 배달 행이 있다는 것 자체가
 * 그 시점에 구성원이었다는 뜻이다. {@code user_notification_setting} 도 보지 않는다 —
 * 설정은 배달할 때 이미 걸렸다({@code AlertDeliveryRepository}). <b>판단은 한 곳이다.</b>
 * 여기서 다시 걸면 "푸시는 갔는데 목록에는 없는" 알림이 생긴다.
 *
 * <p>{@code alert_read}·{@code alert_hidden} 은 <b>더 이상 읽지도 쓰지도 않는다.</b>
 * 테이블은 남아 있지만(롤백 대비 · V20260806_253 참고) 이 파일에 참조가 없어야 한다.
 * 후속 티켓에서 DROP 한다.
 *
 * <h2>🔴 숨김은 <b>읽는 쿼리 전부</b>가 알아야 한다</h2>
 *
 * 사용자별 삭제({@code hidden_at})는 조회 네 곳이 함께 알아야 한다. 하나라도 빠지면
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
 * alert_delivery  엔티티가 없다. 복합 PK 이고 다중 테이블 UPDATE 라 어차피 네이티브다
 * tank_member     엔티티가 없다(어항 도메인은 이 브랜치 소유가 아니다)
 * tank            엔티티가 없다
 * </pre>
 *
 * JPA 로 가도 전부 {@code nativeQuery = true} 가 되므로 얻는 것이 없고,
 * {@code alert_delivery} 를 위해 가짜 엔티티를 만들면 {@code ddl-auto: validate} 대상만 늘어난다.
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
     * <p>{@code d.read_at IS NOT NULL} 이 읽음 여부다. <b>{@code alert.status} 를 쓰지 않는다</b> —
     * 그 컬럼은 전부 {@code OPEN} 이라 모든 알림이 안 읽음으로 나온다.
     *
     * <p>{@code is_hidden} 도 같은 방식이다. 목록은 이 값이 참인 행을 <b>걸러내고</b>,
     * 상세는 <b>실어 보낸다</b>. 같은 컬럼을 두 쿼리가 다르게 쓴다.
     *
     * <p>배달 행이 없으면({@link #findById} 만 해당) 둘 다 {@code NULL} → {@code false} 다.
     * "안 읽었고 안 지웠다" 이므로 사실과 어긋나지 않는다.
     */
    private static final String COLUMNS = """
            a.alert_id, a.tank_id, a.alert_type, a.sensor_type, a.severity, a.stage,
            a.direction, a.message, a.triggered_at, a.measured_value,
            (d.read_at   IS NOT NULL) AS is_read,
            (d.hidden_at IS NOT NULL) AS is_hidden
            """;

    /**
     * 내 배달 행. <b>목록 계열은 이 조인이 곧 필터다.</b>
     *
     * <p>{@code INNER} 라 배달받지 않은 알림은 조인에서 빠진다. 가입 전에 발생한 알림,
     * 설정을 꺼 둔 종류가 여기서 걸러진다 — {@code WHERE} 절에 조건을 더 붙이지 않는다.
     *
     * <p>조인 조건에 사용자를 넣지 않으면 남의 읽음·남의 삭제가 섞인다.
     * 한 어항을 여러 사람이 보므로 이건 이론이 아니라 기본 상황이다.
     *
     * <p>⚠️ 물음표가 <b>하나</b>다({@code -253} 이전에는 둘이었다 — {@code alert_read} ·
     * {@code alert_hidden} 을 따로 조인했다). {@code JdbcTemplate} 은 위치 파라미터라
     * <b>파라미터 개수가 바뀐 것 자체가 위험</b>이고, 순서를 틀리면 예외 없이 조용히
     * 빈 결과가 나온다. 이 조인을 쓰는 쿼리는 {@code userId} 를 <b>맨 앞</b>에 넘긴다 —
     * 조인이 {@code WHERE} 보다 앞에 있기 때문이다.
     */
    private static final String DELIVERY_JOIN = """
            JOIN alert_delivery d ON d.alert_id = a.alert_id AND d.user_id = ?
            """;

    /**
     * 같은 조인의 {@code LEFT} 판. <b>{@link #findById} 전용이다.</b>
     *
     * <p>상세는 배달 여부로 거르지 않는다(그 메서드 javadoc 참고). 그런데 읽음·숨김 값은
     * 실어 보내야 하므로 조인 자체는 필요하다. {@code INNER} 를 쓰면 배달받지 않은 알림의
     * 상세가 404 가 되어 <b>푸시를 탭했을 때 앱이 오류 화면을 띄운다.</b>
     */
    private static final String DELIVERY_JOIN_OPTIONAL = """
            LEFT JOIN alert_delivery d ON d.alert_id = a.alert_id AND d.user_id = ?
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

    /**
     * 어항의 알림 한 페이지. 최신순이고 <b>내가 숨긴 것은 빠진다.</b>
     *
     * <p>배달받지 않은 알림도 빠진다 — 조인이 {@code INNER} 라 저절로 그렇게 된다.
     *
     * <p>args: userId, tankId, filter…, size, offset
     */
    public List<AlertRow> findPage(long tankId, long userId, AlertTypeFilter filter, int page, int size) {
        String sql = "SELECT " + COLUMNS + " FROM alert a " + DELIVERY_JOIN
                + " WHERE a.tank_id = ? AND d.hidden_at IS NULL" + filter.sqlClause()
                + " ORDER BY a.triggered_at DESC, a.alert_id DESC"
                + " LIMIT ? OFFSET ?";
        List<Object> args = new ArrayList<>(List.of(userId, tankId));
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
     *
     * <h2>🔴 인자 순서가 {@code -253} 에서 뒤집혔다</h2>
     *
     * 예전에는 {@code (tankId, userId)} 였다. {@code NOT EXISTS} 의 물음표가
     * {@code a.tank_id = ?} <b>뒤</b>에 있었기 때문이다. 지금은 배달 조인이 {@code WHERE}
     * 보다 앞이라 {@code (userId, tankId)} 다.
     *
     * <p>이 파일에서 <b>가장 위험한 줄이다</b> — 개수가 2로 그대로이고 둘 다 {@code long} 이라
     * 뒤집힌 채로도 컴파일·실행이 통과하고 <b>결과만 0건</b>이 된다. 다른 메서드는 개수가
     * 줄어 예외라도 나지만 여기만 조용하다. 통합 테스트가 유일한 방어선이다.
     *
     * <p>args: userId, tankId, filter…
     */
    public long countVisible(long tankId, long userId, AlertTypeFilter filter) {
        String sql = "SELECT COUNT(*) FROM alert a " + DELIVERY_JOIN
                + " WHERE a.tank_id = ? AND d.hidden_at IS NULL" + filter.sqlClause();
        List<Object> args = new ArrayList<>(List.of(userId, tankId));
        args.addAll(filter.params());
        Long count = jdbc.queryForObject(sql, Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    /**
     * 알림 하나. 소유 어항 확인은 호출자가 {@link AlertRow#tankId()} 로 한다.
     *
     * <p>🔴 <b>숨겼다고 걸러내지 않는다.</b> 목록과 다른 점이고, 의도한 것이다.
     * 근거는 {@code AlertQueryService.getAlert} 에 적어 두었다 — 요약하면 푸시를 탭해서
     * 들어오는 경로라 404 를 주면 앱이 오류 화면을 띄우기 때문이다.
     * 대신 {@link AlertRow#hidden()} 으로 사실을 그대로 올려보낸다.
     *
     * <h2>🔴 배달 행이 없어도 걸러내지 않는다 ({@code -253})</h2>
     *
     * 같은 판단을 배달에도 적용한다. 알림 설정을 껐거나 가입 전 알림이라 배달 행이 없어도
     * <b>상세는 열린다</b>({@code LEFT JOIN}). 푸시를 탭한 사용자에게 404 를 주지 않는 것이
     * 이 메서드의 존재 이유이고, 배달 여부는 그 판단을 바꾸지 않는다.
     *
     * <p>그때 {@code read}·{@code hidden} 은 둘 다 {@code false} 로 나간다.
     * "안 읽었고 안 지웠다" 이므로 거짓말이 아니다.
     *
     * <p>⚠️ 조인 대상만 {@code alert_delivery} 로 옮겼다. 이 티켓 이후 {@code alert_read} ·
     * {@code alert_hidden} 에는 <b>새 행이 쓰이지 않아</b>, 그대로 두면 상세의 {@code read} 가
     * 영원히 {@code false} 로 굳는다 — 예외도 로그도 없이.
     *
     * <p>args: userId, alertId
     */
    public Optional<AlertRow> findById(long alertId, long userId) {
        String sql = "SELECT " + COLUMNS + " FROM alert a " + DELIVERY_JOIN_OPTIONAL
                + " WHERE a.alert_id = ?";
        return jdbc.query(sql, MAPPER, userId, alertId).stream().findFirst();
    }

    /**
     * 안 읽은 개수.
     *
     * <p>{@code tank_member} 조인이 <b>사라졌다</b>({@code -253}). 그 조인은 원래
     * "알림 수신 대상과 개수를 일치시키는" 장치였는데, 이제 배달 조인이 그 일을 정확히 한다 —
     * <b>배달받은 것만 세므로 수신 대상과 개수가 정의상 같다.</b>
     * 권한 자체는 호출 전에 따로 검사한다(여기서만 걸면 권한 없는 사용자가 403 이 아니라
     * <b>0</b> 을 받고, FE 는 그것을 "알림 없음" 으로 표시해 아무도 이상을 눈치채지 못한다).
     *
     * <h2>🔴 숨긴 알림은 세지 않는다</h2>
     *
     * 이 절이 빠지는 것이 이 기능에서 가장 흔한 사고다. 목록에서는 사라졌는데 배지에는
     * 숫자가 남아 사용자가 <b>"지웠는데 안 지워졌다"</b> 고 느낀다.
     * 예외도 로그도 나지 않아 신고를 받고서야 알게 된다.
     *
     * <p>숨김을 읽음으로 대신 처리하지 않는 이유이기도 하다. 지울 때 {@code read_at} 을
     * 채워 버리면 배지는 맞지만 <b>"안 읽고 지운" 알림이 읽은 것으로 집계된다.</b>
     * 두 시각을 끝까지 따로 두고, 여기서 조건 둘로 합쳐 센다.
     *
     * <h2>🔴 텍스트 블록 이어붙이기 사고 지점이었다</h2>
     *
     * 이 메서드와 {@link #markAllRead} 는 {@code AND \s"""} + 상수 형태였고, {@code \s} 를
     * 빠뜨려 {@code "ANDNOT EXISTS"} 가 된 적이 있다({@code -244}, 핫픽스 {@code !69}).
     * {@code -253} 에서 상수 이어붙이기가 사라져 그 형태 자체가 없어졌다 —
     * 남은 접합부는 {@code filter.sqlClause()} 뿐이고 그 조각은 {@code " AND "} 로 시작한다.
     *
     * <p>args: userId, tankId, filter…
     */
    public long countUnread(long tankId, long userId, AlertTypeFilter filter) {
        String sql = "SELECT COUNT(*) FROM alert a " + DELIVERY_JOIN
                + " WHERE a.tank_id = ? AND d.hidden_at IS NULL AND d.read_at IS NULL"
                + filter.sqlClause();
        List<Object> args = new ArrayList<>(List.of(userId, tankId));
        args.addAll(filter.params());
        Long count = jdbc.queryForObject(sql, Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    /**
     * 읽음으로 표시한다. <b>멱등이다</b> — 두 번 불러도 {@code read_at} 은 처음 값 그대로다.
     *
     * <p>{@code AND read_at IS NULL} 이 그 멱등을 만든다. 다시 열 때마다 갱신되면
     * "언제 처음 봤나" 를 잃는다. {@code -253} 이전에는 같은 뜻을
     * {@code ON DUPLICATE KEY UPDATE read_at = read_at} 로 표현했다.
     *
     * <h2>배달 행이 없으면 아무 일도 하지 않는다</h2>
     *
     * 설정을 껐거나 가입 전 알림이라 내 알림함에 없는 알림을 상세로 연 경우다
     * ({@link #findById} 는 그것을 허용한다). 그 알림은 목록에도 배지에도 없으므로
     * 읽음으로 만들 대상이 없고, <b>행을 새로 만들어 배달을 소급 생성하지 않는다</b> —
     * 그러면 "가입 전 알림이 안 보인다" 는 이 티켓의 결정이 상세 진입 한 번으로 무너진다.
     *
     * <p>args: readAt, userId, alertId
     */
    public void markRead(long alertId, long userId, LocalDateTime readAt) {
        jdbc.update("""
                UPDATE alert_delivery SET read_at = ?
                 WHERE user_id = ? AND alert_id = ? AND read_at IS NULL
                """, readAt, userId, alertId);
    }

    // ---------------------------------------------------------------- 일괄 처리·숨김

    /*
     * 🔴 아래 넷은 왜 INSERT 가 아니라 UPDATE 인가 (S15P11E205-253)
     *
     * 배달 행이 알림 발생 시점에 이미 만들어져 있기 때문이다. 읽음·숨김은 그 행의
     * 시각을 채우는 일이지 행을 만드는 일이 아니다. 옛 설계에서는 행의 존재가 곧
     * 사건이라 INSERT IGNORE 였다.
     *
     * ① 반환값이 정확해야 한다. FE 는 응답의 count 로 화면을 갱신한다.
     *    "AND <컬럼> IS NULL" 가드가 있어 매치된 행 = 실제로 바뀐 행이고,
     *    그래서 affected-rows 가 곧 "새로 처리한 건수" 다.
     *    ⚠️ 이 가드가 없으면 값이 정확하지 않다 — Connector/J 는 기본값
     *    (useAffectedRows=false)에서 "찾은 행 수" 를 돌려주므로 이미 읽은 것까지 세게 된다.
     * ② 멱등이 공짜로 따라온다. 두 번 눌러도 두 번째는 0건이고 200 이다.
     * ③ 남의 알림함을 건드릴 수 없다. 모든 문장에 d.user_id = ? 가 있다.
     *    전체읽기·전체삭제가 "나에게만" 인 것이 여기서 보장된다(2026-08-04 결정 ①) —
     *    FE 는 어항 전체 적용을 제안했으나 채택하지 않았다. 되돌릴 수단이 없어서다.
     *
     * 성능: 어느 것도 행을 하나씩 읽어 루프 돌지 않는다. 수천 건이어도 왕복 한 번이다.
     * 일괄 두 개는 MySQL 의 다중 테이블 UPDATE 다 — 탭 필터가 alert 컬럼을 봐야 해서
     * alert 를 조인한다. 그 문법이라 ORDER BY·LIMIT 은 쓸 수 없는데, 여기 필요 없다.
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
     * <h2>🔴 나에게만 적용한다 (2026-08-04 결정 ①)</h2>
     *
     * {@code d.user_id = ?} 가 그 경계다. FE 는 "어항 전체 적용" 을 제안했으나 채택하지 않았다 —
     * 되돌릴 수단이 없어 A 가 실수로 누르면 B·C 의 알림함이 통째로 비워진다.
     * 개별삭제와 같은 규칙을 유지한다: <b>되돌릴 수 없는 동작을 남에게 미치지 않는다.</b>
     *
     * @param readAt 모든 행이 <b>같은 시각</b>을 갖는다. 한 번의 사용자 동작이므로 그게 맞다
     * @return 새로 읽음 처리된 건수. 이미 다 읽었으면 0 이다
     *
     * <p>args: readAt, userId, tankId, filter…
     */
    public int markAllRead(long tankId, long userId, AlertTypeFilter filter, LocalDateTime readAt) {
        String sql = "UPDATE alert_delivery d JOIN alert a ON a.alert_id = d.alert_id"
                + " SET d.read_at = ?"
                + " WHERE d.user_id = ? AND a.tank_id = ?"
                + " AND d.hidden_at IS NULL AND d.read_at IS NULL"
                + filter.sqlClause();
        List<Object> args = new ArrayList<>(List.of(readAt, userId, tankId));
        args.addAll(filter.params());
        return jdbc.update(sql, args.toArray());
    }

    /**
     * 알림 하나를 <b>나에게만</b> 숨긴다. {@code alert} 행은 지우지 않는다
     * (사유 셋은 {@code V20260803_244} 에 그대로 유효하다 — 어항 단위 vs 사용자 단위 ·
     * Redis {@code JudgeState.alertId} 참조 · {@code ai_report.alert_id} FK).
     *
     * <p>배달 행이 없으면 0 이다. 내 알림함에 없는 것을 지울 수는 없고, 그래도 200 이다
     * (멱등) — 이미 지운 것과 구별할 필요가 없다.
     *
     * @return 새로 숨겼으면 1, 이미 숨겼거나 배달받지 않았으면 0
     *
     * <p>args: hiddenAt, userId, alertId
     */
    public int hide(long alertId, long userId, LocalDateTime hiddenAt) {
        return jdbc.update("""
                UPDATE alert_delivery SET hidden_at = ?
                 WHERE user_id = ? AND alert_id = ? AND hidden_at IS NULL
                """, hiddenAt, userId, alertId);
    }

    /**
     * 어항의 알림 전부를 <b>나에게만</b> 숨긴다.
     *
     * <p>이미 숨긴 것은 {@code hidden_at IS NULL} 가드가 걸러낸다 — 반환값이
     * "새로 숨긴 건수" 여야 하기 때문이다.
     *
     * <h2>🔴 남의 알림함은 건드리지 않는다 (2026-08-04 결정 ①)</h2>
     *
     * FE 는 "어항 전체 삭제" 를 제안했으나 채택하지 않았다. 되돌릴 수단이 없어서다 —
     * A 가 실수로 누르면 B·C 의 알림함이 통째로 비워지고 복구할 방법이 없다.
     * 개별삭제와 같은 규칙이다.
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
     *
     * <p>args: hiddenAt, userId, tankId, filter…
     */
    public int hideAll(long tankId, long userId, AlertTypeFilter filter, LocalDateTime hiddenAt) {
        String sql = "UPDATE alert_delivery d JOIN alert a ON a.alert_id = d.alert_id"
                + " SET d.hidden_at = ?"
                + " WHERE d.user_id = ? AND a.tank_id = ? AND d.hidden_at IS NULL"
                + filter.sqlClause();
        List<Object> args = new ArrayList<>(List.of(hiddenAt, userId, tankId));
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
