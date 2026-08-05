package com.smartfishtank.graph.repository;

import com.smartfishtank.graph.domain.Aggregate;
import com.smartfishtank.graph.domain.BucketAggregate;
import com.smartfishtank.graph.domain.BucketLevel;
import com.smartfishtank.graph.domain.OutsideDwell;
import com.smartfishtank.graph.domain.RawProfile;
import com.smartfishtank.graph.domain.StateDwell;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 MySQL 에 대고 SQL 을 돌린다. <b>이 클래스만 컨테이너를 쓴다.</b>
 *
 * <h2>왜 이 하나는 컨테이너가 필요한가</h2>
 *
 * <ul>
 *   <li><b>{@code LocalDateTime} 바인딩 경로가 한 번도 실행된 적이 없다.</b> SQL 자체는 손으로
 *       검증했지만 그때는 리터럴을 박아 넣었다. {@code JdbcTemplate} 이 자바 시각을
 *       드라이버에 넘기는 경로는 목으로 대체할 수 없다.</li>
 *   <li><b>빈 구간에서 무엇이 돌아오는지</b>가 이 기능의 핵심인데, 그건 SQL 의 {@code NULL}
 *       처리에 달려 있다. {@code SUM()} 은 {@code null}, {@code COUNT()} 는 0 을 준다 —
 *       목으로는 이 비대칭을 재현해도 의미가 없다.</li>
 *   <li>{@code V20260802_228} 마이그레이션이 Flyway 로 실제 적용된다. 파티션 테이블에
 *       인덱스를 붙이는 DDL 이라 여기서 한 번 돌려 두는 값이 있다.</li>
 * </ul>
 *
 * <p>{@code @SpringBootTest} 가 아니라 {@code @JdbcTest} 슬라이스인 이유 — 메모리가 빠듯하다.
 * 우리 리포지토리는 {@code JdbcTemplate} 하나만 쓰므로 웹·JPA·MQTT 를 띄울 이유가 없다.
 *
 * <p>슬라이스는 트랜잭션을 걸고 끝나면 되돌린다. 픽스처가 다음 테스트로 새지 않는다.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({SensorGraphRepository.class, SensorRollupRepository.class})
class SensorGraphRepositoryTest {

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    private static final Long 어항 = 1L;
    private static final String 수온 = "TEMPERATURE";
    private static final String 암모니아 = "AMMONIA";

    /** 값이 없는 것이 지금의 정상 상태다. pH·암모니아·염도가 실제로 0건이다. */
    private static final LocalDateTime 빈구간_시작 = LocalDateTime.parse("2020-01-01T00:00");
    private static final LocalDateTime 빈구간_끝 = LocalDateTime.parse("2020-01-02T00:00");

    @Autowired
    private SensorGraphRepository graphRepository;

    @Autowired
    private SensorRollupRepository rollupRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private void 원본에넣는다(String sensorType, String value, LocalDateTime receivedAt) {
        // measured_at 은 실제 기기처럼 +9시간 미래로 둔다. 상한을 거는 쿼리가 있으면 여기서 걸린다.
        jdbc.update("""
                INSERT INTO sensor_reading
                       (tank_id, sensor_type, `value`, unit, status, measured_at, received_at)
                VALUES (?, ?, ?, 'C', 'RAW', ?, ?)
                """, 어항, sensorType, new BigDecimal(value), receivedAt.plusHours(9), receivedAt);
    }

    @Nested
    @DisplayName("빈 구간 — 값이 없는 것이 정상 상태다")
    class 빈구간 {

        @Test
        @DisplayName("표본이 없으면 EMPTY 가 나오고 평균이 null 이다 — 0 이 아니다")
        void emptyRangeGivesNullAverage() {
            Aggregate 결과 = graphRepository.aggregateRaw(어항, 수온, 빈구간_시작, 빈구간_끝,
                    빈구간_시작.minusDays(1));

            assertThat(결과.isEmpty()).isTrue();
            assertThat(결과.count()).isZero();
            assertThat(결과.average())
                    .as("0 을 주면 화면에 '수온 0도' 가 뜬다")
                    .isNull();
            assertThat(결과.min()).isNull();
            assertThat(결과.max()).isNull();
        }

        @Test
        @DisplayName("롤업이 비어도 EMPTY 다 — 롤업 테이블은 지금 실제로 0행이다")
        void emptyRollupGivesEmpty() {
            Aggregate 결과 = graphRepository.aggregateRollup(어항, 수온, 빈구간_시작, 빈구간_끝);

            assertThat(결과.isEmpty()).isTrue();
            assertThat(결과.average()).isNull();
        }

        @Test
        @DisplayName("등급 조회는 빈 구간에서 null 이다")
        void emptyRangeGivesNullLevel() {
            assertThat(graphRepository.maxLevelFromRaw(어항, 암모니아, 빈구간_시작, 빈구간_끝,
                    빈구간_시작.minusDays(1))).isNull();
            assertThat(graphRepository.maxLevelFromRollup(어항, 암모니아, 빈구간_시작, 빈구간_끝)).isNull();
        }

        @Test
        @DisplayName("🔴 이탈 횟수는 표본이 없으면 null 이다 — 0 이면 죽은 센서가 안전해 보인다")
        void abnormalCountIsNullWithoutSamples() {
            Integer 결과 = graphRepository.countAmmoniaRisingEdges(어항, 암모니아,
                    빈구간_시작, 빈구간_끝, 빈구간_시작.minusDays(1));

            assertThat(결과)
                    .as("'측정을 못 했다' 와 '측정했는데 안 벗어났다' 는 정반대 의미다")
                    .isNull();
        }

        @Test
        @DisplayName("한 번도 안 들어온 센서의 마지막 수신 시각은 null 이다")
        void lastReceivedAtIsNullWhenNeverSeen() {
            assertThat(graphRepository.findLastReceivedAt(어항, 암모니아)).isNull();
        }

        @Test
        @DisplayName("더 과거에 데이터가 없으면 hasMore 가 false 다 — 죽은 센서의 무한 스와이프를 막는다")
        void noOlderDataStopsPaging() {
            assertThat(graphRepository.existsOlderThan(어항, 암모니아, 빈구간_끝)).isFalse();
        }
    }

    @Nested
    @DisplayName("데이터가 있을 때 — 픽스처로 넣는다")
    class 데이터있음 {

        @Test
        @DisplayName("전 구간 SAFE 면 이탈 횟수가 0 이다 — null 이 아니다")
        void allSafeGivesZeroNotNull() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T01:00");
            원본에넣는다(암모니아, "0", 기준);
            원본에넣는다(암모니아, "0", 기준.plusMinutes(1));

            Integer 결과 = graphRepository.countAmmoniaRisingEdges(어항, 암모니아,
                    기준, 기준.plusHours(1), 기준.minusDays(1));

            assertThat(결과)
                    .as("측정은 했으니 0 이 맞다. null 은 '측정을 못 했다' 는 뜻이다")
                    .isZero();
        }

        @Test
        @DisplayName("상승 전이만 센다 — 행 수로 세면 자릿수가 달라진다")
        void countsRisingEdgesOnly() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T02:00");
            String[] 등급 = {"0", "0", "2", "2", "0", "3", "0"};   // 상승 2회, 비SAFE 행은 3개
            for (int i = 0; i < 등급.length; i++) {
                원본에넣는다(암모니아, 등급[i], 기준.plusMinutes(i));
            }

            Integer 결과 = graphRepository.countAmmoniaRisingEdges(어항, 암모니아,
                    기준, 기준.plusHours(1), 기준.minusDays(1));

            assertThat(결과).isEqualTo(2);
        }

        @Test
        @DisplayName("창 시작부터 이미 비SAFE 면 1회로 센다 — 안 세면 24시간 내내 TOXIC 이 0회가 된다")
        void alreadyAbnormalAtWindowStartCounts() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T03:00");
            원본에넣는다(암모니아, "3", 기준);
            원본에넣는다(암모니아, "3", 기준.plusMinutes(1));

            Integer 결과 = graphRepository.countAmmoniaRisingEdges(어항, 암모니아,
                    기준, 기준.plusHours(1), 기준.minusDays(1));

            assertThat(결과).isEqualTo(1);
        }

        @Test
        @DisplayName("자바 LocalDateTime 이 received_at 조건에 그대로 바인딩된다")
        void localDateTimeBindsToReceivedAt() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T04:00");
            원본에넣는다(수온, "20.0", 기준);
            원본에넣는다(수온, "24.0", 기준.plusMinutes(30));
            원본에넣는다(수온, "99.0", 기준.plusHours(2));      // 창 밖 — 잡히면 안 된다

            Aggregate 결과 = graphRepository.aggregateRaw(어항, 수온,
                    기준, 기준.plusHours(1), 기준.minusDays(1));

            assertThat(결과.count()).isEqualTo(2);
            assertThat(결과.average()).isEqualByComparingTo("22.0000");
            assertThat(결과.min()).isEqualByComparingTo("20.0000");
            assertThat(결과.max()).isEqualByComparingTo("24.0000");
        }

        @Test
        @DisplayName("measured_at 이 +9시간 미래여도 걸러지지 않는다 — 상한을 안 걸었기 때문이다")
        void futureMeasuredAtIsNotFilteredOut() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T05:00");
            원본에넣는다(수온, "25.0", 기준);   // measured_at 은 14:00 이 된다

            Aggregate 결과 = graphRepository.aggregateRaw(어항, 수온,
                    기준, 기준.plusHours(1), 기준.minusDays(1));

            assertThat(결과.count())
                    .as("measured_at 에 상한이 붙으면 여기서 0 이 된다")
                    .isEqualTo(1);
        }

        @Test
        @DisplayName("마지막 수신 시각은 조회 창을 무시하고 전 기간에서 찾는다")
        void lastReceivedAtIgnoresWindow() {
            LocalDateTime 오래된 = LocalDateTime.parse("2026-07-31T07:11:58");
            원본에넣는다(수온, "23.0", 오래된);

            assertThat(graphRepository.findLastReceivedAt(어항, 수온)).isEqualTo(오래된);
            assertThat(graphRepository.existsOlderThan(어항, 수온, 오래된.plusSeconds(1))).isTrue();
        }
    }

    @Nested
    @DisplayName("롤업 적재")
    class 롤업적재 {

        @Test
        @DisplayName("닫힌 버킷만 집계하고 같은 구간을 다시 돌려도 결과가 같다")
        void upsertIsIdempotent() {
            LocalDateTime 버킷 = LocalDateTime.parse("2026-08-02T06:00");
            원본에넣는다(수온, "20.0", 버킷.plusMinutes(10));
            원본에넣는다(수온, "22.0", 버킷.plusMinutes(30));
            원본에넣는다(수온, "24.0", 버킷.plusMinutes(50));

            rollupRepository.upsertHourlyBuckets(버킷, 버킷.plusHours(1), 버킷.minusDays(1));
            rollupRepository.upsertHourlyBuckets(버킷, 버킷.plusHours(1), 버킷.minusDays(1));

            Aggregate 결과 = graphRepository.aggregateRollup(어항, 수온, 버킷, 버킷.plusHours(1));

            assertThat(결과.count()).as("두 번 돌렸다고 6 이 되면 멱등이 아니다").isEqualTo(3);
            assertThat(결과.average()).isEqualByComparingTo("22.0000");
        }

        @Test
        @DisplayName("늦게 들어온 행을 반영하면 그 버킷이 갱신된다")
        void lateRowUpdatesBucket() {
            LocalDateTime 버킷 = LocalDateTime.parse("2026-08-02T07:00");
            원본에넣는다(수온, "20.0", 버킷.plusMinutes(10));
            rollupRepository.upsertHourlyBuckets(버킷, 버킷.plusHours(1), 버킷.minusDays(1));

            원본에넣는다(수온, "30.0", 버킷.plusMinutes(40));
            rollupRepository.upsertHourlyBuckets(버킷, 버킷.plusHours(1), 버킷.minusDays(1));

            Aggregate 결과 = graphRepository.aggregateRollup(어항, 수온, 버킷, 버킷.plusHours(1));

            assertThat(결과.count()).isEqualTo(2);
            assertThat(결과.average()).isEqualByComparingTo("25.0000");
        }

        @Test
        @DisplayName("원본이 비면 재집계할 대상이 없다")
        void oldestIsNullWhenSourceEmpty() {
            assertThat(rollupRepository.findOldestReceivedAt()).isNull();
        }
    }

    /**
     * 본문 그래프({@code /graph/history})가 쓰는 목록 조회. 요약과 달리 <b>칸이 여럿</b>이라
     * 구간 집계로는 만들 수 없고, 칸마다 쿼리를 날리면 N+1 이라 한 번에 받아 온다.
     *
     * <p>여기서 지키는 것은 <b>빈 버킷이 행으로 나오지 않는다</b>는 규칙이다.
     * 구멍을 0 으로 채우면 화면이 "수온이 0도로 떨어졌다" 로 읽는다.
     */
    @Nested
    @DisplayName("버킷 목록 — 본문 그래프용")
    class 버킷목록 {

        @Test
        @DisplayName("원본 목록이 시간별로 갈라지고 빈 시간은 행 자체가 없다 — 0 으로 채우지 않는다")
        void rawBucketsSplitByHourAndSkipGaps() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T10:00");
            원본에넣는다(수온, "20.0", 기준.plusMinutes(10));
            원본에넣는다(수온, "24.0", 기준.plusMinutes(50));
            // 11시는 통째로 비운다
            원본에넣는다(수온, "30.0", 기준.plusHours(2).plusMinutes(5));

            List<BucketAggregate> 결과 = graphRepository.listRawHourBuckets(어항, 수온,
                    기준, 기준.plusHours(3), 기준.minusDays(1));

            assertThat(결과)
                    .as("빈 11시가 행으로 나오면 그래프에 0 이 찍힌다")
                    .hasSize(2);
            assertThat(결과.get(0).bucketStart()).isEqualTo(기준);
            assertThat(결과.get(0).aggregate().count()).isEqualTo(2);
            assertThat(결과.get(0).aggregate().average()).isEqualByComparingTo("22.0000");
            assertThat(결과.get(1).bucketStart()).isEqualTo(기준.plusHours(2));
        }

        @Test
        @DisplayName("원본 목록은 bucket_start 오름차순이다 — 순서가 흔들리면 x축이 뒤집힌다")
        void rawBucketsAreOrderedAscending() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T12:00");
            원본에넣는다(수온, "21.0", 기준.plusHours(2));
            원본에넣는다(수온, "22.0", 기준);
            원본에넣는다(수온, "23.0", 기준.plusHours(1));

            List<BucketAggregate> 결과 = graphRepository.listRawHourBuckets(어항, 수온,
                    기준, 기준.plusHours(3), 기준.minusDays(1));

            assertThat(결과).extracting(BucketAggregate::bucketStart)
                    .containsExactly(기준, 기준.plusHours(1), 기준.plusHours(2));
        }

        @Test
        @DisplayName("원본 목록도 measured_at 이 +9시간 미래인 행을 거르지 않는다")
        void rawBucketsKeepFutureMeasuredAt() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T13:00");
            원본에넣는다(수온, "25.0", 기준.plusMinutes(1));

            assertThat(graphRepository.listRawHourBuckets(어항, 수온,
                    기준, 기준.plusHours(1), 기준.minusDays(1)))
                    .as("measured_at 상한이 붙으면 여기서 빈 목록이 된다")
                    .hasSize(1);
        }

        @Test
        @DisplayName("롤업 목록은 가중합을 복원한다 — avg_value 를 그대로 쓰면 표본 수가 무시된다")
        void rollupBucketsRestoreWeightedSum() {
            LocalDateTime 버킷 = LocalDateTime.parse("2026-08-02T14:00");
            원본에넣는다(수온, "20.0", 버킷.plusMinutes(10));
            원본에넣는다(수온, "22.0", 버킷.plusMinutes(20));
            원본에넣는다(수온, "24.0", 버킷.plusMinutes(30));
            rollupRepository.upsertHourlyBuckets(버킷, 버킷.plusHours(1), 버킷.minusDays(1));

            List<BucketAggregate> 결과 = graphRepository.listRollupHourBuckets(어항, 수온,
                    버킷, 버킷.plusHours(1));

            assertThat(결과).hasSize(1);
            assertThat(결과.get(0).bucketStart()).isEqualTo(버킷);
            assertThat(결과.get(0).aggregate().count()).isEqualTo(3);
            assertThat(결과.get(0).aggregate().average()).isEqualByComparingTo("22.0000");
            assertThat(결과.get(0).aggregate().min()).isEqualByComparingTo("20.0000");
            assertThat(결과.get(0).aggregate().max()).isEqualByComparingTo("24.0000");
        }

        @Test
        @DisplayName("등급 목록은 버킷마다 최댓값이다 — 평균이 아니다")
        void levelBucketsTakeMaxNotAverage() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T15:00");
            원본에넣는다(암모니아, "0", 기준.plusMinutes(10));
            원본에넣는다(암모니아, "2", 기준.plusMinutes(20));   // ALARM
            원본에넣는다(암모니아, "0", 기준.plusMinutes(30));

            List<BucketLevel> 결과 = graphRepository.listRawHourLevels(어항, 암모니아,
                    기준, 기준.plusHours(1), 기준.minusDays(1));

            assertThat(결과).hasSize(1);
            assertThat(결과.get(0).maxValue())
                    .as("SAFE·ALARM·SAFE 의 평균(0.67)은 물리적 의미가 없다")
                    .isEqualByComparingTo("2");
            assertThat(결과.get(0).count()).isEqualTo(3);
        }

        @Test
        @DisplayName("롤업 등급 목록의 표본 수는 sample_count 합이다 — 행 수를 세면 시간 개수가 나온다")
        void rollupLevelBucketsSumSampleCount() {
            LocalDateTime 버킷 = LocalDateTime.parse("2026-08-02T16:00");
            원본에넣는다(암모니아, "0", 버킷.plusMinutes(10));
            원본에넣는다(암모니아, "3", 버킷.plusMinutes(20));   // TOXIC
            rollupRepository.upsertHourlyBuckets(버킷, 버킷.plusHours(1), 버킷.minusDays(1));

            List<BucketLevel> 결과 = graphRepository.listRollupHourLevels(어항, 암모니아,
                    버킷, 버킷.plusHours(1));

            assertThat(결과).hasSize(1);
            assertThat(결과.get(0).maxValue()).isEqualByComparingTo("3");
            assertThat(결과.get(0).count()).isEqualTo(2);
        }

        @Test
        @DisplayName("빈 구간은 빈 목록이다 — null 이 아니다")
        void emptyRangeGivesEmptyList() {
            assertThat(graphRepository.listRawHourBuckets(어항, 수온,
                    빈구간_시작, 빈구간_끝, 빈구간_시작.minusDays(1))).isEmpty();
            assertThat(graphRepository.listRollupHourBuckets(어항, 수온, 빈구간_시작, 빈구간_끝)).isEmpty();
            assertThat(graphRepository.listRawHourLevels(어항, 암모니아,
                    빈구간_시작, 빈구간_끝, 빈구간_시작.minusDays(1))).isEmpty();
            assertThat(graphRepository.listRollupHourLevels(어항, 암모니아, 빈구간_시작, 빈구간_끝)).isEmpty();
        }
    }

    // =====================================================================
    // 24시간 원본 특징 추출 (S15P11E205-274)
    //
    // 🔴 이 절이 <b>이 클래스가 존재하는 이유의 가장 강한 사례</b>다. 여기 있는 쿼리들은
    //    윈도우 함수(LEAD · MAX OVER ()) · WINDOW 절 · INTERVAL 산술을 쓴다. 목으로는
    //    문법이 맞는지조차 확인할 수 없고, 틀리면 런타임에 SQLSyntaxErrorException 이 난다.
    //    그것을 GraphProfileFactory 가 삼켜 특징 줄만 조용히 사라지므로(설계된 동작이다)
    //    프로덕션에서는 <b>아무도 눈치채지 못한다.</b> 그래서 문법 검증이 여기에 있어야 한다.
    // =====================================================================

    @Nested
    @DisplayName("원본 특징 추출")
    class 원본특징 {

        /** 2026-08-03 00:00 UTC. 15분 격자에 정확히 걸리는 값이라 버킷 경계를 눈으로 셀 수 있다. */
        private final LocalDateTime 기준 = LocalDateTime.parse("2026-08-03T00:00");

        @Test
        @DisplayName("표본이 없으면 EMPTY 다 — 없는 특징을 0 으로 만들지 않는다")
        void emptyRangeGivesEmptyProfile() {
            assertThat(graphRepository.profileRaw(어항, 수온, 빈구간_시작, 빈구간_끝,
                    빈구간_시작.minusDays(1)).isEmpty()).isTrue();
        }

        @Test
        @DisplayName("🔴 최고·최저가 처음 관측된 시각을 준다 — 값만으로는 \"언제\" 를 쓸 수 없다")
        void profileGivesExtremeTimes() {
            원본에넣는다(수온, "25.0", 기준);
            원본에넣는다(수온, "26.5", 기준.plusMinutes(5));   // 최고. 이 시각이 나와야 한다
            원본에넣는다(수온, "24.0", 기준.plusMinutes(10));  // 최저
            원본에넣는다(수온, "26.5", 기준.plusMinutes(15));  // 같은 최고값이 다시 — 앞의 것이 이긴다

            RawProfile 결과 = graphRepository.profileRaw(어항, 수온, 기준, 기준.plusHours(1),
                    기준.minusDays(1));

            assertThat(결과.samples()).isEqualTo(4);
            assertThat(결과.maxAt()).isEqualTo(기준.plusMinutes(5));
            assertThat(결과.minAt()).isEqualTo(기준.plusMinutes(10));
            assertThat(결과.stddev()).isNotNull();
        }

        @Test
        @DisplayName("🔴 관측 시간은 표본 수 × 주기가 아니라 간격의 합이고, 긴 공백은 상한에 걸린다")
        void observedSecondsCapsLongGaps() {
            원본에넣는다(수온, "25.0", 기준);
            원본에넣는다(수온, "25.1", 기준.plusSeconds(5));
            // 2시간 공백. 상한(60초)이 없으면 이 구간이 관측 시간에 통째로 들어간다.
            원본에넣는다(수온, "25.2", 기준.plusHours(2));

            RawProfile 결과 = graphRepository.profileRaw(어항, 수온, 기준, 기준.plusHours(3),
                    기준.minusDays(1));

            // 5초 + 60초(상한). 마지막 행은 다음 표본이 없어 간격이 null 이다.
            assertThat(결과.observedSeconds()).isEqualTo(65L);
        }

        @Test
        @DisplayName("표본이 1건이면 표준편차가 null 이다 — STDDEV_POP 의 0 은 \"완벽히 안정적\" 으로 읽힌다")
        void singleSampleHasNoStddev() {
            원본에넣는다(수온, "25.0", 기준);

            assertThat(graphRepository.profileRaw(어항, 수온, 기준, 기준.plusHours(1),
                    기준.minusDays(1)).stddev()).isNull();
        }

        @Test
        @DisplayName("적정 범위 밖 체류를 상한·하한으로 갈라 준다")
        void dwellOutsideSplitsDirections() {
            원본에넣는다(수온, "27.0", 기준);                     // 상한 초과
            원본에넣는다(수온, "27.0", 기준.plusSeconds(10));     // 상한 초과
            원본에넣는다(수온, "23.0", 기준.plusSeconds(20));     // 하한 미달
            원본에넣는다(수온, "25.0", 기준.plusSeconds(30));     // 범위 안

            OutsideDwell 결과 = graphRepository.dwellOutsideRaw(어항, 수온, 기준, 기준.plusHours(1),
                    기준.minusDays(1), new BigDecimal("24.00"), new BigDecimal("26.00"));

            assertThat(결과.aboveSeconds()).isEqualTo(20L);   // 10 + 10
            assertThat(결과.belowSeconds()).isEqualTo(10L);
            assertThat(결과.observedSeconds()).isEqualTo(30L);
        }

        @Test
        @DisplayName("빈 구간에서도 0 이 나온다 — SUM(CASE) 의 null 을 그대로 흘리면 비율의 분모가 깨진다")
        void dwellOutsideOnEmptyRangeIsZero() {
            OutsideDwell 결과 = graphRepository.dwellOutsideRaw(어항, 수온, 빈구간_시작, 빈구간_끝,
                    빈구간_시작.minusDays(1), new BigDecimal("24.00"), new BigDecimal("26.00"));

            assertThat(결과.observedSeconds()).isZero();
            assertThat(결과.measurable()).isFalse();
        }

        @Test
        @DisplayName("15분 격자로 접는다 — 1시간 평균에는 급변이 묻힌다")
        void quarterBucketsFloorToFifteenMinutes() {
            원본에넣는다(수온, "25.0", 기준.plusMinutes(1));
            원본에넣는다(수온, "25.2", 기준.plusMinutes(14));    // 같은 칸
            원본에넣는다(수온, "26.0", 기준.plusMinutes(16));    // 다음 칸
            원본에넣는다(수온, "26.0", 기준.plusMinutes(46));    // :45 칸

            List<BucketAggregate> 칸 = graphRepository.listRawQuarterBuckets(어항, 수온,
                    기준, 기준.plusHours(1), 기준.minusDays(1));

            assertThat(칸).hasSize(3);
            assertThat(칸.get(0).bucketStart()).isEqualTo(기준);
            assertThat(칸.get(0).aggregate().count()).isEqualTo(2);
            assertThat(칸.get(1).bucketStart()).isEqualTo(기준.plusMinutes(15));
            assertThat(칸.get(2).bucketStart()).isEqualTo(기준.plusMinutes(45));
        }

        @Test
        @DisplayName("암모니아 등급별 체류 시간을 서수 오름차순으로 준다")
        void ammoniaLevelDwellGroupsByOrdinal() {
            원본에넣는다(암모니아, "0", 기준);
            원본에넣는다(암모니아, "0", 기준.plusSeconds(10));
            원본에넣는다(암모니아, "2", 기준.plusSeconds(20));
            원본에넣는다(암모니아, "0", 기준.plusSeconds(30));

            List<StateDwell> 체류 = graphRepository.ammoniaLevelDwell(어항, 암모니아,
                    기준, 기준.plusHours(1), 기준.minusDays(1));

            assertThat(체류).hasSize(2);
            assertThat(체류.get(0).levelOrdinal()).isZero();
            assertThat(체류.get(0).seconds()).isEqualTo(20L);   // 0→10 과 20→30 두 간격
            assertThat(체류.get(1).levelOrdinal()).isEqualTo(2);
            assertThat(체류.get(1).seconds()).isEqualTo(10L);
        }

        @Test
        @DisplayName("🔴 이탈 시각의 개수가 countAmmoniaRisingEdges 와 같다 — 두 쿼리의 판정식이 갈리면 안 된다")
        void escapeTimesAgreeWithRisingEdgeCount() {
            원본에넣는다(암모니아, "0", 기준);
            원본에넣는다(암모니아, "2", 기준.plusSeconds(10));   // 이탈 1
            원본에넣는다(암모니아, "3", 기준.plusSeconds(20));   // 이어짐 — 세지 않는다
            원본에넣는다(암모니아, "0", 기준.plusSeconds(30));
            원본에넣는다(암모니아, "1", 기준.plusSeconds(40));   // 이탈 2

            Integer 횟수 = graphRepository.countAmmoniaRisingEdges(어항, 암모니아,
                    기준, 기준.plusHours(1), 기준.minusDays(1));
            List<LocalDateTime> 시각 = graphRepository.listAmmoniaEscapeTimes(어항, 암모니아,
                    기준, 기준.plusHours(1), 기준.minusDays(1), 5);

            assertThat(횟수).isEqualTo(2);
            assertThat(시각).containsExactly(기준.plusSeconds(10), 기준.plusSeconds(40));
        }

        @Test
        @DisplayName("이탈 시각에 상한을 씌운다 — 경계에서 떨면 하루에 수십 건이 된다")
        void escapeTimesRespectLimit() {
            for (int i = 0; i < 6; i++) {
                원본에넣는다(암모니아, "0", 기준.plusSeconds(i * 20L));
                원본에넣는다(암모니아, "2", 기준.plusSeconds(i * 20L + 10));
            }

            assertThat(graphRepository.listAmmoniaEscapeTimes(어항, 암모니아,
                    기준, 기준.plusHours(1), 기준.minusDays(1), 3)).hasSize(3);
        }
    }

    @Test
    @DisplayName("V20260802_228 마이그레이션이 적용돼 received_at 인덱스가 존재한다")
    void receivedAtIndexExists() {
        Integer 개수 = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE()
                   AND TABLE_NAME = 'sensor_reading'
                   AND INDEX_NAME = 'idx_reading_received'
                """, Integer.class);

        assertThat(개수).as("인덱스가 없으면 received_at 범위 조회가 인덱스를 못 탄다").isEqualTo(3);
    }
}
