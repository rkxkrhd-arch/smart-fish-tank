package com.smartfishtank.graph.repository;

import com.smartfishtank.graph.domain.Aggregate;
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

    /** 값이 없는 것이 지금의 정상 상태다. pH·암모니아·염분이 실제로 0건이다. */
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
