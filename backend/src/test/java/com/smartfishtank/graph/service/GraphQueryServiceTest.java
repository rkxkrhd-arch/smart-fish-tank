package com.smartfishtank.graph.service;

import com.smartfishtank.alert.service.TankAccessGuard;
import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.graph.domain.Aggregate;
import com.smartfishtank.graph.domain.BucketAggregate;
import com.smartfishtank.graph.domain.BucketLevel;
import com.smartfishtank.graph.dto.GraphHistoryResponse;
import com.smartfishtank.graph.dto.GraphInterval;
import com.smartfishtank.graph.dto.GraphMetric;
import com.smartfishtank.graph.dto.GraphSummaryResponse;
import com.smartfishtank.graph.repository.SensorGraphRepository;
import com.smartfishtank.graph.repository.VisionActivityRepository;
import com.smartfishtank.sensor.entity.AmmoniaLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 그래프 조회 서비스. <b>시각을 인자로 받게 만들어 둔 덕에</b> 시계를 목킹하지 않고 검증한다
 * ({@code SensorRollupService} 와 같은 이유 — 컨테이너도 스프링 컨텍스트도 뜨지 않는다).
 *
 * <p>여기서 지키는 문장이 넷이다.
 * <ol>
 *   <li>요약 창은 <b>언제나 24시간</b>이고 화면의 시간/일 토글과 무관하다.</li>
 *   <li>빈 구간은 <b>0 이 아니라 null</b> 로 응답까지 나간다.</li>
 *   <li>커서는 데이터가 아니라 <b>시간 격자</b>를 따라간다.</li>
 *   <li>롤업 배치가 늦어도 <b>최근 구간은 원본에서</b> 읽어 구멍이 생기지 않는다.</li>
 * </ol>
 */
class GraphQueryServiceTest {

    private static final long 어항 = 1L;
    private static final long 사용자 = 7L;

    private SensorGraphRepository graphRepository;
    private VisionActivityRepository visionRepository;
    private TankAccessGuard tankAccessGuard;
    private GraphQueryService service;

    @BeforeEach
    void setUp() {
        graphRepository = Mockito.mock(SensorGraphRepository.class);
        visionRepository = Mockito.mock(VisionActivityRepository.class);
        tankAccessGuard = Mockito.mock(TankAccessGuard.class);
        service = new GraphQueryService(graphRepository, visionRepository, tankAccessGuard);
        ReflectionTestUtils.setField(service, "pruningMarginDays", 1L);

        // 기본값은 전부 "데이터 없음" 이다 — 지금 DB 의 실제 상태가 그렇다.
        when(graphRepository.aggregateRaw(any(), any(), any(), any(), any())).thenReturn(Aggregate.EMPTY);
        when(graphRepository.aggregateRollup(any(), any(), any(), any())).thenReturn(Aggregate.EMPTY);
        when(graphRepository.listRawHourBuckets(any(), any(), any(), any(), any())).thenReturn(List.of());
        when(graphRepository.listRollupHourBuckets(any(), any(), any(), any())).thenReturn(List.of());
        when(graphRepository.listRawHourLevels(any(), any(), any(), any(), any())).thenReturn(List.of());
        when(graphRepository.listRollupHourLevels(any(), any(), any(), any())).thenReturn(List.of());
        when(visionRepository.aggregate(any(), any(), any())).thenReturn(Aggregate.EMPTY);
        when(visionRepository.listHourBuckets(any(), any(), any())).thenReturn(List.of());
    }

    private static Aggregate 집계(String sum, long count, String min, String max) {
        return Aggregate.of(new BigDecimal(sum), count, new BigDecimal(min), new BigDecimal(max));
    }

    // =================================================================
    // 권한 — 이게 뚫리면 나머지 단언은 전부 의미가 없다
    // =================================================================

    @Nested
    @DisplayName("권한")
    class 권한 {

        @Test
        @DisplayName("권한 검사가 실패하면 쿼리를 한 건도 보내지 않는다 — 빈 결과로 돌려주면 '데이터 없음' 으로 보인다")
        void deniedAccessQueriesNothing() {
            doThrow(new BusinessException(ErrorCode.TANK_FORBIDDEN))
                    .when(tankAccessGuard).verifyMember(어항, 사용자);

            assertThatThrownBy(() -> service.getSummary(어항, 사용자, GraphMetric.TEMPERATURE,
                    LocalDateTime.parse("2026-08-03T10:30")))
                    .isInstanceOf(BusinessException.class);

            verifyNoInteractions(graphRepository, visionRepository);
        }

        @Test
        @DisplayName("본문 조회도 같은 검사를 거친다")
        void historyChecksAccessToo() {
            doThrow(new BusinessException(ErrorCode.TANK_NOT_FOUND))
                    .when(tankAccessGuard).verifyMember(어항, 사용자);

            assertThatThrownBy(() -> service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, null, null, LocalDateTime.parse("2026-08-03T10:30")))
                    .isInstanceOf(BusinessException.class);

            verifyNoInteractions(graphRepository, visionRepository);
        }
    }

    // =================================================================
    // 요약
    // =================================================================

    @Nested
    @DisplayName("요약 — 언제나 현재 시각 기준 24시간")
    class 요약 {

        private static final LocalDateTime 지금 = LocalDateTime.parse("2026-08-03T10:30");

        @Test
        @DisplayName("창이 정확히 24시간이다 — 화면 토글을 받지도 않는다")
        void windowIsAlwaysTwentyFourHours() {
            GraphSummaryResponse 응답 = service.getSummary(어항, 사용자, GraphMetric.TEMPERATURE, 지금);

            assertThat(응답.from()).isEqualTo(LocalDateTime.parse("2026-08-02T10:30"));
            assertThat(응답.to()).isEqualTo(지금);
        }

        @Test
        @DisplayName("🔴 표본이 없으면 평균이 null 이다 — 0 을 주면 pH 카드에 산성 폭주가 뜬다")
        void emptyWindowKeepsNulls() {
            GraphSummaryResponse 응답 = service.getSummary(어항, 사용자, GraphMetric.PH, 지금);

            assertThat(응답.sampleCount()).as("몇 건이었나에는 0 이 맞다").isZero();
            assertThat(응답.avg()).isNull();
            assertThat(응답.max()).isNull();
            assertThat(응답.min()).isNull();
        }

        @Test
        @DisplayName("롤업과 원본 조각을 가중평균으로 합친다 — 조각마다 표본 수가 다르다")
        void mergesRollupAndRawByWeight() {
            // 닫힌 구간(롤업) + 앞뒤로 잘린 조각(원본)
            when(graphRepository.aggregateRollup(eq(어항), eq("TEMPERATURE"),
                    eq(LocalDateTime.parse("2026-08-02T11:00")), eq(LocalDateTime.parse("2026-08-03T09:00"))))
                    .thenReturn(집계("200", 10, "18", "22"));
            when(graphRepository.aggregateRaw(eq(어항), eq("TEMPERATURE"),
                    eq(LocalDateTime.parse("2026-08-02T10:30")), eq(LocalDateTime.parse("2026-08-02T11:00")), any()))
                    .thenReturn(집계("30", 1, "30", "30"));
            when(graphRepository.aggregateRaw(eq(어항), eq("TEMPERATURE"),
                    eq(LocalDateTime.parse("2026-08-03T09:00")), eq(지금), any()))
                    .thenReturn(집계("40", 1, "40", "40"));

            GraphSummaryResponse 응답 = service.getSummary(어항, 사용자, GraphMetric.TEMPERATURE, 지금);

            assertThat(응답.sampleCount()).isEqualTo(12);
            assertThat(응답.avg())
                    .as("단순평균이면 30.0 이 나온다 — 표본 10개짜리 조각이 1개짜리와 같은 무게를 갖는 것")
                    .isEqualByComparingTo("22.5000");
            assertThat(응답.min()).isEqualByComparingTo("18");
            assertThat(응답.max()).isEqualByComparingTo("40");
        }

        @Test
        @DisplayName("🔴 롤업 상한이 직전 정시가 아니라 그보다 한 시간 앞이다 — 배치가 매시 5분에 돈다")
        void rollupStopsBeforeTheBatchLag() {
            service.getSummary(어항, 사용자, GraphMetric.TEMPERATURE, 지금);

            ArgumentCaptor<LocalDateTime> 상한 = ArgumentCaptor.forClass(LocalDateTime.class);
            verify(graphRepository).aggregateRollup(any(), any(), any(), 상한.capture());

            assertThat(상한.getValue())
                    .as("10:00 으로 잡으면 09시 버킷이 아직 롤업에 없어 그래프에 구멍이 뚫린다")
                    .isEqualTo(LocalDateTime.parse("2026-08-03T09:00"));
        }

        @Test
        @DisplayName("마지막 수신 시각은 창 밖도 본다 — '원래 없다' 와 '지금 조용하다' 를 구분한다")
        void lastReceivedAtIgnoresWindow() {
            LocalDateTime 오래전 = LocalDateTime.parse("2026-07-31T07:11:58");
            when(graphRepository.findLastReceivedAt(어항, "TEMPERATURE")).thenReturn(오래전);

            assertThat(service.getSummary(어항, 사용자, GraphMetric.TEMPERATURE, 지금).lastReceivedAt())
                    .isEqualTo(오래전);
        }

        @Test
        @DisplayName("단위는 GraphMetric 이 정한 값을 그대로 싣는다 — 여기서 지어내면 /sensors/latest 와 갈라진다")
        void unitComesFromMetric() {
            assertThat(service.getSummary(어항, 사용자, GraphMetric.TEMPERATURE, 지금).unit()).isEqualTo("C");
            assertThat(service.getSummary(어항, 사용자, GraphMetric.PH, 지금).unit()).isEqualTo("pH");
        }
    }

    @Nested
    @DisplayName("요약 — 암모니아(등급형)")
    class 암모니아요약 {

        private static final LocalDateTime 지금 = LocalDateTime.parse("2026-08-03T10:30");

        @Test
        @DisplayName("최악 등급과 이탈 횟수를 채우고 연속형 칸은 null 로 둔다")
        void fillsLevelSideOnly() {
            when(graphRepository.aggregateRaw(eq(어항), eq("AMMONIA"), any(), any(), any()))
                    .thenReturn(집계("2", 5, "0", "2"));      // 최댓값 2 = ALARM
            when(graphRepository.countAmmoniaRisingEdges(eq(어항), eq("AMMONIA"), any(), any(), any()))
                    .thenReturn(3);

            GraphSummaryResponse 응답 = service.getSummary(어항, 사용자, GraphMetric.AMMONIA, 지금);

            assertThat(응답.worstLevel()).isEqualTo(AmmoniaLevel.ALARM);
            assertThat(응답.abnormalCount()).isEqualTo(3);
            assertThat(응답.sampleCount()).isEqualTo(5);
            assertThat(응답.max()).isNull();
            assertThat(응답.avg()).as("등급의 평균은 물리적 의미가 없다").isNull();
            assertThat(응답.min()).isNull();
        }

        @Test
        @DisplayName("🔴 표본이 없으면 이탈 횟수가 null 이다 — 0 이면 죽은 센서가 안전해 보인다")
        void abnormalCountStaysNullWithoutSamples() {
            when(graphRepository.countAmmoniaRisingEdges(any(), any(), any(), any(), any())).thenReturn(null);

            GraphSummaryResponse 응답 = service.getSummary(어항, 사용자, GraphMetric.AMMONIA, 지금);

            assertThat(응답.abnormalCount()).isNull();
            assertThat(응답.worstLevel()).isNull();
        }

        @Test
        @DisplayName("암모니아 요약은 롤업을 쓰지 않는다 — 이탈 횟수가 구조적으로 원본을 요구한다")
        void ammoniaSummarySkipsRollup() {
            service.getSummary(어항, 사용자, GraphMetric.AMMONIA, 지금);

            // 1시간 롤업은 버킷당 max 만 남겨 버킷 안에서 몇 번 오르내렸는지가 소실된다.
            // 어차피 같은 24시간을 원본으로 훑어야 하므로 통계도 그 한 번에 같이 받는다.
            verify(graphRepository, never()).aggregateRollup(any(), any(), any(), any());
            verify(graphRepository, never()).maxLevelFromRollup(any(), any(), any(), any());
        }
    }

    @Nested
    @DisplayName("요약 — 활동량(vision_result)")
    class 활동량요약 {

        private static final LocalDateTime 지금 = LocalDateTime.parse("2026-08-03T10:30");

        @Test
        @DisplayName("sensor_reading 을 아예 읽지 않는다 — 활동량은 그 테이블에 없다")
        void activityNeverTouchesSensorReading() {
            service.getSummary(어항, 사용자, GraphMetric.ACTIVITY, 지금);

            verifyNoInteractions(graphRepository);
            verify(visionRepository).aggregate(어항, LocalDateTime.parse("2026-08-02T10:30"), 지금);
        }

        @Test
        @DisplayName("활동량도 연속형이라 max·avg·min 을 채운다")
        void activityIsContinuous() {
            when(visionRepository.aggregate(any(), any(), any())).thenReturn(집계("120", 3, "12", "88"));

            GraphSummaryResponse 응답 = service.getSummary(어항, 사용자, GraphMetric.ACTIVITY, 지금);

            assertThat(응답.avg()).isEqualByComparingTo("40.0000");
            assertThat(응답.min()).isEqualByComparingTo("12");
            assertThat(응답.max()).isEqualByComparingTo("88");
            assertThat(응답.worstLevel()).isNull();
        }
    }

    // =================================================================
    // 본문
    // =================================================================

    @Nested
    @DisplayName("본문 — 커서는 데이터가 아니라 시간 격자를 따라간다")
    class 본문 {

        private static final LocalDateTime 지금 = LocalDateTime.parse("2026-08-03T10:30");

        @Test
        @DisplayName("커서를 안 주면 진행 중인 버킷까지 포함한다 — 화면 오른쪽 끝이 '지금' 이다")
        void defaultCursorIncludesCurrentBucket() {
            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, null, null, 지금);

            assertThat(응답.to()).isEqualTo(LocalDateTime.parse("2026-08-03T11:00"));
            assertThat(응답.from()).as("기본 10칸").isEqualTo(LocalDateTime.parse("2026-08-03T01:00"));
        }

        @Test
        @DisplayName("🔴 창은 데이터가 아니라 cursor − size × interval 로 정한다 — 빈 구간에서도 페이징이 안 막힌다")
        void windowComesFromTheGridNotTheData() {
            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.PH,
                    GraphInterval.HOUR, LocalDateTime.parse("2026-08-03T01:00"), 10, 지금);

            assertThat(응답.points()).as("PH 는 지금 실제로 0건이다").isEmpty();
            assertThat(응답.from()).isEqualTo(LocalDateTime.parse("2026-08-02T15:00"));
            assertThat(응답.to()).isEqualTo(LocalDateTime.parse("2026-08-03T01:00"));
        }

        @Test
        @DisplayName("더 과거에 데이터가 없으면 nextCursor 가 null 이다 — 죽은 센서의 무한 스와이프를 막는다")
        void noOlderDataStopsPaging() {
            when(graphRepository.existsOlderThan(any(), any(), any())).thenReturn(false);

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, null, null, 지금);

            assertThat(응답.hasMore()).isFalse();
            assertThat(응답.nextCursor()).isNull();
        }

        @Test
        @DisplayName("더 과거가 있으면 nextCursor 가 이번 창의 from 이다")
        void nextCursorIsThisWindowsFrom() {
            when(graphRepository.existsOlderThan(any(), any(), any())).thenReturn(true);

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, null, null, 지금);

            assertThat(응답.hasMore()).isTrue();
            assertThat(응답.nextCursor()).isEqualTo(응답.from());
        }

        @Test
        @DisplayName("빈 버킷은 points 에 없다 — 0 으로 채우면 수온이 0도로 떨어진 것처럼 보인다")
        void gapsAreOmittedNotZeroFilled() {
            when(graphRepository.listRawHourBuckets(any(), any(), any(), any(), any())).thenReturn(List.of(
                    new BucketAggregate(LocalDateTime.parse("2026-08-03T09:00"), 집계("50", 2, "24", "26"))));

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, null, null, 지금);

            assertThat(응답.points()).hasSize(1);
            assertThat(응답.pointCount()).isEqualTo(1);
            assertThat(응답.points().get(0).bucketStart()).isEqualTo(LocalDateTime.parse("2026-08-03T09:00"));
            assertThat(응답.points().get(0).avg()).isEqualByComparingTo("25.0000");
            assertThat(응답.points().get(0).count()).isEqualTo(2);
        }

        @Test
        @DisplayName("🔴 최근 두 시간은 원본에서 읽는다 — 롤업 배치가 아직 안 돈 구간이다")
        void recentHoursComeFromRaw() {
            service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE, GraphInterval.HOUR, null, null, 지금);

            verify(graphRepository).listRawHourBuckets(eq(어항), eq("TEMPERATURE"),
                    eq(LocalDateTime.parse("2026-08-03T09:00")),
                    eq(LocalDateTime.parse("2026-08-03T11:00")), any());
            verify(graphRepository).listRollupHourBuckets(eq(어항), eq("TEMPERATURE"),
                    eq(LocalDateTime.parse("2026-08-03T01:00")),
                    eq(LocalDateTime.parse("2026-08-03T09:00")));
        }

        @Test
        @DisplayName("창이 통째로 최근이면 롤업을 아예 안 부른다 — 빈 구간을 쿼리로 보내지 않는다")
        void skipsRollupWhenWindowIsAllRecent() {
            service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE, GraphInterval.HOUR,
                    LocalDateTime.parse("2026-08-03T11:00"), 2, 지금);

            verify(graphRepository, never()).listRollupHourBuckets(any(), any(), any(), any());
            verify(graphRepository).listRawHourBuckets(eq(어항), eq("TEMPERATURE"),
                    eq(LocalDateTime.parse("2026-08-03T09:00")),
                    eq(LocalDateTime.parse("2026-08-03T11:00")), any());
        }

        @Test
        @DisplayName("일 단위는 1시간 조각을 자바에서 접는다 — 가중평균이 유지된다")
        void dayBucketsFoldHourlyPieces() {
            when(graphRepository.listRollupHourBuckets(any(), any(), any(), any())).thenReturn(List.of(
                    new BucketAggregate(LocalDateTime.parse("2026-08-01T16:00"), 집계("20", 1, "20", "20")),
                    new BucketAggregate(LocalDateTime.parse("2026-08-01T20:00"), 집계("40", 3, "10", "18")),
                    new BucketAggregate(LocalDateTime.parse("2026-08-02T16:00"), 집계("10", 1, "10", "10"))));

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.DAY, LocalDateTime.parse("2026-08-03T15:00"), 2, 지금);

            // 일 경계는 KST 자정 = UTC 15:00 이다. UTC 자정으로 자르면 그래프가 9시간 밀린다.
            assertThat(응답.points()).hasSize(2);
            assertThat(응답.points().get(0).bucketStart()).isEqualTo(LocalDateTime.parse("2026-08-01T15:00"));
            assertThat(응답.points().get(0).count()).isEqualTo(4);
            assertThat(응답.points().get(0).avg())
                    .as("단순평균이면 (20+13.33)/2 가 된다 — 표본 3개짜리 조각이 1개짜리와 같은 무게를 갖는 것")
                    .isEqualByComparingTo("15.0000");
            assertThat(응답.points().get(0).min()).isEqualByComparingTo("10");
            assertThat(응답.points().get(0).max()).isEqualByComparingTo("20");
            assertThat(응답.points().get(1).bucketStart()).isEqualTo(LocalDateTime.parse("2026-08-02T15:00"));
        }

        @Test
        @DisplayName("points 는 언제나 오름차순이다 — 원본·롤업 조각이 섞여도 순서가 안 흔들린다")
        void pointsAreAscendingAcrossSources() {
            when(graphRepository.listRawHourBuckets(any(), any(), any(), any(), any())).thenReturn(List.of(
                    new BucketAggregate(LocalDateTime.parse("2026-08-03T10:00"), 집계("26", 1, "26", "26"))));
            when(graphRepository.listRollupHourBuckets(any(), any(), any(), any())).thenReturn(List.of(
                    new BucketAggregate(LocalDateTime.parse("2026-08-03T02:00"), 집계("24", 1, "24", "24")),
                    new BucketAggregate(LocalDateTime.parse("2026-08-03T05:00"), 집계("25", 1, "25", "25"))));

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, null, null, 지금);

            assertThat(응답.points()).extracting(GraphHistoryResponse.Point::bucketStart)
                    .containsExactly(
                            LocalDateTime.parse("2026-08-03T02:00"),
                            LocalDateTime.parse("2026-08-03T05:00"),
                            LocalDateTime.parse("2026-08-03T10:00"));
        }

        @Test
        @DisplayName("size 는 범위를 벗어나면 보정한다 — 그래프가 안 보이는 것이 가장 나쁘다")
        void sizeIsClamped() {
            assertThat(service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, null, 0, 지금).from())
                    .as("0 이면 창이 없어져 언제나 빈 그래프가 된다")
                    .isEqualTo(LocalDateTime.parse("2026-08-03T10:00"));

            assertThat(service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, null, 9999, 지금).from())
                    .as("상한 100칸")
                    .isEqualTo(LocalDateTime.parse("2026-07-30T07:00"));
        }

        @Test
        @DisplayName("커서를 격자에 맞춘다 — 어긋난 값이 와도 x축이 밀리지 않는다")
        void cursorIsSnappedToTheGrid() {
            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, LocalDateTime.parse("2026-08-03T05:37:12"), 5, 지금);

            assertThat(응답.to()).isEqualTo(LocalDateTime.parse("2026-08-03T05:00"));
            assertThat(응답.from()).isEqualTo(LocalDateTime.parse("2026-08-03T00:00"));
        }
    }

    @Nested
    @DisplayName("본문 — 암모니아·활동량")
    class 본문의다른지표 {

        private static final LocalDateTime 지금 = LocalDateTime.parse("2026-08-03T10:30");

        @Test
        @DisplayName("암모니아 칸은 등급이고 연속형 칸은 null 이다")
        void ammoniaPointsCarryLevelOnly() {
            when(graphRepository.listRawHourLevels(any(), any(), any(), any(), any())).thenReturn(List.of(
                    new BucketLevel(LocalDateTime.parse("2026-08-03T10:00"), new BigDecimal("1"), 720)));

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.AMMONIA,
                    GraphInterval.HOUR, null, null, 지금);

            assertThat(응답.points()).hasSize(1);
            assertThat(응답.points().get(0).level()).isEqualTo(AmmoniaLevel.ALERT);
            assertThat(응답.points().get(0).count()).isEqualTo(720);
            assertThat(응답.points().get(0).avg()).isNull();
            assertThat(응답.points().get(0).min()).isNull();
            assertThat(응답.points().get(0).max()).isNull();
        }

        @Test
        @DisplayName("암모니아를 하루로 접으면 그 날의 최악 등급이 남는다 — 평균이 아니다")
        void ammoniaDayKeepsWorstLevel() {
            when(graphRepository.listRollupHourLevels(any(), any(), any(), any())).thenReturn(List.of(
                    new BucketLevel(LocalDateTime.parse("2026-08-01T16:00"), new BigDecimal("0"), 700),
                    new BucketLevel(LocalDateTime.parse("2026-08-01T20:00"), new BigDecimal("3"), 700),
                    new BucketLevel(LocalDateTime.parse("2026-08-01T23:00"), new BigDecimal("0"), 700)));

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.AMMONIA,
                    GraphInterval.DAY, LocalDateTime.parse("2026-08-02T15:00"), 1, 지금);

            assertThat(응답.points()).hasSize(1);
            assertThat(응답.points().get(0).level())
                    .as("SAFE·TOXIC·SAFE 의 평균(1)은 물리적 의미가 없다")
                    .isEqualTo(AmmoniaLevel.TOXIC);
            assertThat(응답.points().get(0).count()).isEqualTo(2100);
        }

        @Test
        @DisplayName("활동량 본문은 vision_result 만 읽는다 — 롤업 테이블에는 ACTIVITY 가 없다")
        void activityHistoryReadsVisionOnly() {
            when(visionRepository.listHourBuckets(any(), any(), any())).thenReturn(List.of(
                    new BucketAggregate(LocalDateTime.parse("2026-08-03T10:00"), 집계("88", 1, "88", "88"))));

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.ACTIVITY,
                    GraphInterval.HOUR, null, null, 지금);

            verifyNoInteractions(graphRepository);
            assertThat(응답.points()).hasSize(1);
            assertThat(응답.points().get(0).avg()).isEqualByComparingTo("88.0000");
        }

        @Test
        @DisplayName("활동량의 hasMore 도 vision_result 로 판정한다")
        void activityHasMoreUsesVision() {
            when(visionRepository.existsOlderThan(any(), any())).thenReturn(true);

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.ACTIVITY,
                    GraphInterval.HOUR, null, null, 지금);

            assertThat(응답.hasMore()).isTrue();
            verify(visionRepository).existsOlderThan(어항, LocalDateTime.parse("2026-08-03T01:00"));
        }
    }

    // =================================================================
    // 계단형(염도) — S15P11E205-258
    // =================================================================

    /**
     * 염도는 접점 두 개에서 역산한 3단 계단이라 <b>평균이 관측된 적 없는 값</b>이다.
     * 여기서 지키는 문장은 하나다 — <b>서버가 그 평균을 만들어 보내지 않는다.</b>
     */
    @Nested
    @DisplayName("계단형 — 염도는 평균을 싣지 않는다")
    class 계단형 {

        private static final LocalDateTime 지금 = LocalDateTime.parse("2026-08-05T10:30");

        @Test
        @DisplayName("SALINITY 는 STEP 이고 응답이 그 사실을 실어 보낸다 — FE 가 지표 목록을 하드코딩하지 않게")
        void salinityIsStepAndTold() {
            GraphHistoryResponse 본문 = service.getHistory(어항, 사용자, GraphMetric.SALINITY,
                    GraphInterval.HOUR, null, null, 지금);
            GraphSummaryResponse 요약 = service.getSummary(어항, 사용자, GraphMetric.SALINITY, 지금);

            assertThat(본문.valueKind()).isEqualTo(GraphMetric.ValueKind.STEP);
            assertThat(요약.valueKind()).isEqualTo(GraphMetric.ValueKind.STEP);
            assertThat(요약.unit()).as("판정 축이 ppt 다. SG 로 바꾸면 도감 범위와 축이 갈라진다")
                    .isEqualTo("ppt");
        }

        @Test
        @DisplayName("연속형은 CONTINUOUS 로 나간다 — 기존 지표의 계약이 바뀌지 않는다")
        void continuousMetricsKeepTheirKind() {
            assertThat(service.getHistory(어항, 사용자, GraphMetric.TEMPERATURE,
                    GraphInterval.HOUR, null, null, 지금).valueKind())
                    .isEqualTo(GraphMetric.ValueKind.CONTINUOUS);
            assertThat(service.getSummary(어항, 사용자, GraphMetric.AMMONIA, 지금).valueKind())
                    .isEqualTo(GraphMetric.ValueKind.LEVEL);
        }

        @Test
        @DisplayName("🔴 한 버킷에 두 상태가 섞이면 min·max 로 남는다 — 평균 31.34 는 어떤 수위에서도 안 나온다")
        void mixedBucketKeepsBothEnds() {
            // 실측 그대로 — 08-04~05 에 LOW(36.2900)와 OVERFILL(26.3927)이 같은 시간대에 오갔다.
            when(graphRepository.listRawHourBuckets(any(), any(), any(), any(), any())).thenReturn(List.of(
                    new BucketAggregate(LocalDateTime.parse("2026-08-05T10:00"),
                            집계("628.6827", 20, "26.3927", "36.2900"))));

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.SALINITY,
                    GraphInterval.HOUR, null, null, 지금);

            assertThat(응답.points()).hasSize(1);
            assertThat(응답.points().get(0).avg())
                    .as("31.43 은 관측된 적 없는 중간값이다. 보내지 않는다").isNull();
            assertThat(응답.points().get(0).min()).isEqualByComparingTo("26.3927");
            assertThat(응답.points().get(0).max()).isEqualByComparingTo("36.2900");
            assertThat(응답.points().get(0).level()).as("등급형 칸도 아니다").isNull();
            assertThat(응답.points().get(0).count()).isEqualTo(20);
        }

        @Test
        @DisplayName("상태가 안 바뀐 버킷은 min == max 다 — 계단 한 칸이 평평하다는 뜻이다")
        void steadyBucketHasEqualEnds() {
            when(graphRepository.listRawHourBuckets(any(), any(), any(), any(), any())).thenReturn(List.of(
                    new BucketAggregate(LocalDateTime.parse("2026-08-05T10:00"),
                            집계("725.8000", 20, "36.2900", "36.2900"))));

            GraphHistoryResponse 응답 = service.getHistory(어항, 사용자, GraphMetric.SALINITY,
                    GraphInterval.HOUR, null, null, 지금);

            assertThat(응답.points().get(0).min()).isEqualByComparingTo("36.2900");
            assertThat(응답.points().get(0).max()).isEqualByComparingTo("36.2900");
        }

        @Test
        @DisplayName("요약도 평균만 빠진다 — '24시간 평균 염도' 는 만들 수 없는 값이다")
        void summaryDropsAverageOnly() {
            // 24시간 창은 롤업 한 덩어리 + 잘린 양 끝으로 쪼개진다. 조각을 지정해 stub 하지
            // 않으면 같은 집계가 여러 조각에 잡혀 표본 수가 배로 뛴다(기존 요약 테스트와 같은 방식).
            when(graphRepository.aggregateRollup(eq(어항), eq("SALINITY"),
                    eq(LocalDateTime.parse("2026-08-04T11:00")),
                    eq(LocalDateTime.parse("2026-08-05T09:00"))))
                    .thenReturn(집계("628.6827", 20, "26.3927", "36.2900"));

            GraphSummaryResponse 응답 = service.getSummary(어항, 사용자, GraphMetric.SALINITY, 지금);

            assertThat(응답.avg()).isNull();
            assertThat(응답.max()).as("가장 말랐던 순간").isEqualByComparingTo("36.2900");
            assertThat(응답.min()).as("가장 넘쳤던 순간 — 염도는 양쪽이 다 위험하다")
                    .isEqualByComparingTo("26.3927");
            assertThat(응답.sampleCount()).isEqualTo(20);
            assertThat(응답.worstLevel()).isNull();
            assertThat(응답.abnormalCount()).isNull();
        }

        @Test
        @DisplayName("염도는 sensor_reading 을 읽는다 — 롤업 테이블 ENUM 에 SALINITY 가 이미 있다")
        void salinityReadsSensorReadingNotVision() {
            service.getHistory(어항, 사용자, GraphMetric.SALINITY,
                    GraphInterval.HOUR, null, null, 지금);

            verifyNoInteractions(visionRepository);
            verify(graphRepository).existsOlderThan(어항, "SALINITY",
                    LocalDateTime.parse("2026-08-05T01:00"));
        }

        @Test
        @DisplayName("표본이 없으면 min·max 도 null 이다 — 0 으로 채우면 염도 0 ppt 담수가 된다")
        void emptyWindowKeepsNulls() {
            GraphSummaryResponse 응답 = service.getSummary(어항, 사용자, GraphMetric.SALINITY, 지금);

            assertThat(응답.sampleCount()).isZero();
            assertThat(응답.max()).isNull();
            assertThat(응답.min()).isNull();
            assertThat(응답.avg()).isNull();
        }
    }
}
