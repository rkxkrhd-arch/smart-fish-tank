package com.smartfishtank.graph.repository;

import com.smartfishtank.graph.domain.Aggregate;
import com.smartfishtank.graph.domain.BucketAggregate;
import com.smartfishtank.graph.domain.RawProfile;
import com.smartfishtank.graph.domain.StateDwell;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 활동량({@code GraphMetric.ACTIVITY}) 전용 집계. <b>소스가 {@code vision_result} 다.</b>
 *
 * <h2>왜 {@link SensorGraphRepository} 로 못 합치는가</h2>
 *
 * <p>네 지표 중 활동량만 나오는 테이블이 다르다. 나머지 셋은 {@code sensor_reading} 과
 * 그 롤업에서 오지만 활동량은 Jetson 이 넣는 {@code vision_result} 에서 온다.
 * {@code GraphMetric.ACTIVITY} 의 {@code sensorType()} 이 {@code null} 인 것이 그 표시이고,
 * 롤업 테이블의 {@code sensor_type} ENUM 에 {@code ACTIVITY} 가 아예 없어
 * <b>구조적으로 롤업에 들어갈 수 없다.</b> 그래서 원본을 직접 집계하는 경로가 따로 있다.
 *
 * <h2>🔴 규칙이 {@code sensor_reading} 과 정반대다</h2>
 *
 * <pre>
 * sensor_reading  시간축 received_at · PARTITION BY RANGE COLUMNS(measured_at)
 *                 → measured_at 프루닝 하한을 반드시 함께 건다
 * vision_result   시간축 detected_at · 파티션 없음
 *                 → 프루닝이라는 개념 자체가 없다. measured_at 이라는 컬럼도 없다
 * </pre>
 *
 * <p><b>{@code detected_at} 을 보정 없이 그대로 쓴다.</b> Pico 와 달리 Jetson 은 시계가 정확하다
 * ({@code AiVisionPayload} javadoc). {@code sensor_reading} 쪽의 +9시간 이야기를 여기로
 * 옮겨 오면 그래프가 통째로 9시간 밀린다.
 *
 * <p>인덱스는 {@code uq_vision (tank_id, detected_at)} UNIQUE 하나다
 * (V20260730_1 이 중복이던 {@code idx_vision_tank_time} 을 지우고 이것으로 대체했다).
 * 그래서 {@code tank_id = ? AND detected_at >= ? AND detected_at < ?} 가 그대로 인덱스 range 다.
 *
 * <p><b>{@code activity_level} 은 NULL 일 수 있다.</b> {@code AiVisionPayload.activityLevel} 이
 * 래퍼 타입이라 페이로드에서 빠지면 {@code null} 이 그대로 저장된다. 그래서 표본 수를
 * {@code COUNT(*)} 가 아니라 <b>{@code COUNT(activity_level)}</b> 로 센다 — 값이 안 온 행을
 * 표본에 넣으면 평균이 조용히 낮아진다.
 *
 * <p>{@link SensorGraphRepository}·{@link SensorRollupRepository} 와 같은 이유로 JPA 엔티티 대신
 * {@link JdbcTemplate} 을 쓴다({@code ddl-auto=validate} 부팅 위험 회피).
 */
@Repository
@RequiredArgsConstructor
public class VisionActivityRepository {

    private final JdbcTemplate jdbcTemplate;

    /** {@code SUM/COUNT/MIN/MAX} 네 칸을 {@link Aggregate} 로 접는다. 행이 없으면 전부 null 이 온다. */
    private static final RowMapper<Aggregate> AGGREGATE_MAPPER = (rs, rowNum) -> Aggregate.of(
            rs.getBigDecimal("total"),
            rs.getLong("samples"),
            rs.getBigDecimal("lowest"),
            rs.getBigDecimal("highest"));

    /** 위 네 칸에 버킷 시작 시각만 얹는다. */
    private static final RowMapper<BucketAggregate> BUCKET_MAPPER = (rs, rowNum) -> new BucketAggregate(
            rs.getTimestamp("bucket_start").toLocalDateTime(),
            AGGREGATE_MAPPER.mapRow(rs, rowNum));

    /**
     * 구간 전체 집계. 24시간 요약에 쓴다.
     *
     * <p>🚫 <b>{@code measured_at} 조건을 붙이지 마라.</b> {@code vision_result} 에 그런 컬럼이 없다.
     * {@code sensor_reading} 쿼리를 베껴 오는 순간 없는 컬럼을 참조해 깨진다.
     * 파티션 테이블이 아니라 프루닝이 필요하지도 않다.
     *
     * @param from        포함 하한 ({@code detected_at})
     * @param toExclusive 배타 상한
     * @return 구간에 표본이 없으면 {@link Aggregate#EMPTY} — 그때 {@code average()} 는
     *         <b>0 이 아니라 {@code null}</b> 이다. 0 을 주면 화면이
     *         "측정했는데 활동량이 0 이었다" 로 읽는다.
     */
    public Aggregate aggregate(Long tankId, LocalDateTime from, LocalDateTime toExclusive) {
        return jdbcTemplate.queryForObject("""
                SELECT SUM(v.activity_level)   AS total,
                       COUNT(v.activity_level) AS samples,
                       MIN(v.activity_level)   AS lowest,
                       MAX(v.activity_level)   AS highest
                  FROM vision_result v
                 WHERE v.tank_id     = ?
                   AND v.detected_at >= ?
                   AND v.detected_at <  ?
                """, AGGREGATE_MAPPER, tankId, from, toExclusive);
    }

    /**
     * 1시간 버킷 목록. 본문 그래프에 쓴다. 칸마다 쿼리를 날리면 N+1 이라 한 번에 받아 온다.
     *
     * <p><b>절삭식이 {@link SensorRollupRepository#upsertHourlyBuckets} 와 같아야 한다</b> —
     * {@code DATE_FORMAT(.., '%Y-%m-%d %H:00:00')}. 두 곳이 갈라지면 활동량 축만 다른 지표와
     * 어긋난다. 이 함수는 컬럼 값을 그대로 포맷할 뿐이라 세션 타임존을 타지 않는다
     * ({@code UNIX_TIMESTAMP}/{@code FROM_UNIXTIME} 과 다른 점이다).
     *
     * <p><b>빈 버킷은 행 자체가 없다.</b> 0 으로 채우면 "활동량이 0 이었다" 로 읽히는데,
     * 실제로는 그 시간에 Jetson 이 아무것도 안 보낸 것이다. 격자를 채우는 일은
     * 어느 칸이 비었는지 아는 서비스 계층의 몫이다.
     *
     * <p>{@code HAVING} 이 붙어 있는 이유 — {@code activity_level} 이 전부 NULL 인 시간대는
     * 그룹은 만들어지지만 표본이 0 이다. 그대로 두면 {@link Aggregate#EMPTY} 를 담은 껍데기 행이
     * 나가 "데이터가 있는 칸" 으로 오해된다. 표본이 없으면 없는 칸이다.
     *
     * @return {@code bucket_start} 오름차순. 데이터가 없으면 빈 리스트({@code null} 아님)
     */
    public List<BucketAggregate> listHourBuckets(Long tankId, LocalDateTime from, LocalDateTime toExclusive) {
        return jdbcTemplate.query("""
                SELECT CAST(DATE_FORMAT(v.detected_at, '%Y-%m-%d %H:00:00') AS DATETIME) AS bucket_start,
                       SUM(v.activity_level)   AS total,
                       COUNT(v.activity_level) AS samples,
                       MIN(v.activity_level)   AS lowest,
                       MAX(v.activity_level)   AS highest
                  FROM vision_result v
                 WHERE v.tank_id     = ?
                   AND v.detected_at >= ?
                   AND v.detected_at <  ?
                 GROUP BY bucket_start
                HAVING samples > 0
                 ORDER BY bucket_start
                """, BUCKET_MAPPER, tankId, from, toExclusive);
    }

    // =====================================================================
    // 24시간 원본 특징 추출 (S15P11E205-274)
    //
    // {@link SensorGraphRepository} 쪽과 짝을 이룬다. 규칙 차이는 클래스 javadoc 그대로다 —
    // 시간축이 detected_at 이고 measured_at 프루닝이 없다.
    //
    // 🔴 activity_level 이 NULL 인 행을 특징 계산에서 뺀다. 값이 안 온 행을 표본에 넣으면
    //    평균·표준편차가 조용히 낮아지고, 무엇보다 "최저 활동량이 0 이었다" 가 된다.
    //    반대로 결측 구간을 볼 때는 그 행도 세야 한다(findLastDetectedAt 와 같은 판단) —
    //    그건 "기기가 살아 있었나" 라는 다른 질문이다.
    // =====================================================================

    /**
     * 표본 사이 간격을 체류 시간으로 인정하는 상한(초).
     * Jetson 도 5초 주기라 {@code SensorGraphRepository.GAP_CAP_SECONDS} 와 같은 값이다.
     *
     * <p>두 상수를 공유하지 않는 것은 의도다 — 두 소스의 발행 주기는 서로 다른 팀이 정하고,
     * 한쪽이 바뀌었다는 이유로 다른 쪽 계산이 함께 흔들리면 원인을 찾을 수 없다.
     */
    private static final int GAP_CAP_SECONDS = 60;

    private static final RowMapper<RawProfile> PROFILE_MAPPER = (rs, rowNum) -> {
        long samples = rs.getLong("samples");
        if (samples <= 0) {
            return RawProfile.EMPTY;
        }
        Long observed = rs.getObject("observed_secs") == null ? null : rs.getLong("observed_secs");
        return new RawProfile(samples, localDateTime(rs.getTimestamp("max_at")),
                localDateTime(rs.getTimestamp("min_at")), rs.getBigDecimal("sd"), observed);
    };

    private static LocalDateTime localDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    /**
     * 활동량 24시간의 특징. 구조와 근거는 {@code SensorGraphRepository.profileRaw} 와 같다.
     *
     * <p>{@code WHERE activity_level IS NOT NULL} 이 붙는 것이 유일한 차이다. 그 조건이
     * 없으면 {@code MIN(activity_level) OVER ()} 가 NULL 을 최솟값으로 잡아
     * <b>{@code min_at} 이 값이 안 온 행의 시각</b>을 가리킨다.
     */
    public RawProfile profile(Long tankId, LocalDateTime from, LocalDateTime toExclusive) {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*)                                AS samples,
                       MIN(CASE WHEN t.v = t.hi THEN t.at END) AS max_at,
                       MIN(CASE WHEN t.v = t.lo THEN t.at END) AS min_at,
                       STDDEV_SAMP(t.v)                        AS sd,
                       SUM(t.gap)                              AS observed_secs
                  FROM (SELECT v.activity_level             AS v,
                               v.detected_at                AS at,
                               MAX(v.activity_level) OVER () AS hi,
                               MIN(v.activity_level) OVER () AS lo,
                               LEAST(TIMESTAMPDIFF(SECOND, v.detected_at,
                                                   LEAD(v.detected_at) OVER w), ?) AS gap
                          FROM vision_result v
                         WHERE v.tank_id        = ?
                           AND v.detected_at   >= ?
                           AND v.detected_at   <  ?
                           AND v.activity_level IS NOT NULL
                        WINDOW w AS (ORDER BY v.detected_at)) t
                """, PROFILE_MAPPER, GAP_CAP_SECONDS, tankId, from, toExclusive);
    }

    /**
     * 15분 버킷 목록. 파생 규칙은 {@code SensorGraphRepository.listRawQuarterBuckets} 와 같다.
     *
     * <p>{@code HAVING samples > 0} 이 붙는 이유는 {@link #listHourBuckets} 와 같다 —
     * {@code activity_level} 이 전부 NULL 인 칸은 그룹만 만들어지고 표본이 0이다.
     */
    public List<BucketAggregate> listQuarterBuckets(Long tankId, LocalDateTime from,
                                                    LocalDateTime toExclusive) {
        return jdbcTemplate.query("""
                SELECT CAST(DATE_FORMAT(v.detected_at, '%Y-%m-%d %H:00:00') AS DATETIME)
                         + INTERVAL (FLOOR(MINUTE(v.detected_at) / 15) * 15) MINUTE AS bucket_start,
                       SUM(v.activity_level)   AS total,
                       COUNT(v.activity_level) AS samples,
                       MIN(v.activity_level)   AS lowest,
                       MAX(v.activity_level)   AS highest
                  FROM vision_result v
                 WHERE v.tank_id     = ?
                   AND v.detected_at >= ?
                   AND v.detected_at <  ?
                 GROUP BY bucket_start
                HAVING samples > 0
                 ORDER BY bucket_start
                """, BUCKET_MAPPER, tankId, from, toExclusive);
    }

    /**
     * <b>행동 판정별 체류 시간</b>. 사용자가 말하는 활동량의 "정상 · 주의 · 위험" 축이다.
     *
     * <h2>🔴 이 값을 {@code activity_level} 로 계산하지 않는다</h2>
     *
     * {@code abnormal_behavior} 를 그대로 그룹핑한다. {@code BehaviorLevel} javadoc 이
     * 못 박은 규칙이다 — <b>판정 주체는 Jetson</b>이고 기준선("이 어항의 평소")이 그 안에 있어
     * 우리는 볼 수 없다. 수치로 다시 계산하면 기준선이 두 개가 되고, Jetson 은 {@code LOW}
     * 라는데 우리 계산은 정상인 상황에서 무엇을 믿을지 정할 방법이 없다.
     *
     * <p>그래서 {@code activity_level} 은 <b>추이 그래프</b>가 쓰고, 등급은 이 값이 쓴다.
     * 둘이 어긋나 보이는 것은 버그가 아니다 — 활동량이 평범해도 자세·궤적이 이상하면
     * AI 는 {@code HIGH} 를 낼 수 있다.
     *
     * <p>{@code state} 는 원문 그대로다({@code "LOW"}·{@code "NORMAL"}·{@code "HIGH"},
     * 표기가 어긋난 값도 그대로). 해석은 {@code BehaviorLevel.parse} 한 곳에서만 한다 —
     * 모르는 값을 {@code NORMAL} 로 접으면 <b>"정상입니다" 가 거짓이 된다.</b>
     *
     * <p>🔴 여기서는 {@code activity_level IS NOT NULL} 을 걸지 <b>않는다.</b> 판정은 왔는데
     * 수치가 안 온 행이 있을 수 있고, 그 행의 판정은 유효하다.
     *
     * @return 체류 시간 내림차순. 표본이 없으면 빈 리스트.
     *         {@code state} 가 {@code null} 인 칸이 섞일 수 있다 — 판정이 안 온 시간이다
     */
    public List<StateDwell> behaviorDwell(Long tankId, LocalDateTime from,
                                          LocalDateTime toExclusive) {
        return jdbcTemplate.query("""
                SELECT t.b                     AS state,
                       COALESCE(SUM(t.gap), 0) AS secs
                  FROM (SELECT v.abnormal_behavior AS b,
                               LEAST(TIMESTAMPDIFF(SECOND, v.detected_at,
                                                   LEAD(v.detected_at) OVER w), ?) AS gap
                          FROM vision_result v
                         WHERE v.tank_id     = ?
                           AND v.detected_at >= ?
                           AND v.detected_at <  ?
                        WINDOW w AS (ORDER BY v.detected_at)) t
                 GROUP BY t.b
                 ORDER BY secs DESC
                """,
                (rs, rowNum) -> new StateDwell(rs.getString("state"), rs.getLong("secs")),
                GAP_CAP_SECONDS, tankId, from, toExclusive);
    }

    /**
     * 전 기간 <b>마지막 수신 시각</b>. 조회 창을 무시한다.
     *
     * <p>"비전 데이터가 원래 없다"({@code null})와 "있었는데 지금 조용하다"(값 있음)를
     * 구분하려고 쓴다 — 둘 다 {@code points=[]} 라 이 값 없이는 화면에서 같아 보인다.
     *
     * <p>🔴 <b>창 조건을 붙이지 마라.</b> {@code uq_vision (tank_id, detected_at)} 이 이 조회를
     * 정확히 덮어 옵티마이저가 MIN/MAX 최적화로 테이블을 읽지 않는다. 조건을 더하면 그 최적화가 깨진다.
     *
     * <p>{@code activity_level} 이 NULL 인 행도 센다 — "값이 안 왔다" 와 "아무것도 안 왔다" 는 다르다.
     * 여기서 알고 싶은 것은 기기가 살아 있었는가다.
     *
     * @return 한 건도 없으면 {@code null}
     */
    public LocalDateTime findLastDetectedAt(Long tankId) {
        return jdbcTemplate.queryForObject("""
                SELECT MAX(v.detected_at)
                  FROM vision_result v
                 WHERE v.tank_id = ?
                """, LocalDateTime.class, tankId);
    }

    /**
     * 창보다 과거에 이 어항의 비전 행이 하나라도 있는가. 커서 페이징의 {@code hasMore} 다.
     *
     * <p>🔴 <b>이게 없으면 무한 스와이프가 난다.</b> 커서는 데이터가 아니라 시간 격자를 따라가므로,
     * 데이터가 영영 없는 지표에서도 빈 페이지가 끝없이 나온다.
     *
     * <p>{@code LIMIT 1} 로 첫 행만 확인한다 — 개수는 필요 없다.
     *
     * @param before 이 시각 <b>미만</b>을 본다. 같은 시각은 "과거" 가 아니다
     */
    public boolean existsOlderThan(Long tankId, LocalDateTime before) {
        Integer found = jdbcTemplate.query("""
                SELECT 1
                  FROM vision_result v
                 WHERE v.tank_id = ? AND v.detected_at < ?
                 LIMIT 1
                """, rs -> rs.next() ? 1 : 0, tankId, before);
        return found != null && found == 1;
    }
}
