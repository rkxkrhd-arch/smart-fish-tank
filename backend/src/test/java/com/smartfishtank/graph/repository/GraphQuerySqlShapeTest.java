package com.smartfishtank.graph.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 네이티브 SQL 의 <b>모양</b>을 못박는다. 값이 아니라 조건의 존재·부재를 지킨다.
 *
 * <h2>🔴 왜 이런 테스트가 필요한가</h2>
 *
 * <p>{@code sensor_reading} 은 {@code PARTITION BY RANGE COLUMNS(measured_at)} 인데
 * 그래프의 시간축은 {@code received_at} 이다. 그래서 조건을 <b>둘 다</b> 걸어야 한다 —
 * {@code received_at} 으로 정확히 거르고, {@code measured_at} 하한을 <b>프루닝 전용</b>으로
 * 같이 건다. 하나라도 빠지면 조용히 나빠진다.
 *
 * <ul>
 *   <li>{@code measured_at} 하한이 빠지면 → <b>전 파티션 스캔.</b> 결과는 맞아서 아무도 모른다.
 *       5초 주기라 한 달이면 150만 행이다.</li>
 *   <li>{@code measured_at} <b>상한</b>이 붙으면 → <b>결과가 전부 빈다.</b> Pico 가 한국 시각을 재고
 *       UTC 라벨을 붙여 보내 {@code measured_at} 이 정확히 +9시간 미래이기 때문이다
 *       (HW 실측 {@code clockSkewSeconds} 32398~32399).
 *       "범위 조건이니 상한도 있어야 대칭이지" 라는 생각이 자연스러워서 <b>다음 사람이 무심코 넣기 쉽다.</b>
 *       그 순간 그래프가 통째로 비고, 원인은 SQL 어디에도 안 적혀 있다.</li>
 * </ul>
 *
 * <p>그래서 이 테스트가 존재한다. DB 없이 돌아간다 — 검사 대상이 결과가 아니라 SQL 문자열이다.
 */
class GraphQuerySqlShapeTest {

    private static final Long 어항 = 1L;
    private static final String 수온 = "TEMPERATURE";
    private static final String 암모니아 = "AMMONIA";
    private static final LocalDateTime FROM = LocalDateTime.parse("2026-08-02T00:00");
    private static final LocalDateTime TO = LocalDateTime.parse("2026-08-03T00:00");
    private static final LocalDateTime 프루닝하한 = FROM.minusDays(1);

    private JdbcTemplate jdbcTemplate;
    private SensorGraphRepository graphRepository;
    private SensorRollupRepository rollupRepository;

    @BeforeEach
    void setUp() {
        jdbcTemplate = Mockito.mock(JdbcTemplate.class);
        graphRepository = new SensorGraphRepository(jdbcTemplate);
        rollupRepository = new SensorRollupRepository(jdbcTemplate);
    }

    /** 목에 오간 SQL 을 그대로 모은다. 메서드 시그니처가 제각각이라 verify 대신 이 방식을 쓴다. */
    private List<String> 실행된SQL() {
        return Mockito.mockingDetails(jdbcTemplate).getInvocations().stream()
                .map(invocation -> (String) invocation.getArgument(0))
                .toList();
    }

    /** 공백·줄바꿈이 달라도 비교가 흔들리지 않게 한 줄로 만든다. */
    private static String 한줄로(String sql) {
        return sql.replaceAll("\\s+", " ");
    }

    @Nested
    @DisplayName("원본 sensor_reading 을 시간 범위로 읽는 쿼리")
    class 원본범위조회 {

        @Test
        @DisplayName("measured_at 하한이 반드시 들어간다 — 없으면 전 파티션 스캔이다")
        void hasMeasuredAtLowerBound() {
            graphRepository.aggregateRaw(어항, 수온, FROM, TO, 프루닝하한);
            graphRepository.maxLevelFromRaw(어항, 암모니아, FROM, TO, 프루닝하한);
            graphRepository.countAmmoniaRisingEdges(어항, 암모니아, FROM, TO, 프루닝하한);
            graphRepository.listRawHourBuckets(어항, 수온, FROM, TO, 프루닝하한);
            graphRepository.listRawHourLevels(어항, 암모니아, FROM, TO, 프루닝하한);
            rollupRepository.upsertHourlyBuckets(FROM, TO, 프루닝하한);

            assertThat(실행된SQL())
                    .hasSize(6)
                    .allSatisfy(sql -> assertThat(한줄로(sql))
                            .as("파티션 프루닝용 measured_at 하한이 빠졌다")
                            .contains("measured_at >= ?"));
        }

        @Test
        @DisplayName("🔴 measured_at 상한은 절대 들어가지 않는다 — 붙이면 기기 시계가 미래라 전부 걸러진다")
        void neverHasMeasuredAtUpperBound() {
            graphRepository.aggregateRaw(어항, 수온, FROM, TO, 프루닝하한);
            graphRepository.maxLevelFromRaw(어항, 암모니아, FROM, TO, 프루닝하한);
            graphRepository.countAmmoniaRisingEdges(어항, 암모니아, FROM, TO, 프루닝하한);
            graphRepository.listRawHourBuckets(어항, 수온, FROM, TO, 프루닝하한);
            graphRepository.listRawHourLevels(어항, 암모니아, FROM, TO, 프루닝하한);
            rollupRepository.upsertHourlyBuckets(FROM, TO, 프루닝하한);
            graphRepository.findLastReceivedAt(어항, 수온);
            graphRepository.existsOlderThan(어항, 수온, FROM);

            assertThat(실행된SQL()).allSatisfy(sql -> {
                String 한줄 = 한줄로(sql);
                assertThat(한줄)
                        .as("measured_at 에 상한을 걸면 Pico 데이터가 전부 사라진다")
                        .doesNotContain("measured_at <")
                        .doesNotContain("measured_at <=")
                        .doesNotContain("measured_at BETWEEN");
            });
        }

        @Test
        @DisplayName("정확한 필터는 received_at 이 맡는다 — 하한 포함·상한 배타")
        void filtersOnReceivedAt() {
            graphRepository.aggregateRaw(어항, 수온, FROM, TO, 프루닝하한);

            assertThat(한줄로(실행된SQL().get(0)))
                    .contains("received_at >= ?")
                    .contains("received_at < ?");
        }
    }

    @Nested
    @DisplayName("롤업 sensor_reading_1h 를 읽는 쿼리")
    class 롤업조회 {

        @Test
        @DisplayName("bucket_start 로만 자른다 — 롤업은 파티션 테이블이 아니라 프루닝 조건이 필요 없다")
        void usesBucketStartOnly() {
            graphRepository.aggregateRollup(어항, 수온, FROM, TO);
            graphRepository.maxLevelFromRollup(어항, 암모니아, FROM, TO);
            graphRepository.listRollupHourBuckets(어항, 수온, FROM, TO);
            graphRepository.listRollupHourLevels(어항, 암모니아, FROM, TO);

            assertThat(실행된SQL()).allSatisfy(sql -> {
                String 한줄 = 한줄로(sql);
                assertThat(한줄).contains("bucket_start >= ?").contains("bucket_start < ?");
                assertThat(한줄).doesNotContain("measured_at");
            });
        }

        @Test
        @DisplayName("평균은 avg_value 가 아니라 avg_value × sample_count 로 복원한다 — 가중평균이어야 한다")
        void restoresWeightedSum() {
            graphRepository.aggregateRollup(어항, 수온, FROM, TO);
            graphRepository.listRollupHourBuckets(어항, 수온, FROM, TO);

            assertThat(실행된SQL()).allSatisfy(sql -> assertThat(한줄로(sql))
                    .as("AVG(avg_value) 를 쓰면 표본이 적은 버킷이 같은 무게를 갖는다")
                    .contains("r.avg_value * r.sample_count")
                    .doesNotContain("AVG(r.avg_value)"));
        }

        @Test
        @DisplayName("암모니아 등급은 MAX 로만 읽는다 — 롤업에 저장된 등급 평균은 의미가 없다")
        void ammoniaReadsMaxOnly() {
            graphRepository.maxLevelFromRollup(어항, 암모니아, FROM, TO);
            graphRepository.listRollupHourLevels(어항, 암모니아, FROM, TO);

            // 같은 upsert 로 집계되므로 암모니아에도 avg_value(예: 0.6667)가 실제로 들어 있다.
            // SAFE 와 ALARM 의 평균이 ALERT 라는 것은 물리적 의미가 없으므로 읽지 않는다.
            assertThat(한줄로(실행된SQL().get(0))).contains("MAX(r.max_value)");
            assertThat(실행된SQL()).allSatisfy(sql -> assertThat(한줄로(sql))
                    .as("등급에 평균이 섞이면 물리적 의미가 없는 값이 화면에 뜬다")
                    .doesNotContain("avg_value"));
        }
    }

    /**
     * 본문 그래프용 목록 쿼리. 요약과 규칙이 같되 <b>정렬과 그룹핑</b>이 하나 더 걸린다.
     *
     * <p>일 단위 버킷은 여기서 만들지 않는다 — SQL 은 언제나 1시간 격자까지만 자르고,
     * 하루로 접는 것은 {@code GraphInterval.truncate} 를 쓰는 자바 쪽 몫이다.
     * 일 경계가 <b>KST 자정</b>이라 SQL 로 자르면 {@code +9시간} 보정이 쿼리마다 복제되고,
     * 그 규칙이 두 곳에 생기는 순간 한쪽만 고쳐져 축이 어긋난다.
     */
    @Nested
    @DisplayName("본문 그래프 목록 쿼리")
    class 목록조회 {

        @Test
        @DisplayName("버킷은 received_at 으로 자른다 — 롤업 적재와 같은 식이어야 축이 어긋나지 않는다")
        void bucketsOnReceivedAtLikeRollup() {
            graphRepository.listRawHourBuckets(어항, 수온, FROM, TO, 프루닝하한);
            graphRepository.listRawHourLevels(어항, 암모니아, FROM, TO, 프루닝하한);

            assertThat(실행된SQL()).allSatisfy(sql -> assertThat(한줄로(sql))
                    .contains("DATE_FORMAT(sr.received_at, '%Y-%m-%d %H:00:00')"));
        }

        @Test
        @DisplayName("🔴 SQL 에서 일 단위로 자르지 않는다 — KST 보정이 두 곳에 생기면 반드시 갈라진다")
        void neverTruncatesToDayInSql() {
            graphRepository.listRawHourBuckets(어항, 수온, FROM, TO, 프루닝하한);
            graphRepository.listRawHourLevels(어항, 암모니아, FROM, TO, 프루닝하한);
            graphRepository.listRollupHourBuckets(어항, 수온, FROM, TO);
            graphRepository.listRollupHourLevels(어항, 암모니아, FROM, TO);

            assertThat(실행된SQL()).allSatisfy(sql -> {
                String 대문자 = 한줄로(sql).toUpperCase();
                assertThat(대문자)
                        .as("일 경계는 GraphInterval.truncate 한 곳에서만 정한다")
                        .doesNotContain("INTERVAL 9 HOUR")
                        .doesNotContain("%Y-%M-%D'")
                        .doesNotContain("CONVERT_TZ");
            });
        }

        @Test
        @DisplayName("정렬을 SQL 이 보장한다 — 순서가 흔들리면 x축이 뒤집힌다")
        void ordersByBucketStart() {
            graphRepository.listRawHourBuckets(어항, 수온, FROM, TO, 프루닝하한);
            graphRepository.listRawHourLevels(어항, 암모니아, FROM, TO, 프루닝하한);
            graphRepository.listRollupHourBuckets(어항, 수온, FROM, TO);
            graphRepository.listRollupHourLevels(어항, 암모니아, FROM, TO);

            assertThat(실행된SQL()).allSatisfy(sql -> assertThat(한줄로(sql).toUpperCase())
                    .contains("ORDER BY BUCKET_START"));
        }

        @Test
        @DisplayName("빈 버킷을 만들어내지 않는다 — 격자를 SQL 에서 생성하면 구멍이 0 으로 찍힌다")
        void neverGeneratesEmptyBuckets() {
            graphRepository.listRawHourBuckets(어항, 수온, FROM, TO, 프루닝하한);
            graphRepository.listRollupHourBuckets(어항, 수온, FROM, TO);

            assertThat(실행된SQL()).allSatisfy(sql -> {
                String 대문자 = 한줄로(sql).toUpperCase();
                // 재귀 CTE 나 숫자 테이블로 시간 격자를 만들면 데이터 없는 칸이 0 으로 채워진다.
                // 구멍은 구멍으로 두고 클라이언트가 선을 끊어 그린다.
                assertThat(대문자).doesNotContain("RECURSIVE").doesNotContain("LEFT JOIN");
            });
        }
    }

    @Nested
    @DisplayName("인덱스 최적화에 기대는 조회")
    class 인덱스의존조회 {

        @Test
        @DisplayName("마지막 수신 시각에는 창·프루닝 조건을 붙이지 않는다 — 붙이면 MIN/MAX 최적화가 깨진다")
        void lastReceivedAtStaysBare() {
            graphRepository.findLastReceivedAt(어항, 수온);

            String 한줄 = 한줄로(실행된SQL().get(0));
            assertThat(한줄).contains("MAX(sr.received_at)");
            // (tank_id, sensor_type, received_at) 인덱스가 이 조회를 정확히 덮어
            // 옵티마이저가 테이블을 읽지 않고 끝낸다(EXPLAIN 실측: No matching min/max row).
            assertThat(한줄).doesNotContain("received_at >=").doesNotContain("measured_at");
        }

        @Test
        @DisplayName("hasMore 판정은 LIMIT 1 로 첫 행만 본다 — 개수는 필요 없다")
        void existsUsesLimitOne() {
            graphRepository.existsOlderThan(어항, 수온, FROM);

            assertThat(한줄로(실행된SQL().get(0)))
                    .contains("received_at < ?")
                    .contains("LIMIT 1")
                    .doesNotContain("COUNT(");
        }
    }

    @Nested
    @DisplayName("롤업 적재 쿼리")
    class 롤업적재 {

        @Test
        @DisplayName("버킷은 received_at 으로 자른다 — measured_at 으로 자르면 롤업이 9시간 밀린다")
        void bucketsOnReceivedAt() {
            rollupRepository.upsertHourlyBuckets(FROM, TO, 프루닝하한);

            String 한줄 = 한줄로(실행된SQL().get(0));
            assertThat(한줄).contains("DATE_FORMAT(sr.received_at, '%Y-%m-%d %H:00:00')");
        }

        @Test
        @DisplayName("멱등하게 덮어쓴다 — 같은 구간을 다시 돌려도 결과가 같아야 한다")
        void upsertIsIdempotent() {
            rollupRepository.upsertHourlyBuckets(FROM, TO, 프루닝하한);

            String 한줄 = 한줄로(실행된SQL().get(0));
            assertThat(한줄).contains("ON DUPLICATE KEY UPDATE");
        }

        @Test
        @DisplayName("시각을 SQL 에서 만들지 않는다 — NOW()·CURDATE() 는 세션 타임존을 타서 어긋난다")
        void neverDerivesTimeInSql() {
            rollupRepository.upsertHourlyBuckets(FROM, TO, 프루닝하한);
            graphRepository.aggregateRaw(어항, 수온, FROM, TO, 프루닝하한);

            assertThat(실행된SQL()).allSatisfy(sql -> {
                String 대문자 = 한줄로(sql).toUpperCase();
                assertThat(대문자)
                        .as("시각 기준은 자바에서 계산해 바인딩한다 — 저장 경로와 같아야 어긋나지 않는다")
                        .doesNotContain("NOW()")
                        .doesNotContain("CURDATE()")
                        .doesNotContain("UNIX_TIMESTAMP");
            });
        }
    }
}
