package com.smartfishtank.graph.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/**
 * {@code sensor_reading_1h} 적재. 원본 {@code sensor_reading} 을 1시간 버킷으로 묶어 넣는다.
 *
 * <p><b>JPA 엔티티를 만들지 않고 {@link JdbcTemplate} 을 쓴 이유가 있다.</b>
 * <ul>
 *   <li>이 테이블에는 <b>복합 PK</b>({@code tank_id, sensor_type, bucket_start})만 있고 대리키가 없다.
 *       엔티티로 만들면 {@code @IdClass}/{@code @EmbeddedId} 가 필요한데, 우리가 이 테이블에
 *       하는 일은 <b>네이티브 upsert 와 네이티브 집계 조회뿐</b>이라 영속성 컨텍스트가 할 일이 없다.</li>
 *   <li>결정적으로 {@code spring.jpa.hibernate.ddl-auto=validate} 라서 엔티티를 추가하면
 *       <b>부팅 때 스키마 검증을 통과해야 한다.</b> 지금은 메모리 규율(설계서 §1.6) 때문에
 *       {@code bootRun}·{@code test} 를 돌릴 수 없어 <b>그 검증을 확인할 방법이 없다.</b>
 *       매핑이 어긋나면 다음에 앱을 띄우는 사람의 부팅이 막힌다. JdbcTemplate 은
 *       Hibernate 가 볼 대상이 아니라 그 위험이 아예 없다.</li>
 * </ul>
 *
 * <p>JPA 트랜잭션과 섞여도 된다 — {@code JdbcTemplate} 은 {@code DataSourceUtils} 를 거쳐
 * 같은 커넥션·같은 트랜잭션에 참여한다.
 */
@Repository
@RequiredArgsConstructor
public class SensorRollupRepository {

    private final JdbcTemplate jdbcTemplate;

    /**
     * 닫힌 1시간 버킷을 집계해 upsert 한다.
     *
     * <p><b>① 버킷 축은 {@code received_at} 이다.</b> {@code measured_at} 으로 자르면 롤업이
     * 통째로 9시간 밀려 원본과 영원히 어긋난다(설계서 §2.1). 시간 절삭에
     * {@code DATE_FORMAT(.., '%Y-%m-%d %H:00:00')} 을 쓰는데, 이건 컬럼 값을 그대로 포맷할 뿐
     * 세션 타임존을 타지 않는다 — {@code UNIX_TIMESTAMP}/{@code FROM_UNIXTIME} 과 다른 점이다.
     *
     * <p><b>② {@code measured_at} 하한을 반드시 같이 건다.</b> 이 조건은 <b>필터가 아니라
     * 파티션 프루닝 전용</b>이다. {@code sensor_reading} 은 {@code PARTITION BY RANGE
     * COLUMNS(measured_at)} 이라 {@code received_at} 조건만으로는 <b>파티션을 하나도 못 쳐낸다.</b>
     * 덤으로 {@code uq_reading} 인덱스가 {@code ref}→{@code range} 로 좁혀진다(EXPLAIN 실측).
     *
     * <p><b>③ 상한은 걸지 마라.</b> {@code measured_at} 이 미래로 밀려 있어 상한을 걸면 전부 걸러진다.
     *
     * <p><b>④ 하한에 여유폭이 필요하다.</b> {@code prunedFrom} 은 {@code from} 그대로가 아니라
     * 하루쯤 당긴 값이어야 한다. 지금은 기기 시계가 +9시간이라 {@code measured_at > received_at} 이지만,
     * <b>HW 가 시계를 고치면 부등호가 뒤집힌다</b>({@code measured_at = received_at − 전송지연}).
     * 그때 경계 행의 {@code measured_at} 이 {@code from} 밑으로 떨어져 <b>조용히 탈락</b>한다.
     * MQTT QoS 1 재전송으로 지연이 분~시간이 될 수 있어 초 단위 여유로는 부족하다.
     *
     * <p><b>⑤ {@code NOW()}·{@code CURDATE()} 를 쓰지 않는다.</b> 시각 기준은 전부 자바에서
     * 계산해 바인딩한다 — 저장 경로와 같은 경로를 타야 어긋나지 않는다.
     *
     * <p>{@code ON DUPLICATE KEY UPDATE} 라 <b>몇 번을 돌려도 결과가 같다.</b> 같은 버킷을 다시
     * 집계하면 덮어쓴다. 그래서 스케줄 잡이 겹쳐 돌거나 재시작으로 구간이 겹쳐도 안전하다.
     *
     * <p>{@code VALUES()} 는 MySQL 8.0.20 부터 deprecated 지만, {@code INSERT ... SELECT} 형태에서는
     * 행 별칭({@code AS new}) 문법이 제약이 있어 그대로 쓴다. mysql:8.0 에서 동작한다.
     *
     * @param from       포함 하한 ({@code received_at} 기준, 정시로 절삭된 값)
     * @param toExclusive 배타 상한 — <b>현재 진행 중인 시각의 시작</b>을 넣는다.
     *                    이걸 넘기면 아직 안 끝난 버킷을 절반만 집계해 저장하게 된다.
     * @param prunedFrom  파티션 프루닝용 {@code measured_at} 하한 (= {@code from} − 여유폭)
     * @return 영향받은 행 수. MySQL 은 upsert 로 <b>갱신</b>된 행을 2로 세므로 버킷 개수와 다르다.
     */
    public int upsertHourlyBuckets(LocalDateTime from, LocalDateTime toExclusive, LocalDateTime prunedFrom) {
        return jdbcTemplate.update("""
                INSERT INTO sensor_reading_1h
                       (tank_id, sensor_type, bucket_start,
                        avg_value, min_value, max_value, sample_count)
                SELECT sr.tank_id,
                       sr.sensor_type,
                       CAST(DATE_FORMAT(sr.received_at, '%Y-%m-%d %H:00:00') AS DATETIME) AS bucket_start,
                       AVG(sr.`value`),
                       MIN(sr.`value`),
                       MAX(sr.`value`),
                       COUNT(*)
                  FROM sensor_reading sr
                 WHERE sr.received_at >= ?
                   AND sr.received_at <  ?
                   AND sr.measured_at >= ?
                 GROUP BY sr.tank_id, sr.sensor_type, bucket_start
                ON DUPLICATE KEY UPDATE
                       avg_value    = VALUES(avg_value),
                       min_value    = VALUES(min_value),
                       max_value    = VALUES(max_value),
                       sample_count = VALUES(sample_count)
                """, from, toExclusive, prunedFrom);
    }

    /**
     * 원본에서 가장 오래된 {@code received_at}. 기동 시 재집계 구간의 하한을 정하는 데 쓴다.
     *
     * <p>원본이 비어 있으면 {@code null} 이다 — 호출부가 "재집계할 게 없다" 로 다뤄야 한다.
     * 현재 운영·로컬 DB 모두 데이터가 거의 없어 <b>이 경로가 실제로 자주 탄다.</b>
     */
    public LocalDateTime findOldestReceivedAt() {
        return jdbcTemplate.queryForObject(
                "SELECT MIN(received_at) FROM sensor_reading", LocalDateTime.class);
    }
}
