package com.smartfishtank.graph.repository;

import com.smartfishtank.graph.domain.Aggregate;
import com.smartfishtank.graph.domain.BucketAggregate;
import com.smartfishtank.graph.domain.BucketLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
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
