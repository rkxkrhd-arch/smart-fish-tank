package com.smartfishtank.graph.repository;

import com.smartfishtank.graph.domain.Aggregate;
import com.smartfishtank.graph.domain.BucketAggregate;
import com.smartfishtank.graph.domain.BucketLevel;
import com.smartfishtank.graph.domain.OutsideDwell;
import com.smartfishtank.graph.domain.RawProfile;
import com.smartfishtank.graph.domain.StateDwell;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 그래프 조회용 집계. <b>모든 시간 조건은 {@code received_at}(원본) / {@code bucket_start}(롤업)</b> 이다.
 *
 * <p>{@code measured_at} 을 시간축으로 쓰지 않는 이유는 설계서 §2.1 에 있다 — 요지는
 * Pico 가 한국 시각을 재고 UTC 라벨을 붙여 보내 <b>정확히 +9시간 미래</b>라는 것이다
 * (HW 실측 {@code clockSkewSeconds} 32398~32399). 그걸로 최근 24시간을 조회하면
 * 실제로 잡히는 구간이 33시간 전 ~ 9시간 전이 되어 최근 9시간이 통째로 빈다.
 *
 * <p>{@link com.smartfishtank.graph.repository.SensorRollupRepository} 와 같은 이유로
 * JPA 엔티티 대신 {@link JdbcTemplate} 을 쓴다({@code ddl-auto=validate} 부팅 위험 회피).
 */
@Repository
@RequiredArgsConstructor
public class SensorGraphRepository {

    private final JdbcTemplate jdbcTemplate;

    /** {@code SUM/COUNT/MIN/MAX} 네 칸을 {@link Aggregate} 로 접는다. 행이 없으면 전부 null 이 온다. */
    private static final RowMapper<Aggregate> AGGREGATE_MAPPER = (rs, rowNum) -> Aggregate.of(
            rs.getBigDecimal("total"),
            rs.getLong("samples"),
            rs.getBigDecimal("lowest"),
            rs.getBigDecimal("highest"));

    /** 같은 네 칸에 버킷 시각이 붙은 형태. 목록 조회 전용이다. */
    private static final RowMapper<BucketAggregate> BUCKET_MAPPER = (rs, rowNum) -> new BucketAggregate(
            rs.getTimestamp("bucket_start").toLocalDateTime(),
            AGGREGATE_MAPPER.mapRow(rs, rowNum));

    /** 등급형 버킷 한 줄. 대표값이 최댓값 하나뿐이라 {@link Aggregate} 를 쓰지 않는다. */
    private static final RowMapper<BucketLevel> BUCKET_LEVEL_MAPPER = (rs, rowNum) -> new BucketLevel(
            rs.getTimestamp("bucket_start").toLocalDateTime(),
            rs.getBigDecimal("worst"),
            rs.getLong("samples"));

    /**
     * 원본 {@code sensor_reading} 에서 구간 집계. <b>진행 중인 버킷과 창의 잘린 양 끝</b>에 쓴다.
     *
     * <p>🔴 <b>{@code measured_at} 하한을 반드시 같이 건다.</b> 필터가 아니라 파티션 프루닝 전용이다.
     * {@code sensor_reading} 은 {@code PARTITION BY RANGE COLUMNS(measured_at)} 이라
     * {@code received_at} 조건만으로는 <b>파티션을 하나도 못 쳐낸다</b>(EXPLAIN 실측).
     * 덤으로 인덱스가 {@code ref}→{@code range} 로 좁혀진다.
     *
     * <p>🔴 <b>상한은 걸지 마라.</b> {@code measured_at} 이 미래라 상한을 걸면 전부 걸러진다.
     *
     * <p>🔴 <b>{@code prunedFrom} 에는 여유폭이 있어야 한다</b>(= {@code from} − 1일).
     * 지금은 기기 시계가 미래라 {@code measured_at > received_at} 이지만,
     * HW 가 시계를 고치면 부등호가 뒤집혀 경계 행이 조용히 탈락한다.
     * MQTT QoS 1 재전송 때문에 지연이 분~시간이 될 수 있어 초 단위 여유로는 부족하다.
     *
     * @param from       포함 하한 ({@code received_at})
     * @param toExclusive 배타 상한
     * @param prunedFrom 파티션 프루닝용 {@code measured_at} 하한
     */
    public Aggregate aggregateRaw(Long tankId, String sensorType,
                                  LocalDateTime from, LocalDateTime toExclusive,
                                  LocalDateTime prunedFrom) {
        return jdbcTemplate.queryForObject("""
                SELECT SUM(sr.`value`)   AS total,
                       COUNT(sr.`value`) AS samples,
                       MIN(sr.`value`)   AS lowest,
                       MAX(sr.`value`)   AS highest
                  FROM sensor_reading sr
                 WHERE sr.tank_id     = ?
                   AND sr.sensor_type = ?
                   AND sr.received_at >= ?
                   AND sr.received_at <  ?
                   AND sr.measured_at >= ?
                """, AGGREGATE_MAPPER, tankId, sensorType, from, toExclusive, prunedFrom);
    }

    /**
     * 롤업 {@code sensor_reading_1h} 에서 구간 집계. <b>완전히 닫힌 버킷들</b>에만 쓴다.
     *
     * <p><b>{@code SUM(avg_value × sample_count)} 로 합을 복원하는 것이 핵심이다.</b>
     * {@code AVG(avg_value)} 를 쓰면 표본 수가 다른 버킷이 같은 무게를 갖는다 —
     * 실측에서 가중 24.40 vs 단순 26.50 으로 2.1 벌어졌다.
     *
     * <p>🟠 <b>암모니아의 {@code avg_value} 는 여기서 쓰면 안 된다.</b> 롤업이 지표를 가리지 않고
     * 집계하므로 암모니아에도 등급의 평균(예: SAFE·SAFE·ALARM → 0.6667)이 <b>실제로 저장돼 있다.</b>
     * 물리적 의미가 없는 값이다. 암모니아는 {@link #maxLevelFromRollup} 로 최댓값만 읽어라.
     *
     * <p>롤업 테이블은 파티션되어 있지 않아 프루닝 조건이 필요 없다.
     * PK 가 {@code (tank_id, sensor_type, bucket_start)} 라 이 조건이 그대로 인덱스 range 다.
     *
     * @param fromBucket 포함 하한 (버킷 시작 시각)
     * @param toBucketExclusive 배타 상한
     */
    public Aggregate aggregateRollup(Long tankId, String sensorType,
                                     LocalDateTime fromBucket, LocalDateTime toBucketExclusive) {
        return jdbcTemplate.queryForObject("""
                SELECT SUM(r.avg_value * r.sample_count) AS total,
                       SUM(r.sample_count)               AS samples,
                       MIN(r.min_value)                  AS lowest,
                       MAX(r.max_value)                  AS highest
                  FROM sensor_reading_1h r
                 WHERE r.tank_id      = ?
                   AND r.sensor_type  = ?
                   AND r.bucket_start >= ?
                   AND r.bucket_start <  ?
                """, AGGREGATE_MAPPER, tankId, sensorType, fromBucket, toBucketExclusive);
    }

    /**
     * 롤업에서 구간의 <b>최고 등급</b>만 뽑는다. 암모니아 전용이다.
     *
     * <p>등급은 평균이 성립하지 않는다 — SAFE 와 ALARM 의 평균이 ALERT 라는 것은 물리적 의미가 없다.
     * 사용자가 알고 싶은 것은 "그 구간에 가장 위험했던 단계" 이므로 {@code MAX(max_value)} 다.
     * {@link com.smartfishtank.sensor.entity.AmmoniaLevel} 의 서수가 위험도 오름차순이라
     * 수치 최댓값이 곧 최악 등급이다.
     *
     * @return 구간에 데이터가 없으면 {@code null}
     */
    public BigDecimal maxLevelFromRollup(Long tankId, String sensorType,
                                         LocalDateTime fromBucket, LocalDateTime toBucketExclusive) {
        return jdbcTemplate.queryForObject("""
                SELECT MAX(r.max_value)
                  FROM sensor_reading_1h r
                 WHERE r.tank_id      = ?
                   AND r.sensor_type  = ?
                   AND r.bucket_start >= ?
                   AND r.bucket_start <  ?
                """, BigDecimal.class, tankId, sensorType, fromBucket, toBucketExclusive);
    }

    /** 원본에서 구간의 최고 등급. 진행 중인 버킷·잘린 양 끝에 쓴다. 프루닝 규칙은 {@link #aggregateRaw} 와 같다. */
    public BigDecimal maxLevelFromRaw(Long tankId, String sensorType,
                                      LocalDateTime from, LocalDateTime toExclusive,
                                      LocalDateTime prunedFrom) {
        return jdbcTemplate.queryForObject("""
                SELECT MAX(sr.`value`)
                  FROM sensor_reading sr
                 WHERE sr.tank_id     = ?
                   AND sr.sensor_type = ?
                   AND sr.received_at >= ?
                   AND sr.received_at <  ?
                   AND sr.measured_at >= ?
                """, BigDecimal.class, tankId, sensorType, from, toExclusive, prunedFrom);
    }

    /**
     * 암모니아 <b>정상 이탈 횟수</b> — SAFE 에서 비SAFE 로 <b>올라간 전이</b>의 수.
     *
     * <p><b>🔴 행 수를 세면 안 된다.</b> 5초 주기라 ALERT 가 한 시간 이어지면 720 이 나온다.
     * 화면이 기대하는 "3회" 와 자릿수가 다르다. 사람이 세는 "몇 번 벗어났나" 는
     * <b>상태가 바뀐 횟수</b>이지 표본 수가 아니다.
     *
     * <p>{@code LAG} 윈도우 함수로 직전 값과 비교해 <b>올라가는 순간만</b> 센다.
     * 비SAFE 가 계속 이어지는 동안은 1회다. SAFE 로 내려갔다 다시 오르면 2회다.
     *
     * <p><b>창의 첫 행이 이미 비SAFE 면 1회로 센다</b>({@code prev IS NULL}). 안 세면
     * 24시간 내내 TOXIC 이었던 최악의 경우가 <b>0회</b>로 표시된다 — 가장 위험한 상황이
     * 가장 안전해 보이는 셈이라 반대로 읽힌다.
     *
     * <p>{@link com.smartfishtank.sensor.entity.AmmoniaLevel} 의 서수가 {@code SAFE=0} 이고
     * 나머지는 양수라 {@code value > 0} 이 곧 "정상 이탈" 이다.
     *
     * <p>🟠 <b>이 값만은 롤업으로 계산할 수 없다.</b> 1시간 롤업은 버킷당 max 만 남겨
     * 버킷 안에서 몇 번 오르내렸는지가 소실된다. 그래서 여기만 원본을 24시간 스캔한다.
     * 프루닝 규칙은 {@link #aggregateRaw} 와 같다.
     *
     * @return 이탈 횟수. <b>구간에 표본이 하나도 없으면 {@code null}</b> — 0 이 아니다.
     *         "측정을 못 했다" 와 "측정했는데 한 번도 안 벗어났다" 는 정반대 의미인데,
     *         0 을 주면 센서가 죽었는데도 화면에 "정상 이탈 0회" 가 떠서 안전하다고 읽힌다.
     */
    public Integer countAmmoniaRisingEdges(Long tankId, String sensorType,
                                           LocalDateTime from, LocalDateTime toExclusive,
                                           LocalDateTime prunedFrom) {
        return jdbcTemplate.queryForObject("""
                SELECT CASE WHEN SUM(t.observed) = 0 THEN NULL
                            ELSE SUM(t.rising)
                       END
                  FROM (SELECT 1 AS observed,
                               CASE WHEN sr.`value` > 0
                                     AND (LAG(sr.`value`) OVER w IS NULL
                                          OR LAG(sr.`value`) OVER w <= 0)
                                    THEN 1 ELSE 0
                               END AS rising
                          FROM sensor_reading sr
                         WHERE sr.tank_id     = ?
                           AND sr.sensor_type = ?
                           AND sr.received_at >= ?
                           AND sr.received_at <  ?
                           AND sr.measured_at >= ?
                        WINDOW w AS (ORDER BY sr.received_at)) t
                """, Integer.class, tankId, sensorType, from, toExclusive, prunedFrom);
    }

    // =====================================================================
    // 24시간 원본 특징 추출 (S15P11E205-274)
    //
    // 🔴 여기 있는 조회들은 전부 원본 24시간을 훑는다. 롤업으로 대체할 수 없는 것만 모았다 —
    //    1시간 롤업은 버킷당 avg/min/max/count 넷만 남기므로 "최댓값이 언제였나",
    //    "얼마나 오래 벗어나 있었나", "15분 안에 얼마나 급하게 움직였나" 가 전부 소실된다.
    //    countAmmoniaRisingEdges 가 같은 이유로 이미 원본을 훑고 있고, 이것은 그 선례를
    //    나머지 지표로 넓힌 것이다.
    //
    // 🔴 이것이 "원본을 LLM 에 다 넘긴다" 의 실제 구현이다. 읽는 범위는 24시간 전부(≈17,280행)
    //    이고, 달라지는 것은 <b>세는 주체</b>다. 근거 전문은 RawProfile javadoc 에 있다.
    //
    // 체류 시간은 표본 수 × 주기로 환산하지 않는다. 각 표본에서 다음 표본까지의 실제 간격을
    // 더하고 그 간격에 상한(GAP_CAP_SECONDS)을 씌운다 — 근거는 OutsideDwell javadoc.
    //
    // 프루닝 규칙은 aggregateRaw 와 같다: measured_at 하한 필수, 상한 금지.
    // =====================================================================

    /**
     * 표본 사이 간격을 <b>체류 시간으로 인정하는 상한</b>(초).
     *
     * <p>센서 주기가 5초라 정상 간격은 5~10초다. 그보다 훨씬 크게 잡아 둔 값이라
     * <b>정상 구간의 체류 시간은 손실 없이 더해지고</b>, 수신이 끊긴 구간만 잘린다.
     *
     * <p>🔴 상한이 없으면 <b>2시간 끊긴 뒤 첫 표본이 상한을 넘었다는 이유로 그 2시간이
     * "상한 초과" 로 계산된다.</b> 측정하지 않은 시간에 대해 그렇게 말할 근거는 없다.
     *
     * <p>반대로 너무 작게(예: 6초) 잡으면 Pico 가 흔들릴 때마다 관측 시간이 과소 계산되어
     * 비율의 분모가 줄고, 체류 <b>비율</b>이 실제보다 높게 나온다.
     */
    private static final int GAP_CAP_SECONDS = 60;

    /** {@link RawProfile} 한 줄. 표본이 없으면 {@code samples=0} 이고 나머지가 전부 null 이다. */
    private static final RowMapper<RawProfile> PROFILE_MAPPER = (rs, rowNum) -> {
        long samples = rs.getLong("samples");
        if (samples <= 0) {
            return RawProfile.EMPTY;
        }
        Long observed = rs.getObject("observed_secs") == null ? null : rs.getLong("observed_secs");
        return new RawProfile(samples, localDateTime(rs.getTimestamp("max_at")),
                localDateTime(rs.getTimestamp("min_at")), rs.getBigDecimal("sd"), observed);
    };

    /** {@link OutsideDwell} 한 줄. {@code SUM(CASE ...)} 는 대상이 없으면 0 이 아니라 null 이다. */
    private static final RowMapper<OutsideDwell> DWELL_MAPPER = (rs, rowNum) -> new OutsideDwell(
            rs.getLong("above_secs"), rs.getLong("below_secs"), rs.getLong("observed_secs"));

    private static final RowMapper<StateDwell> STATE_DWELL_MAPPER = (rs, rowNum) -> new StateDwell(
            rs.getString("state"), rs.getLong("secs"));

    /** {@code null} 을 {@code null} 로 지킨다 — {@code Timestamp.toLocalDateTime()} 은 NPE 다. */
    private static LocalDateTime localDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    /**
     * 원본 24시간의 <b>특징</b> 한 줄 — 최고·최저가 발생한 시각, 표준편차, 관측 시간.
     *
     * <h4>한 문장으로 끝내는 이유</h4>
     *
     * {@code MAX(value) OVER ()} 로 창 전체의 최댓값을 <b>같은 스캔에서</b> 각 행에 붙이고,
     * {@code MIN(CASE WHEN v = hi THEN at END)} 로 그 값이 처음 나온 시각을 고른다.
     * {@code ORDER BY value DESC LIMIT 1} 을 두 번 하면 정렬이 두 번 돌고, 무엇보다
     * <b>표준편차·관측 시간을 위해 세 번째 스캔</b>이 필요해진다.
     *
     * <p>가장 이른 시각을 고르는 것은 의도다 — 근거는 {@link RawProfile#maxAt}.
     *
     * <p>🔴 {@code STDDEV_SAMP} 는 표본이 1건이면 {@code null} 이다(분모 n−1 = 0).
     * {@code STDDEV_POP} 으로 바꾸지 마라 — 그쪽은 1건일 때 <b>0</b> 을 주고,
     * 그러면 프롬프트에 "변동폭 0" 이 적혀 모델이 <b>완벽하게 안정적이었다</b>고 쓴다.
     *
     * @return 표본이 없으면 {@link RawProfile#EMPTY}
     */
    public RawProfile profileRaw(Long tankId, String sensorType,
                                 LocalDateTime from, LocalDateTime toExclusive,
                                 LocalDateTime prunedFrom) {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*)                                AS samples,
                       MIN(CASE WHEN t.v = t.hi THEN t.at END) AS max_at,
                       MIN(CASE WHEN t.v = t.lo THEN t.at END) AS min_at,
                       STDDEV_SAMP(t.v)                        AS sd,
                       SUM(t.gap)                              AS observed_secs
                  FROM (SELECT sr.`value`             AS v,
                               sr.received_at         AS at,
                               MAX(sr.`value`) OVER () AS hi,
                               MIN(sr.`value`) OVER () AS lo,
                               LEAST(TIMESTAMPDIFF(SECOND, sr.received_at,
                                                   LEAD(sr.received_at) OVER w), ?) AS gap
                          FROM sensor_reading sr
                         WHERE sr.tank_id     = ?
                           AND sr.sensor_type = ?
                           AND sr.received_at >= ?
                           AND sr.received_at <  ?
                           AND sr.measured_at >= ?
                        WINDOW w AS (ORDER BY sr.received_at)) t
                """, PROFILE_MAPPER,
                GAP_CAP_SECONDS, tankId, sensorType, from, toExclusive, prunedFrom);
    }

    /**
     * 값이 <b>적정 범위 밖에 머문 시간</b>. 근거와 계산 방식은 {@link OutsideDwell} javadoc.
     *
     * <p>🔴 <b>기준이 있을 때만 불러라.</b> 도감 범위가 없는 지표(암모니아·활동량)나 어종이
     * 등록되지 않은 어항에서는 부를 것이 없다. {@code null} 을 임계값으로 넘기면 SQL 이
     * {@code v > NULL} 을 만나 <b>모든 CASE 가 0 이 되고</b>, 그러면 "범위 밖에 있던 시간
     * 0분" 이 프롬프트에 적혀 모델이 <b>기준 안에 있었다고 단정한다.</b> 기준이 없는 것과
     * 기준 안에 있는 것은 정반대 뜻이다.
     *
     * @param normalMin 여유폭을 <b>더하지 않은</b> 도감 하한. 판정용 구간이 아니다
     * @param normalMax 같은 규칙의 상한
     */
    public OutsideDwell dwellOutsideRaw(Long tankId, String sensorType,
                                        LocalDateTime from, LocalDateTime toExclusive,
                                        LocalDateTime prunedFrom,
                                        BigDecimal normalMin, BigDecimal normalMax) {
        return jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN t.v > ? THEN t.gap ELSE 0 END), 0) AS above_secs,
                       COALESCE(SUM(CASE WHEN t.v < ? THEN t.gap ELSE 0 END), 0) AS below_secs,
                       COALESCE(SUM(t.gap), 0)                                   AS observed_secs
                  FROM (SELECT sr.`value` AS v,
                               LEAST(TIMESTAMPDIFF(SECOND, sr.received_at,
                                                   LEAD(sr.received_at) OVER w), ?) AS gap
                          FROM sensor_reading sr
                         WHERE sr.tank_id     = ?
                           AND sr.sensor_type = ?
                           AND sr.received_at >= ?
                           AND sr.received_at <  ?
                           AND sr.measured_at >= ?
                        WINDOW w AS (ORDER BY sr.received_at)) t
                """, DWELL_MAPPER,
                normalMax, normalMin, GAP_CAP_SECONDS, tankId, sensorType,
                from, toExclusive, prunedFrom);
    }

    /**
     * 원본 <b>15분 단위 목록</b>. 24시간이면 최대 96행이다.
     *
     * <h4>왜 1시간 버킷으로는 부족한가</h4>
     *
     * 프롬프트에 실리는 추이는 1시간 24칸인데, 그 해상도에서는 <b>급변이 평균에 묻힌다.</b>
     * 13:40~14:10 에 0.9℃ 오르고 다시 내려온 사건은 13시·14시 평균에서 거의 보이지 않는다.
     * 사용자가 그래프에서 눈으로 잡아내는 것이 정확히 그 모양이라, 요약이 그것을 놓치면
     * "그래프와 다른 말을 한다" 가 된다.
     *
     * <p>이 목록에서 파생하는 것이 셋이다(<b>계산은 자바에서</b> 한다 —
     * {@code GraphProfileFactory}).
     * <pre>
     * 가장 급한 변화   이웃 버킷 평균의 차가 가장 큰 구간
     * 결측 구간        행이 없는 연속된 15분 칸들
     * 야간/주간 평균   KST 시각으로 갈라 표본 수로 가중
     * </pre>
     *
     * <p>🔴 <b>SQL 로 계산하지 않는 이유가 있다.</b> 이 셋은 전부 "이웃 칸과 비교" 라
     * 윈도우 프레임과 KST 보정이 얽힌다. 자바에서 하면 컨테이너 없이 단위 테스트가 되고,
     * 무엇보다 일 경계 절삭 규칙({@code GraphInterval.truncate})을 두 벌로 만들지 않는다 —
     * {@code SensorGraphRepository} 가 "SQL 은 언제나 1시간까지만 자른다" 고 정해 둔 것과
     * 같은 판단이다.
     *
     * <p>절삭식은 1시간 버킷과 같은 모양에서 15분을 더한 것이다. {@code DATE_FORMAT} 은
     * 컬럼 값을 그대로 포맷할 뿐이라 세션 타임존을 타지 않는다.
     */
    public List<BucketAggregate> listRawQuarterBuckets(Long tankId, String sensorType,
                                                       LocalDateTime from, LocalDateTime toExclusive,
                                                       LocalDateTime prunedFrom) {
        return jdbcTemplate.query("""
                SELECT CAST(DATE_FORMAT(sr.received_at, '%Y-%m-%d %H:00:00') AS DATETIME)
                         + INTERVAL (FLOOR(MINUTE(sr.received_at) / 15) * 15) MINUTE AS bucket_start,
                       SUM(sr.`value`)   AS total,
                       COUNT(sr.`value`) AS samples,
                       MIN(sr.`value`)   AS lowest,
                       MAX(sr.`value`)   AS highest
                  FROM sensor_reading sr
                 WHERE sr.tank_id     = ?
                   AND sr.sensor_type = ?
                   AND sr.received_at >= ?
                   AND sr.received_at <  ?
                   AND sr.measured_at >= ?
                 GROUP BY bucket_start
                 ORDER BY bucket_start
                """, BUCKET_MAPPER, tankId, sensorType, from, toExclusive, prunedFrom);
    }

    /**
     * 암모니아 <b>등급별 체류 시간</b>. 근거는 {@link StateDwell} javadoc.
     *
     * <p>{@code state} 는 {@code DECIMAL(10,4)} 서수의 문자열({@code "2.0000"})이다.
     * 등급 이름으로 바꾸는 것은 조립부의 몫이다 — 조회 계층이 표시 문자열을 만들면
     * {@code GraphAiContextFactory.levelLabel} 과 변환표가 두 벌이 된다.
     *
     * @return 서수 오름차순(= 위험도 오름차순). 표본이 없으면 빈 리스트
     */
    public List<StateDwell> ammoniaLevelDwell(Long tankId, String sensorType,
                                              LocalDateTime from, LocalDateTime toExclusive,
                                              LocalDateTime prunedFrom) {
        return jdbcTemplate.query("""
                SELECT CAST(t.v AS CHAR)        AS state,
                       COALESCE(SUM(t.gap), 0)  AS secs
                  FROM (SELECT sr.`value` AS v,
                               LEAST(TIMESTAMPDIFF(SECOND, sr.received_at,
                                                   LEAD(sr.received_at) OVER w), ?) AS gap
                          FROM sensor_reading sr
                         WHERE sr.tank_id     = ?
                           AND sr.sensor_type = ?
                           AND sr.received_at >= ?
                           AND sr.received_at <  ?
                           AND sr.measured_at >= ?
                        WINDOW w AS (ORDER BY sr.received_at)) t
                 GROUP BY t.v
                 ORDER BY t.v
                """, STATE_DWELL_MAPPER,
                GAP_CAP_SECONDS, tankId, sensorType, from, toExclusive, prunedFrom);
    }

    /**
     * 암모니아가 <b>정상을 벗어난 시각들</b>.
     *
     * <h4>🔴 {@link #countAmmoniaRisingEdges} 와 판정식이 글자까지 같아야 한다</h4>
     *
     * 그쪽은 "몇 번" 을 세고 이쪽은 "언제" 를 고른다. 조건이 갈리면
     * <b>프롬프트에 "3회" 와 시각 2개가 나란히 적히고</b>, 모델은 그중 하나를 틀리게 설명한다.
     * 파싱도 500 도 나지 않는다.
     *
     * <p>창의 첫 행이 이미 비SAFE 면 그 시각도 센다({@code LAG ... IS NULL}) — 세지 않으면
     * 24시간 내내 TOXIC 이었던 최악의 경우에 <b>시각이 하나도 안 나온다.</b>
     *
     * @param limit 상한. 프롬프트에 몇 개를 실을지는 조립부가 다시 자르지만, 여기서도
     *              막아 둔다 — 값이 경계에서 떨면 하루에 수십 건이 되고, 그것을 전부
     *              들고 와서 자바에서 버리는 것은 그냥 낭비다
     * @return 오래된 순. 표본이 없거나 이탈이 없으면 빈 리스트
     */
    public List<LocalDateTime> listAmmoniaEscapeTimes(Long tankId, String sensorType,
                                                      LocalDateTime from, LocalDateTime toExclusive,
                                                      LocalDateTime prunedFrom, int limit) {
        return jdbcTemplate.query("""
                SELECT t.at AS escaped_at
                  FROM (SELECT sr.received_at AS at,
                               CASE WHEN sr.`value` > 0
                                     AND (LAG(sr.`value`) OVER w IS NULL
                                          OR LAG(sr.`value`) OVER w <= 0)
                                    THEN 1 ELSE 0
                               END AS rising
                          FROM sensor_reading sr
                         WHERE sr.tank_id     = ?
                           AND sr.sensor_type = ?
                           AND sr.received_at >= ?
                           AND sr.received_at <  ?
                           AND sr.measured_at >= ?
                        WINDOW w AS (ORDER BY sr.received_at)) t
                 WHERE t.rising = 1
                 ORDER BY t.at
                 LIMIT ?
                """,
                (rs, rowNum) -> localDateTime(rs.getTimestamp("escaped_at")),
                tankId, sensorType, from, toExclusive, prunedFrom, limit);
    }

    // =====================================================================
    // 본문 그래프용 목록 조회
    //
    // 요약은 구간 하나를 접으면 끝이지만 본문은 칸이 여럿이다. 칸마다 위의 구간 집계를
    // 부르면 10칸에 10번이라 N+1 이므로, 여기서 1시간 격자로 묶어 한 번에 받아 온다.
    //
    // 🔴 SQL 은 언제나 1시간까지만 자른다. 일 단위는 자바에서 접는다.
    //    일 경계가 KST 자정이라 SQL 로 자르려면 +9시간 보정이 쿼리마다 붙는데,
    //    그 규칙은 GraphInterval.truncate 에 이미 있다. 두 곳에 두면 한쪽만 고쳐져 축이 어긋난다.
    //    Aggregate 가 평균이 아니라 합을 들고 다녀 결합법칙을 만족하므로,
    //    1시간 조각 24개를 접어도 가중평균이 정확히 나온다.
    //
    // 🔴 빈 버킷은 행으로 나오지 않는다. GROUP BY 는 데이터가 있는 버킷만 만들고,
    //    격자를 따로 생성해 구멍을 0 으로 채우면 "수온이 0도로 떨어졌다" 로 보인다.
    // =====================================================================

    /**
     * 원본에서 <b>1시간 단위 목록</b>. 롤업이 아직 못 따라온 최근 구간에 쓴다.
     *
     * <p>버킷 절삭식이 {@link SensorRollupRepository#upsertHourlyBuckets} 와 같아야 한다 —
     * 한쪽이 {@code received_at}, 다른 쪽이 {@code measured_at} 이면 같은 시각의 데이터가
     * 소스에 따라 다른 칸에 들어가 이음매에서 그래프가 튄다.
     *
     * <p>{@code DATE_FORMAT} 결과는 문자열이라 {@code CAST(... AS DATETIME)} 로 되돌린다.
     * 드라이버의 암묵 변환에 기대면 {@code getTimestamp} 가 조용히 실패할 수 있다.
     *
     * <p>프루닝 규칙은 {@link #aggregateRaw} 와 같다 — 하한 필수, <b>상한 금지</b>.
     */
    public List<BucketAggregate> listRawHourBuckets(Long tankId, String sensorType,
                                                    LocalDateTime from, LocalDateTime toExclusive,
                                                    LocalDateTime prunedFrom) {
        return jdbcTemplate.query("""
                SELECT CAST(DATE_FORMAT(sr.received_at, '%Y-%m-%d %H:00:00') AS DATETIME) AS bucket_start,
                       SUM(sr.`value`)   AS total,
                       COUNT(sr.`value`) AS samples,
                       MIN(sr.`value`)   AS lowest,
                       MAX(sr.`value`)   AS highest
                  FROM sensor_reading sr
                 WHERE sr.tank_id     = ?
                   AND sr.sensor_type = ?
                   AND sr.received_at >= ?
                   AND sr.received_at <  ?
                   AND sr.measured_at >= ?
                 GROUP BY bucket_start
                 ORDER BY bucket_start
                """, BUCKET_MAPPER, tankId, sensorType, from, toExclusive, prunedFrom);
    }

    /**
     * 롤업에서 <b>1시간 단위 목록</b>. 이미 닫히고 배치가 반영한 구간에 쓴다.
     *
     * <p>롤업은 애초에 1시간 격자라 {@code GROUP BY} 가 필요 없다 —
     * PK 가 {@code (tank_id, sensor_type, bucket_start)} 라 버킷당 정확히 한 행이다.
     * 그래서 {@code avg_value × sample_count} 로 <b>합을 복원</b>해 그대로 싣는다.
     * {@code avg_value} 를 평균으로 그냥 쓰면 표본 수가 다른 버킷을 하루로 접을 때
     * 가중치가 사라진다(실측 가중 24.40 vs 단순 26.50).
     */
    public List<BucketAggregate> listRollupHourBuckets(Long tankId, String sensorType,
                                                       LocalDateTime fromBucket,
                                                       LocalDateTime toBucketExclusive) {
        return jdbcTemplate.query("""
                SELECT r.bucket_start                  AS bucket_start,
                       r.avg_value * r.sample_count    AS total,
                       r.sample_count                  AS samples,
                       r.min_value                     AS lowest,
                       r.max_value                     AS highest
                  FROM sensor_reading_1h r
                 WHERE r.tank_id      = ?
                   AND r.sensor_type  = ?
                   AND r.bucket_start >= ?
                   AND r.bucket_start <  ?
                 ORDER BY bucket_start
                """, BUCKET_MAPPER, tankId, sensorType, fromBucket, toBucketExclusive);
    }

    /**
     * 원본에서 <b>1시간 단위 최고 등급 목록</b>. 암모니아 전용이다.
     *
     * <p>버킷 대표값이 평균이 아니라 최댓값인 이유는 {@link #maxLevelFromRollup} 와 같다.
     * 최댓값은 결합법칙을 만족하므로 하루로 접을 때도 최댓값끼리 다시 최댓값을 취하면 된다.
     */
    public List<BucketLevel> listRawHourLevels(Long tankId, String sensorType,
                                               LocalDateTime from, LocalDateTime toExclusive,
                                               LocalDateTime prunedFrom) {
        return jdbcTemplate.query("""
                SELECT CAST(DATE_FORMAT(sr.received_at, '%Y-%m-%d %H:00:00') AS DATETIME) AS bucket_start,
                       MAX(sr.`value`)   AS worst,
                       COUNT(sr.`value`) AS samples
                  FROM sensor_reading sr
                 WHERE sr.tank_id     = ?
                   AND sr.sensor_type = ?
                   AND sr.received_at >= ?
                   AND sr.received_at <  ?
                   AND sr.measured_at >= ?
                 GROUP BY bucket_start
                 ORDER BY bucket_start
                """, BUCKET_LEVEL_MAPPER, tankId, sensorType, from, toExclusive, prunedFrom);
    }

    /**
     * 롤업에서 <b>1시간 단위 최고 등급 목록</b>. 암모니아 전용이다.
     *
     * <p>🟠 {@code avg_value} 를 읽지 않는다. 롤업이 지표를 가리지 않고 집계하므로 암모니아에도
     * 등급의 평균(예: SAFE·SAFE·ALARM → 0.6667)이 <b>실제로 저장돼 있지만</b> 물리적 의미가 없다.
     *
     * <p>표본 수는 {@code sample_count} 를 그대로 쓴다. 행 수를 세면 <b>시간 개수</b>가 나와
     * 원본 경로와 자릿수가 어긋난다(5초 주기면 1시간에 720 이 정상이다).
     */
    public List<BucketLevel> listRollupHourLevels(Long tankId, String sensorType,
                                                  LocalDateTime fromBucket,
                                                  LocalDateTime toBucketExclusive) {
        return jdbcTemplate.query("""
                SELECT r.bucket_start  AS bucket_start,
                       r.max_value     AS worst,
                       r.sample_count  AS samples
                  FROM sensor_reading_1h r
                 WHERE r.tank_id      = ?
                   AND r.sensor_type  = ?
                   AND r.bucket_start >= ?
                   AND r.bucket_start <  ?
                 ORDER BY bucket_start
                """, BUCKET_LEVEL_MAPPER, tankId, sensorType, fromBucket, toBucketExclusive);
    }

    /**
     * 그 지표의 <b>마지막 수신 시각</b>. 조회 창을 무시하고 전 기간에서 찾는다.
     *
     * <p>"센서 데이터가 원래 없다"({@code null})와 "있었는데 지금 조용하다"(값 있음)를
     * 구분하려고 쓴다 — 둘 다 {@code points=[]} 라 이 값 없이는 화면에서 같아 보인다.
     * 현재 PH·AMMONIA 는 전자, TEMPERATURE 는 후자다.
     *
     * <p>비용은 사실상 0 이다. 신규 인덱스 {@code (tank_id, sensor_type, received_at)} 가
     * 이 조회를 정확히 덮어 <b>옵티마이저가 MIN/MAX 최적화로 테이블을 읽지 않는다</b>(EXPLAIN 실측).
     * 그래서 창 조건도 프루닝 조건도 붙이지 않는다 — 붙이면 오히려 그 최적화가 깨진다.
     */
    public LocalDateTime findLastReceivedAt(Long tankId, String sensorType) {
        return jdbcTemplate.queryForObject("""
                SELECT MAX(sr.received_at)
                  FROM sensor_reading sr
                 WHERE sr.tank_id = ? AND sr.sensor_type = ?
                """, LocalDateTime.class, tankId, sensorType);
    }

    /**
     * 창보다 과거에 이 지표의 행이 하나라도 있는가. 커서 페이징의 {@code hasMore} 다.
     *
     * <p>🔴 <b>이게 없으면 죽은 센서에서 무한 스와이프가 난다.</b> 커서는 데이터가 아니라
     * 시간 격자를 따라가므로, 데이터가 영영 없는 지표에서도 빈 페이지가 끝없이 나온다.
     * 지금 4개 지표 중 3개가 그 상태라 예외가 아니라 기본 동작이다.
     *
     * <p>{@code LIMIT 1} 로 첫 행만 확인한다 — 개수는 필요 없다.
     */
    public boolean existsOlderThan(Long tankId, String sensorType, LocalDateTime before) {
        Integer found = jdbcTemplate.query("""
                SELECT 1
                  FROM sensor_reading sr
                 WHERE sr.tank_id = ? AND sr.sensor_type = ? AND sr.received_at < ?
                 LIMIT 1
                """, rs -> rs.next() ? 1 : 0, tankId, sensorType, before);
        return found != null && found == 1;
    }
}
