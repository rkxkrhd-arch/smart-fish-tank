package com.smartfishtank.graph.repository;

import com.smartfishtank.graph.domain.Aggregate;
import com.smartfishtank.graph.domain.BucketAggregate;
import com.smartfishtank.graph.domain.RawProfile;
import com.smartfishtank.graph.domain.StateDwell;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link VisionActivityRepository} 를 실제 MySQL 에 대고 돌린다.
 *
 * <h2>이 클래스가 {@code SensorGraphRepositoryTest} 와 따로 있는 이유</h2>
 *
 * <p>활동량만 소스가 다르다. 나머지 세 지표는 {@code sensor_reading} / {@code sensor_reading_1h}
 * 에서 오지만 활동량은 {@code vision_result} 에서 온다. 그래서 <b>규칙이 정반대다</b> —
 * 시간축이 {@code detected_at} 이고, 파티션이 없어 프루닝 조건이라는 개념 자체가 없으며,
 * {@code measured_at} 이라는 컬럼도 존재하지 않는다. 습관으로 {@code sensor_reading} 쿼리를
 * 베껴 오면 <b>없는 컬럼을 참조해 즉시 깨진다.</b> 그 사실을 아래 SQL 모양 테스트가 못박는다.
 *
 * <p>컨테이너를 쓰는 이유는 {@code SensorGraphRepositoryTest} 와 같다 —
 * {@code LocalDateTime} 바인딩 경로와 <b>빈 구간에서 SQL 이 무엇을 돌려주는가</b>는
 * 목으로 재현할 수 없다. 여기서는 {@code COUNT(activity_level)} 이 NULL 행을 어떻게
 * 다루는지도 걸려 있어 더더욱 실제 DB 가 필요하다.
 *
 * <p>{@code @JdbcTest} 슬라이스라 트랜잭션이 걸리고 끝나면 되돌린다. 픽스처가 새지 않는다.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import(VisionActivityRepository.class)
class VisionActivityRepositoryTest {

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    /** V2 데모 시드가 만들어 두는 유일한 어항이다. */
    private static final Long 어항 = 1L;

    /** 비전 결과가 한 건도 없는 구간. 지금 운영 DB 의 실제 상태이기도 하다. */
    private static final LocalDateTime 빈구간_시작 = LocalDateTime.parse("2020-01-01T00:00");
    private static final LocalDateTime 빈구간_끝 = LocalDateTime.parse("2020-01-02T00:00");

    @Autowired
    private VisionActivityRepository visionRepository;

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * 비전 결과 한 건. {@code activity_level} 에 {@code null} 을 넣을 수 있어야 하므로 래퍼로 받는다.
     *
     * <p>{@code created_at} 을 {@code detected_at} 과 같게 두는 것은 의도적이다 — Jetson 은
     * 시계가 정확해 보정이 없다({@code AiVisionPayload} javadoc). Pico 와 달리 두 시각을
     * 벌려 놓을 이유가 없고, 벌려 두면 읽는 사람이 보정이 있는 줄 오해한다.
     */
    private void 비전에넣는다(Integer activityLevel, LocalDateTime detectedAt) {
        비전에넣는다(어항, activityLevel, detectedAt);
    }

    private void 비전에넣는다(Long tankId, Integer activityLevel, LocalDateTime detectedAt) {
        jdbc.update("""
                INSERT INTO vision_result
                       (tank_id, activity_level, object_count, model, detected_at, created_at)
                VALUES (?, ?, 1, 'yolo26n-test', ?, ?)
                """, tankId, activityLevel, detectedAt, detectedAt);
    }

    @Nested
    @DisplayName("빈 구간 — 비전 결과가 없는 것이 지금의 정상 상태다")
    class 빈구간 {

        @Test
        @DisplayName("🔴 표본이 없으면 EMPTY 가 나오고 평균이 null 이다 — 0 이 아니다")
        void emptyRangeGivesNullAverage() {
            Aggregate 결과 = visionRepository.aggregate(어항, 빈구간_시작, 빈구간_끝);

            assertThat(결과.isEmpty()).isTrue();
            assertThat(결과.count()).isZero();
            assertThat(결과.average())
                    .as("0 을 주면 화면이 '측정했는데 활동량이 0 이었다' 로 읽는다")
                    .isNull();
            assertThat(결과.min()).isNull();
            assertThat(결과.max()).isNull();
        }

        @Test
        @DisplayName("버킷 목록은 빈 구간에서 빈 리스트다 — null 이 아니다")
        void emptyRangeGivesEmptyBucketList() {
            assertThat(visionRepository.listHourBuckets(어항, 빈구간_시작, 빈구간_끝))
                    .isNotNull()
                    .isEmpty();
        }

        @Test
        @DisplayName("한 번도 안 들어온 어항의 마지막 수신 시각은 null 이다")
        void lastDetectedAtIsNullWhenNeverSeen() {
            assertThat(visionRepository.findLastDetectedAt(어항)).isNull();
        }

        @Test
        @DisplayName("더 과거에 데이터가 없으면 hasMore 가 false 다 — 무한 스와이프를 막는다")
        void noOlderDataStopsPaging() {
            assertThat(visionRepository.existsOlderThan(어항, 빈구간_끝)).isFalse();
        }
    }

    @Nested
    @DisplayName("구간 집계 — 24시간 요약에 쓴다")
    class 구간집계 {

        @Test
        @DisplayName("평균·최소·최대를 맞게 낸다")
        void aggregatesAverageMinMax() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T10:00");
            비전에넣는다(2, 기준);
            비전에넣는다(6, 기준.plusMinutes(30));

            Aggregate 결과 = visionRepository.aggregate(어항, 기준, 기준.plusHours(1));

            assertThat(결과.count()).isEqualTo(2);
            assertThat(결과.average()).isEqualByComparingTo("4.0000");
            assertThat(결과.min()).isEqualByComparingTo("2");
            assertThat(결과.max()).isEqualByComparingTo("6");
        }

        @Test
        @DisplayName("🔴 activity_level 이 NULL 인 행은 표본에 안 들어간다 — COUNT(*) 를 쓰면 평균이 낮아진다")
        void nullActivityLevelIsNotASample() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T11:00");
            비전에넣는다(2, 기준);
            비전에넣는다(null, 기준.plusMinutes(10));
            비전에넣는다(4, 기준.plusMinutes(20));

            Aggregate 결과 = visionRepository.aggregate(어항, 기준, 기준.plusHours(1));

            assertThat(결과.count())
                    .as("COUNT(*) 로 세면 3 이 되어 평균이 6/3=2 로 내려간다")
                    .isEqualTo(2);
            assertThat(결과.average()).isEqualByComparingTo("3.0000");
        }

        @Test
        @DisplayName("행이 전부 NULL 이면 EMPTY 다 — 표본 없음과 같다")
        void allNullActivityLevelsGiveEmpty() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T11:30");
            비전에넣는다(null, 기준);
            비전에넣는다(null, 기준.plusMinutes(5));

            Aggregate 결과 = visionRepository.aggregate(어항, 기준, 기준.plusMinutes(30));

            assertThat(결과.isEmpty()).isTrue();
            assertThat(결과.average()).isNull();
        }

        @Test
        @DisplayName("창 경계가 하한 포함·상한 배타다")
        void windowIsClosedOpen() {
            LocalDateTime 시작 = LocalDateTime.parse("2026-08-02T20:00");
            LocalDateTime 끝 = 시작.plusHours(1);
            비전에넣는다(90, 시작.minusNanos(1_000_000));   // 19:59:59.999 — 밖
            비전에넣는다(2, 시작);                            // 20:00:00.000 — 안(하한 포함)
            비전에넣는다(4, 끝.minusNanos(1_000_000));       // 20:59:59.999 — 안
            비전에넣는다(90, 끝);                             // 21:00:00.000 — 밖(상한 배타)

            Aggregate 결과 = visionRepository.aggregate(어항, 시작, 끝);

            assertThat(결과.count()).isEqualTo(2);
            assertThat(결과.max())
                    .as("경계가 새면 90 이 섞여 들어온다")
                    .isEqualByComparingTo("4");
        }

        @Test
        @DisplayName("다른 어항의 데이터는 섞이지 않는다")
        void otherTankIsExcluded() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T21:00");
            jdbc.update("""
                    INSERT INTO tank (tank_id, owner_id, name, created_at, updated_at)
                    VALUES (2, 1, '옆 어항', ?, ?)
                    """, 기준, 기준);
            비전에넣는다(2, 기준);
            비전에넣는다(2L, 90, 기준.plusMinutes(1));

            Aggregate 결과 = visionRepository.aggregate(어항, 기준, 기준.plusHours(1));

            assertThat(결과.count()).isEqualTo(1);
            assertThat(결과.max()).isEqualByComparingTo("2");
        }
    }

    @Nested
    @DisplayName("1시간 버킷 목록 — 본문 그래프에 쓴다")
    class 버킷목록 {

        @Test
        @DisplayName("🔴 시간별로 갈라지고 빈 시간은 행 자체가 없다 — 0 으로 채우지 않는다")
        void splitsByHourAndSkipsEmptyBuckets() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T12:00");
            비전에넣는다(2, 기준.plusMinutes(5));
            비전에넣는다(4, 기준.plusMinutes(35));
            // 13시대는 통째로 비어 있다
            비전에넣는다(9, 기준.plusHours(2).plusMinutes(10));

            List<BucketAggregate> 버킷들 = visionRepository.listHourBuckets(어항, 기준, 기준.plusHours(3));

            assertThat(버킷들)
                    .as("빈 시간을 0 으로 채우면 '활동량이 0 이었다' 로 읽힌다. 격자 채우기는 서비스 몫이다")
                    .hasSize(2);
            assertThat(버킷들.get(0).bucketStart()).isEqualTo(기준);
            assertThat(버킷들.get(0).aggregate().count()).isEqualTo(2);
            assertThat(버킷들.get(0).aggregate().average()).isEqualByComparingTo("3.0000");
            assertThat(버킷들.get(1).bucketStart()).isEqualTo(기준.plusHours(2));
            assertThat(버킷들.get(1).aggregate().average()).isEqualByComparingTo("9.0000");
        }

        @Test
        @DisplayName("bucket_start 오름차순이다 — 넣은 순서와 무관하다")
        void bucketsAreAscending() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T16:00");
            비전에넣는다(3, 기준.plusHours(2).plusMinutes(20));
            비전에넣는다(1, 기준.plusMinutes(20));
            비전에넣는다(2, 기준.plusHours(1).plusMinutes(20));

            List<BucketAggregate> 버킷들 = visionRepository.listHourBuckets(어항, 기준, 기준.plusHours(3));

            assertThat(버킷들).extracting(BucketAggregate::bucketStart)
                    .containsExactly(기준, 기준.plusHours(1), 기준.plusHours(2));
        }

        @Test
        @DisplayName("버킷 절삭은 정시 기준이다 — DATE_FORMAT 이 분·초를 버린다")
        void bucketStartIsTruncatedToHour() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T18:00");
            비전에넣는다(5, 기준.plusMinutes(59).plusSeconds(59));

            List<BucketAggregate> 버킷들 = visionRepository.listHourBuckets(어항, 기준, 기준.plusHours(1));

            assertThat(버킷들).hasSize(1);
            assertThat(버킷들.get(0).bucketStart())
                    .as("롤업 적재와 같은 절삭식을 써야 축이 안 어긋난다")
                    .isEqualTo(기준);
        }

        @Test
        @DisplayName("버킷 안에서도 NULL 행은 표본이 아니고, 전부 NULL 인 시간은 행이 없다")
        void nullOnlyBucketDisappears() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-08-02T22:00");
            비전에넣는다(2, 기준.plusMinutes(5));
            비전에넣는다(null, 기준.plusMinutes(15));
            비전에넣는다(null, 기준.plusHours(1).plusMinutes(5));   // 23시대는 NULL 뿐이다

            List<BucketAggregate> 버킷들 = visionRepository.listHourBuckets(어항, 기준, 기준.plusHours(2));

            assertThat(버킷들).hasSize(1);
            assertThat(버킷들.get(0).bucketStart()).isEqualTo(기준);
            assertThat(버킷들.get(0).aggregate().count()).isEqualTo(1);
        }

        @Test
        @DisplayName("버킷 목록도 창 경계가 하한 포함·상한 배타다")
        void bucketWindowIsClosedOpen() {
            LocalDateTime 시작 = LocalDateTime.parse("2026-08-03T02:00");
            비전에넣는다(90, 시작.minusMinutes(1));
            비전에넣는다(2, 시작);
            비전에넣는다(90, 시작.plusHours(1));

            List<BucketAggregate> 버킷들 = visionRepository.listHourBuckets(어항, 시작, 시작.plusHours(1));

            assertThat(버킷들).hasSize(1);
            assertThat(버킷들.get(0).aggregate().max()).isEqualByComparingTo("2");
        }
    }

    @Nested
    @DisplayName("마지막 수신 시각·과거 존재 여부")
    class 커서보조 {

        @Test
        @DisplayName("마지막 수신 시각은 조회 창을 무시하고 전 기간에서 찾는다")
        void lastDetectedAtIgnoresWindow() {
            LocalDateTime 오래된 = LocalDateTime.parse("2026-07-30T04:51:54.584");
            비전에넣는다(0, 오래된);

            assertThat(visionRepository.findLastDetectedAt(어항)).isEqualTo(오래된);
        }

        @Test
        @DisplayName("activity_level 이 NULL 이어도 수신은 수신이다")
        void lastDetectedAtCountsNullActivityRows() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-07-31T09:00");
            비전에넣는다(null, 기준);

            assertThat(visionRepository.findLastDetectedAt(어항))
                    .as("'값이 안 왔다' 와 '아무것도 안 왔다' 는 다르다")
                    .isEqualTo(기준);
        }

        @Test
        @DisplayName("existsOlderThan 은 경계에서 배타다 — 같은 시각은 '과거' 가 아니다")
        void existsOlderThanIsExclusive() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-07-31T07:11:58");
            비전에넣는다(1, 기준);

            assertThat(visionRepository.existsOlderThan(어항, 기준))
                    .as("detected_at < ? 라 같은 시각은 걸리지 않는다")
                    .isFalse();
            assertThat(visionRepository.existsOlderThan(어항, 기준.plusNanos(1_000_000))).isTrue();
        }

        @Test
        @DisplayName("existsOlderThan 은 다른 어항 데이터로 true 가 되지 않는다")
        void existsOlderThanIsPerTank() {
            LocalDateTime 기준 = LocalDateTime.parse("2026-07-31T08:00");
            jdbc.update("""
                    INSERT INTO tank (tank_id, owner_id, name, created_at, updated_at)
                    VALUES (2, 1, '옆 어항', ?, ?)
                    """, 기준, 기준);
            비전에넣는다(2L, 1, 기준);

            assertThat(visionRepository.existsOlderThan(어항, 기준.plusDays(1))).isFalse();
        }
    }

    // =====================================================================
    // 24시간 특징 추출 (S15P11E205-274)
    // =====================================================================

    @Nested
    @DisplayName("특징 추출")
    class 특징추출 {

        private final LocalDateTime 기준 = LocalDateTime.parse("2026-08-03T00:00");

        @Test
        @DisplayName("표본이 없으면 EMPTY 다 — vision_result 가 0행인 것이 지금의 정상 상태다")
        void emptyRangeGivesEmptyProfile() {
            assertThat(visionRepository.profile(어항, 빈구간_시작, 빈구간_끝).isEmpty()).isTrue();
        }

        @Test
        @DisplayName("🔴 activity_level 이 NULL 인 행은 최저값으로 잡히지 않는다 — 그 시각이 minAt 이 된다")
        void nullActivityIsNotTheMinimum() {
            비전에넣는다(null, 기준);                  // 이 행이 최저로 잡히면 안 된다
            비전에넣는다(40, 기준.plusSeconds(5));
            비전에넣는다(12, 기준.plusSeconds(10));    // 실제 최저
            비전에넣는다(88, 기준.plusSeconds(15));    // 실제 최고

            RawProfile 결과 = visionRepository.profile(어항, 기준, 기준.plusHours(1));

            assertThat(결과.samples()).isEqualTo(3);
            assertThat(결과.minAt()).isEqualTo(기준.plusSeconds(10));
            assertThat(결과.maxAt()).isEqualTo(기준.plusSeconds(15));
        }

        @Test
        @DisplayName("15분 격자로 접고 표본이 없는 칸은 만들지 않는다")
        void quarterBucketsSkipEmptySlots() {
            비전에넣는다(20, 기준.plusMinutes(2));
            비전에넣는다(30, 기준.plusMinutes(13));
            비전에넣는다(null, 기준.plusMinutes(20));   // 이 칸은 표본이 0이라 행이 없어야 한다
            비전에넣는다(58, 기준.plusMinutes(35));

            List<BucketAggregate> 칸 = visionRepository.listQuarterBuckets(어항, 기준,
                    기준.plusHours(1));

            assertThat(칸).hasSize(2);
            assertThat(칸.get(0).bucketStart()).isEqualTo(기준);
            assertThat(칸.get(0).aggregate().count()).isEqualTo(2);
            assertThat(칸.get(1).bucketStart()).isEqualTo(기준.plusMinutes(30));
        }

        @Test
        @DisplayName("행동 판정별 체류 시간을 원문 그대로 준다 — 해석은 BehaviorLevel.parse 한 곳에서만 한다")
        void behaviorDwellKeepsRawStrings() {
            판정을넣는다("NORMAL", 기준);
            판정을넣는다("NORMAL", 기준.plusSeconds(10));
            판정을넣는다("HIGH", 기준.plusSeconds(20));
            판정을넣는다(null, 기준.plusSeconds(30));

            List<StateDwell> 체류 = visionRepository.behaviorDwell(어항, 기준, 기준.plusHours(1));

            // 체류 시간 내림차순이다. NORMAL 이 두 간격(0→10, 10→20)을 갖는다.
            assertThat(체류.get(0).key()).isEqualTo("NORMAL");
            assertThat(체류.get(0).seconds()).isEqualTo(20L);
            // 🔴 판정이 안 온 시간도 칸으로 나온다 — 조립부가 그것을 "이상 없음" 으로 접지 않는다.
            assertThat(체류).extracting(StateDwell::key).contains("HIGH", (String) null);
        }

        @Test
        @DisplayName("🔴 판정만 오고 수치가 없는 행도 체류 시간에 넣는다 — 그 판정은 유효하다")
        void behaviorDwellCountsRowsWithoutActivityLevel() {
            jdbc.update("""
                    INSERT INTO vision_result
                           (tank_id, activity_level, abnormal_behavior, model, detected_at, created_at)
                    VALUES (?, NULL, 'LOW', 'yolo26n-test', ?, ?)
                    """, 어항, 기준, 기준);
            jdbc.update("""
                    INSERT INTO vision_result
                           (tank_id, activity_level, abnormal_behavior, model, detected_at, created_at)
                    VALUES (?, NULL, 'LOW', 'yolo26n-test', ?, ?)
                    """, 어항, 기준.plusSeconds(10), 기준.plusSeconds(10));

            assertThat(visionRepository.behaviorDwell(어항, 기준, 기준.plusHours(1)))
                    .singleElement()
                    .satisfies(체류 -> {
                        assertThat(체류.key()).isEqualTo("LOW");
                        assertThat(체류.seconds()).isEqualTo(10L);
                    });
        }

        private void 판정을넣는다(String behavior, LocalDateTime detectedAt) {
            jdbc.update("""
                    INSERT INTO vision_result
                           (tank_id, activity_level, abnormal_behavior, model, detected_at, created_at)
                    VALUES (?, 40, ?, 'yolo26n-test', ?, ?)
                    """, 어항, behavior, detectedAt, detectedAt);
        }
    }

    /**
     * SQL 의 <b>모양</b>을 못박는다. 값이 아니라 조건의 존재·부재를 지킨다.
     * DB 를 타지 않는다 — 검사 대상이 결과가 아니라 SQL 문자열이다.
     */
    @Nested
    @DisplayName("SQL 모양 — vision_result 규칙이 sensor_reading 과 정반대다")
    class SQL모양 {

        private JdbcTemplate 목;
        private VisionActivityRepository 레포;

        @BeforeEach
        void setUp() {
            목 = Mockito.mock(JdbcTemplate.class);
            레포 = new VisionActivityRepository(목);
        }

        /** 목에 오간 SQL 을 그대로 모은다. 메서드 시그니처가 제각각이라 verify 대신 이 방식을 쓴다. */
        private List<String> 실행된SQL() {
            return Mockito.mockingDetails(목).getInvocations().stream()
                    .map(invocation -> (String) invocation.getArgument(0))
                    .toList();
        }

        private String 한줄로(String sql) {
            return sql.replaceAll("\\s+", " ");
        }

        private void 전부호출한다() {
            레포.aggregate(어항, 빈구간_시작, 빈구간_끝);
            레포.listHourBuckets(어항, 빈구간_시작, 빈구간_끝);
            레포.findLastDetectedAt(어항);
            레포.existsOlderThan(어항, 빈구간_끝);
            // S15P11E205-274 — 여기 빠뜨리면 아래 규약 검사가 새 쿼리를 그냥 지나친다.
            레포.profile(어항, 빈구간_시작, 빈구간_끝);
            레포.listQuarterBuckets(어항, 빈구간_시작, 빈구간_끝);
            레포.behaviorDwell(어항, 빈구간_시작, 빈구간_끝);
        }

        @Test
        @DisplayName("🔴 measured_at 이라는 단어가 어디에도 없다 — vision_result 에는 그런 컬럼이 없다")
        void neverMentionsMeasuredAt() {
            전부호출한다();

            assertThat(실행된SQL())
                    .hasSize(7)
                    .allSatisfy(sql -> assertThat(한줄로(sql))
                            .as("sensor_reading 의 프루닝 조건을 습관으로 베껴 오면 없는 컬럼을 참조해 즉시 깨진다")
                            .doesNotContain("measured_at"));
        }

        @Test
        @DisplayName("시간 조건은 전부 detected_at 이다 — 하한 포함·상한 배타")
        void filtersOnDetectedAt() {
            레포.aggregate(어항, 빈구간_시작, 빈구간_끝);
            레포.listHourBuckets(어항, 빈구간_시작, 빈구간_끝);

            assertThat(실행된SQL()).allSatisfy(sql -> assertThat(한줄로(sql))
                    .contains("detected_at >= ?")
                    .contains("detected_at < ?"));
        }

        @Test
        @DisplayName("버킷 절삭식이 롤업 적재와 같다 — 갈라지면 축이 어긋난다")
        void bucketFormulaMatchesRollup() {
            레포.listHourBuckets(어항, 빈구간_시작, 빈구간_끝);

            assertThat(한줄로(실행된SQL().get(0)))
                    .contains("DATE_FORMAT(v.detected_at, '%Y-%m-%d %H:00:00')")
                    .contains("ORDER BY bucket_start");
        }

        @Test
        @DisplayName("표본 수는 COUNT(activity_level) 이다 — COUNT(*) 면 NULL 행이 표본에 섞인다")
        void countsNonNullActivityOnly() {
            레포.aggregate(어항, 빈구간_시작, 빈구간_끝);

            assertThat(한줄로(실행된SQL().get(0)))
                    .contains("COUNT(v.activity_level)")
                    .doesNotContain("COUNT(*)");
        }

        @Test
        @DisplayName("마지막 수신 시각에는 창 조건을 붙이지 않는다 — 붙이면 MIN/MAX 최적화가 깨진다")
        void lastDetectedAtStaysBare() {
            레포.findLastDetectedAt(어항);

            String 한줄 = 한줄로(실행된SQL().get(0));
            assertThat(한줄).contains("MAX(v.detected_at)");
            assertThat(한줄).doesNotContain("detected_at >=").doesNotContain("detected_at <");
        }

        @Test
        @DisplayName("hasMore 판정은 LIMIT 1 로 첫 행만 본다 — 개수는 필요 없다")
        void existsUsesLimitOne() {
            레포.existsOlderThan(어항, 빈구간_끝);

            assertThat(한줄로(실행된SQL().get(0)))
                    .contains("detected_at < ?")
                    .contains("LIMIT 1")
                    .doesNotContain("COUNT(");
        }

        @Test
        @DisplayName("시각을 SQL 에서 만들지 않는다 — NOW()·CURDATE() 는 세션 타임존을 탄다")
        void neverDerivesTimeInSql() {
            전부호출한다();

            assertThat(실행된SQL()).allSatisfy(sql -> assertThat(한줄로(sql).toUpperCase())
                    .as("기준 시각은 전부 자바에서 계산해 바인딩한다")
                    .doesNotContain("NOW()")
                    .doesNotContain("CURDATE()")
                    .doesNotContain("UNIX_TIMESTAMP"));
        }
    }
}
