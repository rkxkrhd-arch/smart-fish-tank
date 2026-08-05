package com.smartfishtank.ai.service;

import com.smartfishtank.ai.prompt.GraphContext.Profile;
import com.smartfishtank.graph.domain.Aggregate;
import com.smartfishtank.graph.domain.BucketAggregate;
import com.smartfishtank.graph.domain.OutsideDwell;
import com.smartfishtank.graph.domain.RawProfile;
import com.smartfishtank.graph.domain.StateDwell;
import com.smartfishtank.graph.dto.GraphMetric;
import com.smartfishtank.graph.repository.SensorGraphRepository;
import com.smartfishtank.graph.repository.VisionActivityRepository;
import com.smartfishtank.notification.entity.SensorType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 원본 24시간에서 특징을 뽑는 규칙. {@code S15P11E205-274}.
 *
 * <h2>여기서 검증하는 것은 <b>자바에서 파생하는 계산</b>이다</h2>
 *
 * SQL 이 주는 것은 15분 버킷 96칸과 집계 몇 줄이고, "가장 급했던 변화" · "결측 구간" ·
 * "야간/주간 대비" 는 그것을 <b>자바에서 접어</b> 만든다. 그 계산을 SQL 에 두지 않은 이유가
 * 여기 있다 — 컨테이너 없이 규칙을 고정할 수 있다({@code SensorGraphRepository} javadoc).
 *
 * <p>🔴 시각은 전부 <b>UTC 나체로 넣고 KST 로 나온다</b>. 9시간 차이가 눈에 보이는 값을 골랐다.
 */
@ExtendWith(MockitoExtension.class)
class GraphProfileFactoryTest {

    private static final long TANK_ID = 1L;

    /** 2026-08-03 05:00 UTC = 같은 날 14:00 KST. */
    private static final LocalDateTime UTC_TO = LocalDateTime.of(2026, 8, 3, 5, 0);
    private static final LocalDateTime UTC_FROM = UTC_TO.minusHours(24);

    @Mock
    private SensorGraphRepository sensorGraphRepository;

    @Mock
    private VisionActivityRepository visionActivityRepository;

    @InjectMocks
    private GraphProfileFactory factory;

    // =================================================================
    // 시각
    // =================================================================

    @Test
    @DisplayName("🔴 최고·최저 발생 시각을 KST 로 옮긴다 — 그대로 실으면 9시간 어긋난다")
    void convertsExtremeTimesToKst() {
        // 05:32 UTC = 14:32 KST
        givenRawProfile(new RawProfile(17280,
                LocalDateTime.of(2026, 8, 3, 5, 32),
                LocalDateTime.of(2026, 8, 2, 19, 11),
                new BigDecimal("0.4812"), 86000L));
        givenQuarters(List.of());

        Profile profile = temperature();

        assertThat(profile.maxAt()).isEqualTo("08-03 14:32");
        assertThat(profile.minAt()).isEqualTo("08-03 04:11");
    }

    @Test
    @DisplayName("표본이 없으면 null 이다 — 없는 특징을 \"확인 안 됨\" 으로 채우지 않는다")
    void emptyProfileIsNull() {
        when(sensorGraphRepository.profileRaw(anyLong(), any(), any(), any(), any()))
                .thenReturn(RawProfile.EMPTY);

        assertThat(temperature()).isNull();
    }

    @Test
    @DisplayName("🔴 조회가 터져도 null 을 돌려준다 — 덧붙임이 요약 카드를 폴백으로 떨어뜨리면 안 된다")
    void swallowsFailures() {
        when(sensorGraphRepository.profileRaw(anyLong(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("윈도우 함수 실패"));

        assertThat(temperature()).isNull();
    }

    @Test
    @DisplayName("수온은 소수 둘, 활동량은 정수로 변동폭을 적는다 — 자리수가 정밀도의 근거로 읽힌다")
    void spreadScaleFollowsMetric() {
        givenRawProfile(profileWithSpread(new BigDecimal("0.4812")));
        givenQuarters(List.of());

        assertThat(temperature().spread()).isEqualTo("0.5");

        when(visionActivityRepository.profile(anyLong(), any(), any()))
                .thenReturn(profileWithSpread(new BigDecimal("12.4812")));
        when(visionActivityRepository.listQuarterBuckets(anyLong(), any(), any()))
                .thenReturn(List.of());
        when(visionActivityRepository.behaviorDwell(anyLong(), any(), any()))
                .thenReturn(List.of());

        assertThat(activity().spread()).isEqualTo("12");
    }

    // =================================================================
    // 범위 밖 체류
    // =================================================================

    @Nested
    @DisplayName("적정 범위 밖 체류")
    class 체류 {

        @Test
        @DisplayName("체류 시간과 관측 시간 대비 비율을 준다")
        void formatsDurationAndRatio() {
            givenRawProfile(profileWithSpread(null));
            givenQuarters(List.of());
            // 15,120초 = 4시간 12분. 분모는 86,400 이 아니라 실제 관측 시간이다.
            when(sensorGraphRepository.dwellOutsideRaw(anyLong(), any(), any(), any(), any(),
                    any(), any())).thenReturn(new OutsideDwell(15120L, 1200L, 86400L));

            Profile profile = temperature(new BigDecimal("24.00"), new BigDecimal("26.00"));

            assertThat(profile.aboveBand()).isEqualTo("4시간 12분(관측 시간의 17.5%)");
            assertThat(profile.belowBand()).isEqualTo("20분(관측 시간의 1.4%)");
        }

        @Test
        @DisplayName("🔴 분모가 24시간이 아니라 관측 시간이다 — 죽어 있던 시간을 분모에 넣으면 비율이 낮아진다")
        void ratioUsesObservedTime() {
            givenRawProfile(profileWithSpread(null));
            givenQuarters(List.of());
            // 12시간만 관측됐고 그중 절반을 넘겨 있었다 → 50% 다. 86,400 으로 나누면 25% 가 된다.
            when(sensorGraphRepository.dwellOutsideRaw(anyLong(), any(), any(), any(), any(),
                    any(), any())).thenReturn(new OutsideDwell(21600L, 0L, 43200L));

            assertThat(temperature(new BigDecimal("24.00"), new BigDecimal("26.00")).aboveBand())
                    .isEqualTo("6시간(관측 시간의 50.0%)");
        }

        @Test
        @DisplayName("🔴 0 이면 null 이다 — \"0분\" 이 문장에 인용된다")
        void zeroDwellIsNull() {
            givenRawProfile(profileWithSpread(null));
            givenQuarters(List.of());
            when(sensorGraphRepository.dwellOutsideRaw(anyLong(), any(), any(), any(), any(),
                    any(), any())).thenReturn(new OutsideDwell(0L, 0L, 86400L));

            Profile profile = temperature(new BigDecimal("24.00"), new BigDecimal("26.00"));

            assertThat(profile.aboveBand()).isNull();
            assertThat(profile.belowBand()).isNull();
        }

        @Test
        @DisplayName("🔴 도감 범위가 없으면 조회조차 하지 않는다 — null 임계값은 모든 값을 범위 안으로 만든다")
        void skipsQueryWithoutBand() {
            givenRawProfile(profileWithSpread(null));
            givenQuarters(List.of());

            Profile profile = temperature();

            assertThat(profile.aboveBand()).isNull();
            verify(sensorGraphRepository, never()).dwellOutsideRaw(anyLong(), any(), any(), any(),
                    any(), any(), any());
        }

        @Test
        @DisplayName("🔴 상한·하한 체류를 한 번의 조회로 얻는다 — 각자 조회하면 24시간 스캔이 두 번 돈다")
        void queriesDwellOnce() {
            givenRawProfile(profileWithSpread(null));
            givenQuarters(List.of());
            when(sensorGraphRepository.dwellOutsideRaw(anyLong(), any(), any(), any(), any(),
                    any(), any())).thenReturn(new OutsideDwell(60L, 60L, 86400L));

            temperature(new BigDecimal("24.00"), new BigDecimal("26.00"));

            verify(sensorGraphRepository).dwellOutsideRaw(anyLong(), any(), any(), any(), any(),
                    any(), any());
        }
    }

    // =================================================================
    // 급변
    // =================================================================

    @Nested
    @DisplayName("가장 급했던 변화")
    class 급변 {

        @Test
        @DisplayName("이웃 칸의 최대 변화를 부호와 함께 준다")
        void picksLargestAdjacentDelta() {
            givenRawProfile(profileWithSpread(null));
            // 04:30 → 04:45 KST 에서 +0.91. 그 앞의 변화는 작다.
            givenQuarters(quarters(UTC_FROM.plusHours(14),
                    "25.00", "25.10", "26.01", "25.90"));

            Profile.Swing swing = temperature().steepest();

            assertThat(swing.at()).isEqualTo("04:15~04:30");
            assertThat(swing.delta()).isEqualTo("+0.9");
        }

        @Test
        @DisplayName("내려간 변화는 음수 부호가 붙는다")
        void keepsNegativeSign() {
            givenRawProfile(profileWithSpread(null));
            givenQuarters(quarters(UTC_FROM.plusHours(14), "26.50", "25.00"));

            assertThat(temperature().steepest().delta()).isEqualTo("-1.5");
        }

        @Test
        @DisplayName("🔴 붙어 있지 않은 칸끼리는 비교하지 않는다 — 4시간 변화를 15분 급변으로 적게 된다")
        void ignoresNonAdjacentBuckets() {
            givenRawProfile(profileWithSpread(null));

            LocalDateTime base = UTC_FROM.plusHours(14);
            List<BucketAggregate> spread = List.of(
                    bucket(base, "25.00"),
                    bucket(base.plusMinutes(15), "25.10"),
                    // 4시간 구멍 뒤에 3.0 차이. 이것을 급변으로 적으면 거짓이다.
                    bucket(base.plusHours(4), "28.10"));
            givenQuarters(spread);

            Profile.Swing swing = temperature().steepest();

            assertThat(swing.delta()).isEqualTo("+0.1");
        }

        @Test
        @DisplayName("칸이 하나면 급변이 없다 — 비교할 이웃이 없다")
        void singleBucketHasNoSwing() {
            givenRawProfile(profileWithSpread(null));
            givenQuarters(quarters(UTC_FROM.plusHours(14), "25.00"));

            assertThat(temperature().steepest()).isNull();
        }

        @Test
        @DisplayName("전혀 움직이지 않았으면 급변이 없다 — \"+0.00\" 을 급변이라고 부르지 않는다")
        void flatSeriesHasNoSwing() {
            givenRawProfile(profileWithSpread(null));
            givenQuarters(quarters(UTC_FROM.plusHours(14), "25.00", "25.00", "25.00"));

            assertThat(temperature().steepest()).isNull();
        }
    }

    // =================================================================
    // 결측
    // =================================================================

    @Nested
    @DisplayName("수신이 끊긴 구간")
    class 결측 {

        @Test
        @DisplayName("30분 이상 빈 구간만 싣는다 — 한 칸 빠지는 것은 Pico 의 정상 동작이다")
        void reportsOnlyLongGaps() {
            givenRawProfile(profileWithSpread(null));

            // from(전날 05:00 UTC = 14:00 KST)부터 칸을 채우다가 한 칸만 빼고, 뒤에 45분을 뺀다.
            List<BucketAggregate> quarters = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                if (i == 3) {
                    continue;           // 15분 한 칸 — 보고하지 않는다
                }
                if (i >= 7 && i <= 9) {
                    continue;           // 45분 — 보고한다
                }
                quarters.add(bucket(UTC_FROM.plusMinutes(15L * i), "25.00"));
            }
            givenQuarters(quarters);

            assertThat(temperature().gaps()).containsExactly("08-02 15:45~16:30");
        }

        @Test
        @DisplayName("🔴 창의 끝에서 끊긴 것은 싣지 않는다 — \"마지막 수신 시각\" 이 이미 그 사실을 말한다")
        void ignoresTrailingGap() {
            givenRawProfile(profileWithSpread(null));
            // 앞의 두 칸만 있고 그 뒤 23시간이 통째로 없다.
            givenQuarters(quarters(UTC_FROM, "25.00", "25.00"));

            assertThat(temperature().gaps()).isEmpty();
        }

        @Test
        @DisplayName("긴 것부터 최대 3개를 고르고 시간 순으로 되돌린다")
        void picksLongestThenSortsChronologically() {
            givenRawProfile(profileWithSpread(null));

            // 네 개의 구멍을 만든다: 45분 · 1시간 30분 · 30분 · 2시간.
            // 짧은 30분 하나가 잘리고 남은 셋이 시간 순으로 나와야 한다.
            List<BucketAggregate> quarters = new ArrayList<>();
            int[] skipFrom = {4, 12, 24, 32};
            int[] skipCount = {3, 6, 2, 8};
            for (int i = 0; i < 60; i++) {
                boolean skip = false;
                for (int g = 0; g < skipFrom.length; g++) {
                    if (i >= skipFrom[g] && i < skipFrom[g] + skipCount[g]) {
                        skip = true;
                    }
                }
                if (!skip) {
                    quarters.add(bucket(UTC_FROM.plusMinutes(15L * i), "25.00"));
                }
            }
            givenQuarters(quarters);

            List<String> gaps = temperature().gaps();

            assertThat(gaps).hasSize(3);
            // 45분(i=4) · 1시간30분(i=12) · 2시간(i=32). 30분(i=24)이 잘렸다.
            assertThat(gaps.get(0)).startsWith("08-02 15:00");
            assertThat(gaps.get(1)).startsWith("08-02 17:00");
            assertThat(gaps.get(2)).startsWith("08-02 22:00");
        }
    }

    // =================================================================
    // 상태별 체류 · 이탈 시각
    // =================================================================

    @Nested
    @DisplayName("암모니아")
    class 암모니아 {

        @Test
        @DisplayName("🔴 등급별 체류를 위험한 것부터 적는다 — 조회는 정상부터라 뒤집어야 한다")
        void dwellIsOrderedBySeverity() {
            givenAmmonia(List.of(new StateDwell("0.0000", 77000L),
                            new StateDwell("1.0000", 4800L),
                            new StateDwell("2.0000", 720L)),
                    List.of());

            assertThat(ammonia().stateDwell())
                    .containsExactly("경고 12분", "주의 1시간 20분", "정상 21시간 23분");
        }

        @Test
        @DisplayName("모르는 서수는 칸을 빼고 예외를 던지지 않는다 — 등급 하나로 요약을 잃지 않는다")
        void unknownOrdinalIsSkipped() {
            givenAmmonia(List.of(new StateDwell("0.0000", 3600L),
                            new StateDwell("9.0000", 600L)),
                    List.of());

            assertThat(ammonia().stateDwell()).containsExactly("정상 1시간");
        }

        @Test
        @DisplayName("정상을 벗어난 시각을 KST 로 준다 — 횟수는 이미 있고 이쪽은 \"언제\" 다")
        void escapesAreKst() {
            givenAmmonia(List.of(),
                    List.of(LocalDateTime.of(2026, 8, 2, 19, 12),
                            LocalDateTime.of(2026, 8, 3, 0, 15)));

            assertThat(ammonia().escapes()).containsExactly("08-03 04:12", "08-03 09:15");
        }

        @Test
        @DisplayName("🔴 등급형에는 표준편차·급변·최저 시각을 넣지 않는다 — 서수의 분산은 의미가 없다")
        void levelMetricOmitsContinuousFields() {
            givenAmmonia(List.of(), List.of());

            Profile profile = ammonia();

            assertThat(profile.spread()).isNull();
            assertThat(profile.steepest()).isNull();
            assertThat(profile.minAt()).isNull();
            assertThat(profile.maxAt()).isNotNull();
        }
    }

    // =================================================================
    // 활동량
    // =================================================================

    @Nested
    @DisplayName("활동량")
    class 활동량 {

        @Test
        @DisplayName("🔴 야간·주간 평균을 표본 수로 가중한다 — 단순평균은 표본 3건 칸을 720건 칸과 같게 본다")
        void dayNightIsWeighted() {
            givenActivityProfile();

            // 야간(00~06 KST = 15~21 UTC): 표본 100건 평균 20 · 표본 1건 평균 100
            //   가중 → (2000 + 100) / 101 = 20.79 → 21
            //   단순평균이면 60 이 되어 밤이 낮보다 활발해 보인다.
            List<BucketAggregate> quarters = List.of(
                    bucketWith(LocalDateTime.of(2026, 8, 2, 16, 0), "2000", 100, "20", "20"),
                    bucketWith(LocalDateTime.of(2026, 8, 2, 17, 0), "100", 1, "100", "100"),
                    bucketWith(LocalDateTime.of(2026, 8, 3, 1, 0), "5800", 100, "58", "58"));
            when(visionActivityRepository.listQuarterBuckets(anyLong(), any(), any()))
                    .thenReturn(quarters);
            when(visionActivityRepository.behaviorDwell(anyLong(), any(), any()))
                    .thenReturn(List.of());

            assertThat(activity().dayNight())
                    .isEqualTo("야간(00~06시) 평균 21 · 그 외 시간 평균 58");
        }

        @Test
        @DisplayName("🔴 한쪽 시간대에 표본이 없으면 대비를 만들지 않는다 — 없는 비교를 만들어낸다")
        void oneSidedWindowHasNoContrast() {
            givenActivityProfile();
            when(visionActivityRepository.listQuarterBuckets(anyLong(), any(), any()))
                    .thenReturn(List.of(
                            bucketWith(LocalDateTime.of(2026, 8, 3, 1, 0), "5800", 100, "58", "58")));
            when(visionActivityRepository.behaviorDwell(anyLong(), any(), any()))
                    .thenReturn(List.of());

            assertThat(activity().dayNight()).isNull();
        }

        @Test
        @DisplayName("행동 판정을 한국어 방향으로 옮긴다 — \"정상·주의·위험\" 은 등급이고 이쪽은 방향이다")
        void behaviorLabelsAreDirectional() {
            givenActivityProfile();
            when(visionActivityRepository.listQuarterBuckets(anyLong(), any(), any()))
                    .thenReturn(List.of());
            when(visionActivityRepository.behaviorDwell(anyLong(), any(), any()))
                    .thenReturn(List.of(new StateDwell("NORMAL", 79200L),
                            new StateDwell("HIGH", 3600L),
                            new StateDwell("LOW", 1800L)));

            assertThat(activity().stateDwell())
                    .containsExactly("이상 없음 22시간", "과활동 1시간", "저활동 30분");
        }

        @Test
        @DisplayName("🔴 모르는 판정·null 은 담지 않는다 — \"이상 없음\" 으로 접으면 정상이라고 거짓말한다")
        void unknownBehaviorIsNotNormal() {
            givenActivityProfile();
            when(visionActivityRepository.listQuarterBuckets(anyLong(), any(), any()))
                    .thenReturn(List.of());
            when(visionActivityRepository.behaviorDwell(anyLong(), any(), any()))
                    .thenReturn(List.of(new StateDwell(null, 43200L),
                            new StateDwell("SOMETHING_NEW", 3600L),
                            new StateDwell("NORMAL", 3600L)));

            assertThat(activity().stateDwell()).containsExactly("이상 없음 1시간");
        }
    }

    // =================================================================
    // 기간 표기
    // =================================================================

    @Nested
    @DisplayName("기간 표기")
    class 기간표기 {

        @Test
        @DisplayName("시·분·초를 상황에 맞게 고른다")
        void formatsDuration() {
            assertThat(GraphProfileFactory.duration(15120L)).isEqualTo("4시간 12분");
            assertThat(GraphProfileFactory.duration(14400L)).isEqualTo("4시간");
            assertThat(GraphProfileFactory.duration(1200L)).isEqualTo("20분");
            assertThat(GraphProfileFactory.duration(45L)).isEqualTo("45초");
        }

        @Test
        @DisplayName("🔴 0 이하는 null 이다 — \"0초\" 를 프롬프트에 적지 않는다")
        void zeroIsNull() {
            assertThat(GraphProfileFactory.duration(0L)).isNull();
            assertThat(GraphProfileFactory.duration(-1L)).isNull();
        }
    }

    // ---------------------------------------------------------------- 픽스처

    private Profile temperature() {
        return temperature(null, null);
    }

    private Profile temperature(BigDecimal normalMin, BigDecimal normalMax) {
        return factory.build(TANK_ID, GraphMetric.TEMPERATURE, SensorType.TEMPERATURE,
                UTC_FROM, UTC_TO, normalMin, normalMax);
    }

    private Profile ammonia() {
        return factory.build(TANK_ID, GraphMetric.AMMONIA, SensorType.AMMONIA,
                UTC_FROM, UTC_TO, null, null);
    }

    private Profile activity() {
        return factory.build(TANK_ID, GraphMetric.ACTIVITY, null, UTC_FROM, UTC_TO, null, null);
    }

    private void givenRawProfile(RawProfile raw) {
        when(sensorGraphRepository.profileRaw(anyLong(), any(), any(), any(), any()))
                .thenReturn(raw);
    }

    private void givenQuarters(List<BucketAggregate> quarters) {
        when(sensorGraphRepository.listRawQuarterBuckets(anyLong(), any(), any(), any(), any()))
                .thenReturn(quarters);
    }

    private void givenAmmonia(List<StateDwell> dwell, List<LocalDateTime> escapes) {
        givenRawProfile(new RawProfile(17280, LocalDateTime.of(2026, 8, 3, 0, 15), null,
                new BigDecimal("0.4"), 86000L));
        givenQuarters(List.of());
        when(sensorGraphRepository.ammoniaLevelDwell(anyLong(), any(), any(), any(), any()))
                .thenReturn(dwell);
        when(sensorGraphRepository.listAmmoniaEscapeTimes(anyLong(), any(), any(), any(), any(),
                anyInt())).thenReturn(escapes);
    }

    private void givenActivityProfile() {
        when(visionActivityRepository.profile(anyLong(), any(), any()))
                .thenReturn(new RawProfile(17280, LocalDateTime.of(2026, 8, 3, 10, 40),
                        LocalDateTime.of(2026, 8, 2, 18, 10), new BigDecimal("12"), 86000L));
    }

    private static RawProfile profileWithSpread(BigDecimal spread) {
        return new RawProfile(17280, LocalDateTime.of(2026, 8, 3, 5, 32),
                LocalDateTime.of(2026, 8, 2, 19, 11), spread, 86000L);
    }

    /** 15분 간격으로 붙어 있는 칸들. 값은 평균이 그 값이 되도록 표본 1건으로 만든다. */
    private static List<BucketAggregate> quarters(LocalDateTime start, String... values) {
        List<BucketAggregate> buckets = new ArrayList<>(values.length);
        for (int i = 0; i < values.length; i++) {
            buckets.add(bucket(start.plusMinutes(15L * i), values[i]));
        }
        return buckets;
    }

    private static BucketAggregate bucket(LocalDateTime bucketStart, String value) {
        return bucketWith(bucketStart, value, 1, value, value);
    }

    private static BucketAggregate bucketWith(LocalDateTime bucketStart, String sum, long count,
                                              String min, String max) {
        return new BucketAggregate(bucketStart, Aggregate.of(new BigDecimal(sum), count,
                new BigDecimal(min), new BigDecimal(max)));
    }

    // ---------------------------------------------------------------- 창

    @Test
    @DisplayName("요약 창을 그대로 조회에 넘긴다 — 여기서 다시 계산하면 통계와 창이 어긋난다")
    void passesWindowThrough() {
        givenRawProfile(profileWithSpread(null));
        givenQuarters(List.of());

        temperature();

        verify(sensorGraphRepository).profileRaw(eq(TANK_ID), eq("TEMPERATURE"),
                eq(UTC_FROM), eq(UTC_TO), any());
    }
}
