package com.smartfishtank.sensor.repository;

import com.smartfishtank.sensor.entity.SensorReading;
import com.smartfishtank.sensor.repository.projection.HistoryBucket;
import com.smartfishtank.sensor.repository.projection.LatestReading;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * {@code sensor_reading} 저장·조회.
 *
 * <p><b>구현 클래스를 만들지 않는다.</b> Spring Data JPA 가 부팅 시 이 인터페이스를 스캔해
 * 프록시 구현체를 만들어 빈으로 등록한다. 그래서 인터페이스 하나가 곧 리포지토리다.
 *
 * <p>지금은 <b>저장만</b> 필요하다. 조회 메서드는 그래프 API 작업에서 추가한다 —
 * 미리 만들어 두면 쓰이지 않는 쿼리가 쌓이고, 파티션 프루닝을 고려하지 않은 조회가
 * 나중에 성능 문제로 돌아온다.
 */

// ─────────────────────────────────────────────────────────────────────────────
// TODO 1. 이 인터페이스가 JpaRepository 를 상속하게 하라.
//
//   제네릭 두 자리가 무엇인지 정확히 알고 쓸 것:
//     첫째 — 다룰 엔티티 타입
//     둘째 — 그 엔티티의 @Id 필드 타입    ← 엔티티가 아니다. 헷갈리기 쉽다
//
//   SensorReading 의 @Id 는 무슨 타입이었나? (원시 타입이 아니었던 이유도 같이 떠올려 보라)
//
//   import 는 org.springframework.data.jpa.repository.JpaRepository
//
// ⚠️ 상속하는 순간 Spring Data 가 부팅 시 엔티티 메타모델을 검증한다.
//    @Id 가 없거나 제네릭 두 번째가 실제 @Id 타입과 다르면 여기서 부팅이 막힌다.
//    이게 부팅 체크포인트 ① 의 관문이다.
//
// ⚠️ 메서드를 하나도 안 만들어도 saveAll·findById·findAll 등은 이미 다 들어 있다.
//    직접 선언하지 말 것 — 이미 있는 걸 또 쓰면 재정의가 되고, 시그니처가 조금이라도
//    다르면 Spring Data 가 그걸 "쿼리 메서드 이름"으로 해석하려다 실패한다.
//
// 💡 알아둘 대가: SensorReading 은 @GeneratedValue(IDENTITY) 다. 그래서 saveAll(5건)이
//    JDBC 배치 1번이 아니라 INSERT 5번으로 나간다 — DB 가 채번한 id 를 알아내려면
//    Hibernate 가 INSERT 를 하나씩 즉시 실행해야 하기 때문이다.
//    5초에 5행이라 문제없지만, "왜 배치가 안 되지?" 를 나중에 겪지 않도록 알아두라.
// ─────────────────────────────────────────────────────────────────────────────
public interface SensorReadingRepository extends JpaRepository<SensorReading, Long> {

    // ═════════════════════════════════════════════════════════════════════════
    // 🔴 아래 네이티브 쿼리를 고칠 때 반드시 지킬 것 두 가지
    //
    // ① NOW() · CURDATE() · INTERVAL 을 쓰지 마라. 시각 기준은 Java 에서 계산해 바인딩한다.
    //
    //    application.yml 의 JDBC URL 이 serverTimezone=Asia/Seoul 이라 드라이버가
    //    LocalDateTime 을 인스턴트로 보고 변환한다. 실측 — 코드가 UTC 10:54:50 으로
    //    계산한 값이 DB 에는 19:54:50 으로 저장된다(+9시간).
    //    JPA 로 읽으면 되돌아와 왕복은 일치하지만, MySQL 서버의 NOW() 는 UTC 라
    //    저장값(KST)과 9시간 어긋난다. 바인딩 파라미터는 저장과 같은 경로를 타므로 안전하다.
    //
    // ② UNIX_TIMESTAMP / FROM_UNIXTIME 을 쓰지 마라. 둘 다 세션 타임존을 사용해서
    //    위 ① 문제와 얽혀 9시간 어긋난다. HOUR()·MINUTE()·SECOND() 는 컬럼 값을
    //    그대로 읽으므로 타임존과 완전히 무관하다.
    // ═════════════════════════════════════════════════════════════════════════

    /**
     * 센서별 최신 1건씩. <b>"최신 시각의 행 전부" 가 아니다.</b>
     *
     * <p>지금 PH·AMMONIA 센서가 고장나 행 자체가 없다. 전역 MAX 로 잡으면 그 시각에 값이
     * 있는 센서만 나오고 고장난 센서는 통째로 빠진다. 센서별로 각각 MAX 를 잡아야
     * "pH 는 3시간 전 값" 을 표현할 수 있다.
     *
     * <h2>🔴 "최신" 은 {@code received_at} 으로 고른다 — {@code measured_at} 이 아니다</h2>
     *
     * {@code measured_at} 은 <b>기기가 적어 보낸 시각</b>이라 기기 시계가 틀리면 같이 틀린다.
     * 실제로 이 어항은 +9시간 미래로 찍힌 행이 41만 건 쌓여 있고, {@code MAX(measured_at)} 은
     * <b>그중 하나를 영원히 최신으로 뽑는다.</b> 그 뒤에 들어온 정상 행 수천 건이 전부 진다.
     *
     * <p>증상이 고약하다 — 뽑힌 행의 신선도는 {@code received_at} 으로 재므로
     * ({@code SensorQueryService.toItem}) <b>"제일 최신인데 8시간 전 값"</b> 이라는 모순된
     * 결과가 나오고, {@code stale=true} 가 되어 화면이 값을 통째로 버린다. 염도는 MQTT 에
     * 없어 이 API 가 유일한 경로라 <b>홈 화면에서 염도만 계속 "—" 로 보였다.</b>
     * 한 건을 지워도 다음 행이 올라올 뿐이라 데이터를 지워서는 해결되지 않는다.
     *
     * <p>{@code received_at} 은 <b>우리 서버가 찍는 값</b>이라 기기 시계와 무관하게 단조
     * 증가한다. 고르는 기준과 재는 기준이 같아야 이 모순이 생기지 않는다.
     *
     * <p>정밀도도 이쪽이 낫다 — {@code measured_at} 은 기기가 초 단위로 보내 같은 초의 행이
     * 여러 건 나올 수 있지만 {@code received_at} 은 {@code DATETIME(3)} 에 밀리초까지 찍힌다.
     *
     * <p>{@code measured_at >= :prunedFrom} 은 <b>파티션 프루닝 전용</b>이다. 빼지 마라 —
     * sensor_reading 은 measured_at 으로 RANGE 파티션돼 있고, 이 조건이 없으면
     * 전 파티션을 스캔한다. 서브쿼리와 바깥 쿼리 <b>양쪽 모두</b>에 있어야 둘 다 프루닝된다.
     * 고르는 기준을 옮긴 뒤에도 <b>이 조건은 measured_at 이어야 한다</b> — received_at 으로
     * 바꾸면 파티션 프루닝이 통째로 죽는다.
     *
     * <p>상한을 두지 않는 이유 — 기기 시계가 +9시간 미래라 {@code measured_at <= now} 를 걸면
     * <b>모든 데이터가 걸러진다.</b> 실측으로 확인된 함정이다.
     */
    @Query(value = """
            SELECT sr.sensor_type AS sensorType,
                   sr.`value`     AS value,
                   sr.unit        AS unit,
                   sr.status      AS status,
                   sr.measured_at AS measuredAt,
                   sr.received_at AS receivedAt
              FROM sensor_reading sr
              JOIN (SELECT sensor_type, MAX(received_at) AS m
                      FROM sensor_reading
                     WHERE tank_id = :tankId
                       AND measured_at >= :prunedFrom
                     GROUP BY sensor_type) latest
                ON sr.sensor_type = latest.sensor_type
               AND sr.received_at = latest.m
             WHERE sr.tank_id = :tankId
               AND sr.measured_at >= :prunedFrom
            """, nativeQuery = true)
    List<LatestReading> findLatestPerSensor(@Param("tankId") Long tankId,
                                            @Param("prunedFrom") LocalDateTime prunedFrom);

    /**
     * 기간 내 원본을 {@code bucketSeconds} 단위로 즉석 집계한다.
     *
     * <p><b>버킷 경계 계산</b> — "자정으로부터 몇 초인가" 를 구해 그 나머지만큼 빼는 방식이다.
     * <pre>
     *   HOUR(t)*3600 + MINUTE(t)*60 + SECOND(t)   ← 자정 기준 경과 초 (타임존 무관)
     *   MOD(그것, :bucketSeconds)                  ← 버킷 안에서의 위치
     *   measured_at 에서 그만큼 빼면 버킷 시작
     * </pre>
     * MICROSECOND 를 먼저 빼는 이유는 컬럼이 {@code DATETIME(3)} 이라 밀리초가 남으면
     * 같은 버킷의 행들이 서로 다른 값으로 갈라지기 때문이다.
     *
     * <p>⚠️ {@code bucketSeconds} 는 86400 의 약수여야 한다. 아니면 자정마다 버킷이 어긋난다.
     * {@link com.smartfishtank.sensor.dto.Period} 의 값은 전부 약수다(30·300·3600·21600·86400).
     *
     * <p>빈 버킷은 결과에 없다. GROUP BY 는 존재하는 행만 묶는다 —
     * Pico 가 5~10분씩 끊기므로 구멍은 실제로 자주 생기고, 그걸 0 으로 메우면 안 된다.
     *
     * <p>🔴 <b>별칭을 백틱으로 감싼 이유 — {@code MAXVALUE} 는 MySQL 예약어다.</b>
     * 파티션 DDL 의 {@code VALUES LESS THAN (MAXVALUE)} 에 쓰이는 그 키워드이고,
     * MySQL 식별자는 대소문자를 가리지 않아 {@code maxValue} 가 그대로 충돌한다.
     * 실측 — {@code SELECT 1 AS maxValue} 는 <b>ERROR 1064</b>, 백틱을 씌우면 통과한다.
     * ({@code avgValue}·{@code minValue} 는 예약어가 아니지만 누가 백틱을 지우는 것을 막으려
     * 다섯 개를 똑같이 감쌌다. 하나만 감싸 두면 "불필요한 백틱" 으로 보여 정리 대상이 된다.)
     */
    @Query(value = """
            SELECT DATE_SUB(
                     DATE_SUB(sr.measured_at,
                              INTERVAL MICROSECOND(sr.measured_at) MICROSECOND),
                     INTERVAL MOD(HOUR(sr.measured_at) * 3600
                                + MINUTE(sr.measured_at) * 60
                                + SECOND(sr.measured_at), :bucketSeconds) SECOND
                   )                 AS `bucket`,
                   AVG(sr.`value`)   AS `avgValue`,
                   MIN(sr.`value`)   AS `minValue`,
                   MAX(sr.`value`)   AS `maxValue`,
                   COUNT(*)          AS `sampleCount`
              FROM sensor_reading sr
             WHERE sr.tank_id = :tankId
               AND sr.sensor_type = :sensorType
               AND sr.measured_at >= :from
               AND sr.measured_at <  :to
             GROUP BY bucket
             ORDER BY bucket
            """, nativeQuery = true)
    List<HistoryBucket> findHistoryBuckets(@Param("tankId") Long tankId,
                                           @Param("sensorType") String sensorType,
                                           @Param("from") LocalDateTime from,
                                           @Param("to") LocalDateTime to,
                                           @Param("bucketSeconds") int bucketSeconds);
}
