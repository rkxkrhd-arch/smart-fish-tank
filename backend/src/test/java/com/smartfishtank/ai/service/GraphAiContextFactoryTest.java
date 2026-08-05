package com.smartfishtank.ai.service;

import com.smartfishtank.ai.prompt.GraphContext;
import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.repository.AlertRepository;
import com.smartfishtank.control.dto.FeedingSettings;
import com.smartfishtank.control.repository.FeedingSettingRepository;
import com.smartfishtank.graph.dto.GraphHistoryResponse;
import com.smartfishtank.graph.dto.GraphInterval;
import com.smartfishtank.graph.dto.GraphMetric;
import com.smartfishtank.graph.dto.GraphSummaryResponse;
import com.smartfishtank.livestock.TankLivestock;
import com.smartfishtank.livestock.TankLivestockRepository;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.sensor.entity.AmmoniaLevel;
import com.smartfishtank.species.Aggression;
import com.smartfishtank.species.MarineSpecies;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 조회 결과 → {@link GraphContext}.
 *
 * <h2>여기서 고정하는 것</h2>
 *
 * <ul>
 *   <li>🔴 <b>시각이 KST 로 바뀐다</b> — 안 바꾸면 모델이 9시간 어긋난 문장을 쓴다</li>
 *   <li>🔴 도감 교집합에 <b>여유폭이 섞이지 않는다</b> — 섞이면 주의 구간을 괜찮다고 설명한다</li>
 *   <li>모델에게 영문 enum 을 보내지 않는다 — 등급·성향·방향이 한국어다</li>
 *   <li>등급형 알림에 <b>측정값을 싣지 않는다</b> — 서수 0~3 을 농도로 읽는다</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class GraphAiContextFactoryTest {

    private static final long TANK_ID = 1L;

    /** 2026-08-03 05:00 UTC = 같은 날 14:00 KST. 9시간 차이가 눈에 보이는 값으로 골랐다. */
    private static final LocalDateTime UTC_TO = LocalDateTime.of(2026, 8, 3, 5, 0);

    @Mock
    private TankLivestockRepository livestockRepository;

    @Mock
    private AlertRepository alertRepository;

    /**
     * 급여 설정. <b>여기서는 스텁하지 않는다</b> — 급여 절은 {@code GraphPromptBuilderTest} 와
     * {@code GraphAiContextFactoryTest.급여절} 이 따로 검증하고, 이 클래스의 나머지 테스트는
     * 급여와 무관하다. Mockito 기본값({@code Optional.empty()})으로 충분하다.
     */
    @Mock
    private FeedingSettingRepository feedingSettingRepository;

    /**
     * 원본 24시간 특징 ({@code S15P11E205-274}).
     *
     * <p>🔴 <b>목이라 기본값이 {@code null} 이다.</b> 이 클래스가 검증하는 것은
     * "조회 결과를 옮겨 담는 규칙"(시각 변환·단위·어종·알림)이고, 특징 추출은
     * {@link GraphProfileFactory} 의 몫이다. 여기서 실제 구현을 끼우면 이 테스트가
     * 원본 스캔 쿼리까지 붙들게 되어 <b>DB 없이는 못 도는 테스트</b>가 된다.
     */
    @Mock
    private GraphProfileFactory profileFactory;

    @InjectMocks
    private GraphAiContextFactory factory;

    // =================================================================
    // 🔴 시각
    // =================================================================

    @Test
    @DisplayName("🔴 UTC 나체를 KST 로 옮긴다 — 그대로 실으면 모델이 9시간 어긋난 시각을 말한다")
    void convertsUtcToKst() {
        givenNoLivestock();
        givenNoAlerts();

        GraphContext context = build(GraphMetric.TEMPERATURE, continuousSummary(1440), history());

        assertThat(context.to()).isEqualTo("08-03 14:00");
        assertThat(context.from()).isEqualTo("08-02 14:00");
        assertThat(context.lastReceivedAt()).isEqualTo("08-03 14:00");
        assertThat(context.trend()).first()
                .extracting(GraphContext.TrendPoint::at).isEqualTo("08-03 13:00");
    }

    @Test
    @DisplayName("마지막 수신 시각이 없으면 null 이다 — \"없음\" 을 시각으로 표현하지 않는다")
    void nullTimeStaysNull() {
        givenNoLivestock();
        givenNoAlerts();

        GraphSummaryResponse summary = GraphSummaryResponse.continuous(TANK_ID,
                GraphMetric.TEMPERATURE, UTC_TO.minusHours(24), UTC_TO, 1440,
                new BigDecimal("26.8"), new BigDecimal("25.9"), new BigDecimal("25.1"), null);

        assertThat(build(GraphMetric.TEMPERATURE, summary, history()).lastReceivedAt()).isNull();
    }

    // =================================================================
    // 지표 표기
    // =================================================================

    @Test
    @DisplayName("🔴 단위가 ℃ 다 — GraphMetric.unit() 의 \"C\" 를 그대로 쓰면 모델이 단위를 오해한다")
    void unitIsCelsiusSymbol() {
        givenNoLivestock();
        givenNoAlerts();

        GraphContext context = build(GraphMetric.TEMPERATURE, continuousSummary(1440), history());

        assertThat(context.unit()).isEqualTo("℃");
        assertThat(context.metricLabel()).isEqualTo("수온");
    }

    @Test
    @DisplayName("🔴 등급형에는 단위가 없다 — \"경고 LEVEL\" 을 보면 모델이 LEVEL 을 수치 단위로 읽는다")
    void levelMetricHasNoUnit() {
        givenNoLivestock();
        when(alertRepository.findTop200ByTankIdAndSensorTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
                anyLong(), any(), any(), any())).thenReturn(List.of());

        GraphContext context = build(GraphMetric.AMMONIA, ammoniaSummary(AmmoniaLevel.ALARM, 2),
                levelHistory());

        assertThat(context.unit()).isEmpty();
        assertThat(context.metricLabel()).isEqualTo("암모니아");
    }

    @Test
    @DisplayName("암모니아 등급을 화면과 같은 한국어로 옮긴다")
    void translatesAmmoniaLevel() {
        givenNoLivestock();
        givenNoAlerts();

        GraphContext context = build(GraphMetric.AMMONIA, ammoniaSummary(AmmoniaLevel.ALARM, 2),
                levelHistory());

        assertThat(context.worstLevel()).isEqualTo("경고");
        assertThat(context.trend()).first()
                .extracting(GraphContext.TrendPoint::value).isEqualTo("주의");
    }

    @Test
    @DisplayName("🔴 이탈 횟수 null 을 0 으로 바꾸지 않는다 — 죽은 센서를 안전하다고 설명하게 된다")
    void preservesNullAbnormalCount() {
        givenNoLivestock();
        givenNoAlerts();

        GraphContext context = build(GraphMetric.AMMONIA, ammoniaSummary(AmmoniaLevel.SAFE, null),
                levelHistory());

        assertThat(context.abnormalCount()).isNull();
    }

    @Test
    @DisplayName("활동량은 소수점을 붙이지 않는다 — activity_level 이 정수다")
    void activityHasNoDecimals() {
        givenNoLivestock();

        GraphSummaryResponse summary = GraphSummaryResponse.continuous(TANK_ID,
                GraphMetric.ACTIVITY, UTC_TO.minusHours(24), UTC_TO, 161,
                new BigDecimal("9"), new BigDecimal("4.5"), new BigDecimal("0"), UTC_TO);

        GraphContext context = build(GraphMetric.ACTIVITY, summary, history());

        assertThat(context.max()).isEqualTo("9");
        assertThat(context.avg()).isEqualTo("5");   // 4.5 → HALF_UP
        assertThat(context.metricLabel()).isEqualTo("활동량");
    }

    // =================================================================
    // 🔴 도감 교집합
    // =================================================================

    @Nested
    @DisplayName("도감 교집합")
    class 도감교집합 {

        @Test
        @DisplayName("여러 어종이면 가장 깐깐한 구간을 쓴다 — 하한은 max, 상한은 min")
        void intersectsRanges() {
            givenLivestock(
                    species("흰동가리", "24.0", "26.0", "7.9", "8.3"),
                    species("블루탱", "25.0", "27.0", "8.0", "8.4"));
            givenNoAlerts();

            GraphContext context = build(GraphMetric.TEMPERATURE, continuousSummary(1440), history());

            assertThat(context.normalMin()).isEqualTo("25.0");
            assertThat(context.normalMax()).isEqualTo("26.0");
        }

        @Test
        @DisplayName("🔴 여유폭을 더하지 않는다 — 판정 구간(±1.0)을 적정 범위로 보여주면 안 된다")
        void doesNotAddMargin() {
            givenLivestock(species("흰동가리", "24.0", "26.0", "7.9", "8.3"));
            givenNoAlerts();

            GraphContext context = build(GraphMetric.TEMPERATURE, continuousSummary(1440), history());

            // alert.margin.temperature 가 1.0 이라 판정 구간은 23.0~27.0 이다. 그 값이 나오면 안 된다.
            assertThat(context.normalMax()).isEqualTo("26.0").isNotEqualTo("27.0");
        }

        @Test
        @DisplayName("교집합이 비면 null 이다 — 뒤집힌 구간을 주면 모델이 아무 값이나 이상이라고 말한다")
        void emptyIntersectionIsNull() {
            givenLivestock(
                    species("차가운물고기", "18.0", "20.0", "7.9", "8.3"),
                    species("따뜻한물고기", "26.0", "28.0", "7.9", "8.3"));
            givenNoAlerts();

            GraphContext context = build(GraphMetric.TEMPERATURE, continuousSummary(1440), history());

            assertThat(context.normalMin()).isNull();
            assertThat(context.normalMax()).isNull();
        }

        @Test
        @DisplayName("어종이 없으면 null 이다")
        void noLivestockMeansNoBand() {
            givenNoLivestock();
            givenNoAlerts();

            assertThat(build(GraphMetric.TEMPERATURE, continuousSummary(1440), history()).normalMin())
                    .isNull();
        }

        @Test
        @DisplayName("암모니아·활동량은 도감 범위가 없다 — 독성은 어종과 무관하다")
        void levelAndActivityHaveNoBand() {
            givenLivestock(species("흰동가리", "24.0", "26.0", "7.9", "8.3"));
            givenNoAlerts();

            GraphContext context = build(GraphMetric.AMMONIA, ammoniaSummary(AmmoniaLevel.SAFE, 0),
                    levelHistory());

            assertThat(context.normalMin()).isNull();
            assertThat(context.normalMax()).isNull();
        }

        @Test
        @DisplayName("pH 는 pH 범위를 쓴다 — 수온 범위를 잘못 집어오지 않는다")
        void phUsesPhRange() {
            givenLivestock(species("흰동가리", "24.0", "26.0", "7.9", "8.3"));
            givenNoAlerts();

            GraphSummaryResponse summary = GraphSummaryResponse.continuous(TANK_ID, GraphMetric.PH,
                    UTC_TO.minusHours(24), UTC_TO, 17,
                    new BigDecimal("8.2"), new BigDecimal("8.1"), new BigDecimal("8.0"), UTC_TO);

            GraphContext context = build(GraphMetric.PH, summary, history());

            assertThat(context.normalMin()).isEqualTo("7.9");
            assertThat(context.normalMax()).isEqualTo("8.3");
        }
    }

    // =================================================================
    // 어종 절
    // =================================================================

    @Nested
    @DisplayName("어종 절")
    class 어종절 {

        @Test
        @DisplayName("이름·수량·성향·사육 메모만 싣는다")
        void carriesOnlyPerSpeciesFacts() {
            givenLivestock(species("흰동가리", "24.0", "26.0", "7.9", "8.3"));
            givenNoAlerts();

            GraphContext.SpeciesNote note =
                    build(GraphMetric.TEMPERATURE, continuousSummary(1440), history()).species().get(0);

            assertThat(note.commonName()).isEqualTo("흰동가리");
            assertThat(note.quantity()).isEqualTo(2);
            assertThat(note.aggression()).isEqualTo("온순함");
        }

        @Test
        @DisplayName("🔴 care_note 앞의 [OATA:...] 태그를 떼어낸다 — 모델이 그 글자를 요약에 인용한다")
        void stripsOataTag() {
            MarineSpecies species = MarineSpecies.builder()
                    .commonName("흰동가리")
                    .tempMin(new BigDecimal("24.0")).tempMax(new BigDecimal("26.0"))
                    .aggression(Aggression.PEACEFUL)
                    .careNote("[OATA:MODERATE] 산호와 공생합니다.")
                    .build();
            givenLivestock(species);
            givenNoAlerts();

            GraphContext.SpeciesNote note =
                    build(GraphMetric.TEMPERATURE, continuousSummary(1440), history()).species().get(0);

            assertThat(note.careNote()).isEqualTo("산호와 공생합니다.").doesNotContain("OATA");
        }

        @Test
        @DisplayName("도감에 없는 생물은 건너뛴다 — 이름조차 없어 문장에 쓸 것이 없다")
        void skipsLivestockWithoutSpecies() {
            when(livestockRepository.findByTankId(anyLong(), any()))
                    .thenReturn(List.of(TankLivestock.builder().tankId(TANK_ID).quantity(1).build()));
            givenNoAlerts();

            assertThat(build(GraphMetric.TEMPERATURE, continuousSummary(1440), history()).species())
                    .isEmpty();
        }
    }

    // =================================================================
    // 🔴 알림 절
    // =================================================================

    @Nested
    @DisplayName("알림 절")
    class 알림절 {

        @Test
        @DisplayName("등급·방향을 한국어로 옮기고 시각을 KST 로 준다")
        void translatesAlertFacts() {
            givenNoLivestock();
            givenAlerts(temperatureAlert(UTC_TO.minusHours(2), "26.8"));

            GraphContext.AlertNote note = flowOf().recent().get(0);

            assertThat(note.stage()).isEqualTo("주의");
            assertThat(note.direction()).isEqualTo("상한 초과");
            assertThat(note.value()).isEqualTo("26.8");
            assertThat(note.at()).isEqualTo("08-03 12:00");
        }

        @Test
        @DisplayName("오래된 순으로 되돌린다 — 조회는 최신순이지만 프롬프트는 시간 순서로 읽힌다")
        void ordersChronologically() {
            givenNoLivestock();
            givenAlerts(temperatureAlert(UTC_TO.minusHours(1), "27.0"),
                    temperatureAlert(UTC_TO.minusHours(5), "26.5"));

            assertThat(flowOf().recent()).extracting(GraphContext.AlertNote::at)
                    .containsExactly("08-03 09:00", "08-03 13:00");
        }

        @Test
        @DisplayName("🔴 3건 이하면 첫 전이를 따로 싣지 않는다 — recent 에 이미 있어 같은 줄이 두 번 나간다")
        void smallFlowHasNoSeparateFirst() {
            givenNoLivestock();
            givenAlerts(temperatureAlert(UTC_TO.minusHours(1), "27.0"),
                    temperatureAlert(UTC_TO.minusHours(5), "26.5"));

            GraphContext.AlertFlow flow = flowOf();

            assertThat(flow.total()).isEqualTo(2);
            assertThat(flow.first()).isNull();
            assertThat(flow.recent()).hasSize(2);
        }

        @Test
        @DisplayName("🔴 4건 이상이면 전이를 다 세고 최근 3건만 원본으로 남긴다")
        void largeFlowCountsAllButKeepsThreeRecent() {
            givenNoLivestock();
            givenAlerts(
                    temperatureAlert(UTC_TO.minusHours(1), "28.0"),
                    temperatureAlert(UTC_TO.minusHours(2), "27.5"),
                    temperatureAlert(UTC_TO.minusHours(3), "27.0"),
                    temperatureAlert(UTC_TO.minusHours(4), "26.5"),
                    temperatureAlert(UTC_TO.minusHours(20), "26.2"));

            GraphContext.AlertFlow flow = flowOf();

            assertThat(flow.total()).as("5건을 다 센다").isEqualTo(5);
            assertThat(flow.recent()).hasSize(3);
            assertThat(flow.first().at()).as("가장 오래된 것이 첫 전이다").isEqualTo("08-02 18:00");
            assertThat(flow.recent()).extracting(GraphContext.AlertNote::at)
                    .containsExactly("08-03 11:00", "08-03 12:00", "08-03 13:00");
        }

        @Test
        @DisplayName("🔴 등급별 횟수를 위험한 것부터 센다 — 0인 등급은 담지 않는다")
        void stageCountsAreOrderedAndSparse() {
            givenNoLivestock();
            givenAlerts(
                    stagedAlert(Stage.DANGER, UTC_TO.minusHours(1)),
                    stagedAlert(Stage.NORMAL, UTC_TO.minusHours(2)),
                    stagedAlert(Stage.DANGER, UTC_TO.minusHours(3)),
                    stagedAlert(Stage.CAUTION, UTC_TO.minusHours(4)));

            assertThat(flowOf().stageCounts())
                    .containsExactly(entry("위험", 2), entry("주의", 1), entry("정상 복귀", 1));
        }

        @Test
        @DisplayName("회복 전이를 걸러내지 않는다 — 돌아왔다는 것이 흐름에서 가장 중요한 정보다")
        void keepsRecoveryTransitions() {
            givenNoLivestock();
            givenAlerts(stagedAlert(Stage.NORMAL, UTC_TO.minusHours(1)));

            assertThat(flowOf().stageCounts()).containsEntry("정상 복귀", 1);
        }

        @Test
        @DisplayName("전이가 없으면 흐름 자체가 null 이다 — 지시문이 원인을 묻지 않는 조건이다")
        void noTransitionsMeansNullFlow() {
            givenNoLivestock();
            givenNoAlerts();

            GraphContext context = build(GraphMetric.TEMPERATURE, continuousSummary(1440), history());

            assertThat(context.alerts()).isNull();
            assertThat(context.hasAlerts()).isFalse();
        }

        @Test
        @DisplayName("🔴 등급형 알림에는 측정값을 싣지 않는다 — 서수 2.0 을 농도로 읽는다")
        void levelAlertHasNoValue() {
            givenNoLivestock();
            givenAlerts(Alert.waterQuality(TANK_ID, SensorType.AMMONIA,
                    Severity.WARNING, Stage.WARNING, null, "암모니아 경고",
                    UTC_TO.minusHours(3), new BigDecimal("2"), UTC_TO.minusHours(3)));

            GraphContext.AlertNote note = build(GraphMetric.AMMONIA,
                    ammoniaSummary(AmmoniaLevel.ALARM, 1), levelHistory()).alerts().recent().get(0);

            assertThat(note.value()).isNull();
            assertThat(note.stage()).isEqualTo("경고");
        }

        @Test
        @DisplayName("🔴 활동량은 등급 변화 알림을 조회하지 않는다 — alert.sensor_type 에 대응값이 없다")
        void activityDoesNotQueryAlerts() {
            givenNoLivestock();

            GraphSummaryResponse summary = GraphSummaryResponse.continuous(TANK_ID,
                    GraphMetric.ACTIVITY, UTC_TO.minusHours(24), UTC_TO, 161,
                    new BigDecimal("9"), new BigDecimal("4"), new BigDecimal("0"), UTC_TO);

            assertThat(build(GraphMetric.ACTIVITY, summary, history()).alerts()).isNull();

            // 🔴 verifyNoInteractions 를 쓰지 않는다 (S15P11E205-274). 활동량은 같은 저장소에서
            //    <b>급여 기록</b>을 읽으므로 상호작용 자체는 있다. 여기서 막아야 하는 것은
            //    센서 타입으로 등급 전이를 찾는 조회이고, 그것만 짚어야 급여 연동이 이 테스트를
            //    깨지 않는다.
            verify(alertRepository, never())
                    .findTop200ByTankIdAndSensorTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
                            anyLong(), any(), any(), any());
        }
    }

    // =================================================================
    // 급여 (S15P11E205-274)
    // =================================================================

    @Nested
    @DisplayName("급여 절")
    class 급여절 {

        @Test
        @DisplayName("🔴 수온·pH 에는 싣지 않는다 — 인과가 없는데 실으면 모델이 억지 인과를 만든다")
        void notCarriedOnUnrelatedMetrics() {
            givenNoLivestock();
            givenNoAlerts();

            assertThat(build(GraphMetric.TEMPERATURE, continuousSummary(1440), history()).feeding())
                    .isNull();
            verify(alertRepository, never())
                    .findTop50ByTankIdAndAlertTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
                            anyLong(), any(), any(), any());
        }

        @Test
        @DisplayName("암모니아·활동량은 급여를 조회한다 — 사료 과다와 활동 변화가 여기서 설명된다")
        void carriedOnAmmoniaAndActivity() {
            givenNoLivestock();
            givenNoAlerts();
            givenFeedings(fedAlert(UTC_TO.minusHours(3), true));

            assertThat(build(GraphMetric.AMMONIA, ammoniaSummary(AmmoniaLevel.ALERT, 2),
                    levelHistory()).feeding()).isNotNull();
        }

        @Test
        @DisplayName("🔴 기록이 없으면 null 이다 — 예약만으로 절을 만들면 없는 누락을 보고한다")
        void noRecordsMeansNull() {
            givenNoLivestock();
            givenNoAlerts();
            givenFeedings();

            assertThat(build(GraphMetric.AMMONIA, ammoniaSummary(AmmoniaLevel.SAFE, 0),
                    levelHistory()).feeding()).isNull();
        }

        @Test
        @DisplayName("오래된 순으로 되돌리고 시각을 KST 로 준다 — 조회는 최신순이다")
        void ordersOldestFirstInKst() {
            givenNoLivestock();
            givenNoAlerts();
            // 최신순으로 넘긴다(조회 계약이 DESC 다).
            givenFeedings(
                    fedAlert(LocalDateTime.of(2026, 8, 3, 0, 15), true),
                    fedAlert(LocalDateTime.of(2026, 8, 2, 19, 12), true));

            GraphContext.Feeding feeding = feedingOf();

            assertThat(feeding.events()).extracting(GraphContext.Feeding.Event::at)
                    .containsExactly("08-03 04:12", "08-03 09:15");
        }

        @Test
        @DisplayName("🔴 실패한 급여를 stage 로 가른다 — 문구로 판단하면 알림 개편에서 조용히 깨진다")
        void failureComesFromStage() {
            givenNoLivestock();
            givenNoAlerts();
            givenFeedings(fedAlert(UTC_TO.minusHours(2), false));

            assertThat(feedingOf().events())
                    .extracting(GraphContext.Feeding.Event::success)
                    .containsExactly(false);
        }

        @Test
        @DisplayName("예약 시각과 자동 급여 여부를 함께 준다 — 꺼져 있으면 그 시각에 급여가 없다")
        void carriesScheduleAndAutoFlag() {
            givenNoLivestock();
            givenNoAlerts();
            givenFeedings(fedAlert(UTC_TO.minusHours(2), true));
            when(feedingSettingRepository.find(anyLong())).thenReturn(Optional.of(
                    new FeedingSettings(LocalTime.of(9, 30), new BigDecimal("1.50"), false)));

            GraphContext.Feeding feeding = feedingOf();

            // 🔴 feed_time 은 한국 시간 벽시계다. 여기서 또 KST 로 옮기면 9시간 밀린다.
            assertThat(feeding.schedule()).containsExactly("09:30");
            assertThat(feeding.autoOn()).isFalse();
        }

        @Test
        @DisplayName("급여 설정 행이 없으면 예약은 비고 자동 여부는 null 이다 — 꺼졌다고 단정하지 않는다")
        void missingSettingsIsUnknown() {
            givenNoLivestock();
            givenNoAlerts();
            givenFeedings(fedAlert(UTC_TO.minusHours(2), true));

            GraphContext.Feeding feeding = feedingOf();

            assertThat(feeding.schedule()).isEmpty();
            assertThat(feeding.autoOn()).isNull();
        }

        @Test
        @DisplayName("🔴 기록이 많으면 최근 것을 남긴다 — 앞쪽을 남기면 하루의 절반만 보여준다")
        void keepsMostRecentWhenOverLimit() {
            givenNoLivestock();
            givenNoAlerts();

            // 8건을 최신순으로 넘긴다. 상한이 6이라 가장 오래된 두 건이 잘려야 한다.
            Alert[] many = new Alert[8];
            for (int i = 0; i < 8; i++) {
                many[i] = fedAlert(UTC_TO.minusHours(i + 1L), true);
            }
            givenFeedings(many);

            assertThat(feedingOf().events()).hasSize(6)
                    // 가장 최근(1시간 전 = 13:00 KST)이 남아 있어야 한다.
                    .last().extracting(GraphContext.Feeding.Event::at).isEqualTo("08-03 13:00");
        }
    }

    // ---------------------------------------------------------------- 픽스처

    private GraphContext build(GraphMetric metric, GraphSummaryResponse summary,
                              GraphHistoryResponse history) {
        return factory.build(TANK_ID, metric, GraphInterval.HOUR, summary, history);
    }

    private GraphContext.Feeding feedingOf() {
        return build(GraphMetric.AMMONIA, ammoniaSummary(AmmoniaLevel.ALERT, 2), levelHistory())
                .feeding();
    }

    /** 최신순으로 넘긴다 — 조회 계약이 DESC 다. 조립부가 뒤집는지 검증하려면 이 순서여야 한다. */
    private void givenFeedings(Alert... alerts) {
        when(alertRepository.findTop50ByTankIdAndAlertTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
                anyLong(), any(), any(), any())).thenReturn(List.of(alerts));
    }

    /** {@code FeederInboundService} 가 만드는 것과 같은 모양의 급여 알림. */
    private static Alert fedAlert(LocalDateTime triggeredAt, boolean success) {
        return Alert.feeding(TANK_ID,
                success ? Severity.INFO : Severity.WARNING,
                success ? Stage.NORMAL : Stage.CAUTION,
                success ? "사료를 급여했어요." : "급여가 정상적으로 끝나지 않았어요.",
                triggeredAt);
    }

    private void givenNoLivestock() {
        when(livestockRepository.findByTankId(anyLong(), any())).thenReturn(List.of());
    }

    private void givenLivestock(MarineSpecies... species) {
        List<TankLivestock> livestock = java.util.Arrays.stream(species)
                .map(s -> TankLivestock.builder().tankId(TANK_ID).species(s).quantity(2).build())
                .toList();
        when(livestockRepository.findByTankId(anyLong(), any())).thenReturn(livestock);
    }

    private void givenNoAlerts() {
        when(alertRepository.findTop200ByTankIdAndSensorTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
                anyLong(), any(), any(), any())).thenReturn(List.of());
    }

    private static MarineSpecies species(String name, String tempMin, String tempMax,
                                         String phMin, String phMax) {
        return MarineSpecies.builder()
                .commonName(name)
                .tempMin(new BigDecimal(tempMin)).tempMax(new BigDecimal(tempMax))
                .phMin(new BigDecimal(phMin)).phMax(new BigDecimal(phMax))
                .aggression(Aggression.PEACEFUL)
                .careNote("수질 변화에 비교적 강합니다.")
                .build();
    }

    /** 최신순으로 넘긴다 — 조회 계약이 DESC 다. 조립부가 뒤집는지 검증하려면 이 순서여야 한다. */
    private void givenAlerts(Alert... alerts) {
        when(alertRepository.findTop200ByTankIdAndSensorTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
                anyLong(), any(), any(), any())).thenReturn(List.of(alerts));
    }

    private GraphContext.AlertFlow flowOf() {
        return build(GraphMetric.TEMPERATURE, continuousSummary(1440), history()).alerts();
    }

    private static Alert stagedAlert(Stage stage, LocalDateTime triggeredAt) {
        return Alert.waterQuality(TANK_ID, SensorType.TEMPERATURE, Severity.WARNING, stage,
                stage == Stage.NORMAL ? null : AlertDirection.UP, "수온", triggeredAt,
                new BigDecimal("26.5"), triggeredAt);
    }

    private static Alert temperatureAlert(LocalDateTime triggeredAt, String value) {
        return Alert.waterQuality(TANK_ID, SensorType.TEMPERATURE, Severity.WARNING,
                Stage.CAUTION, AlertDirection.UP, "수온 주의", triggeredAt,
                new BigDecimal(value), triggeredAt);
    }

    private static GraphSummaryResponse continuousSummary(long sampleCount) {
        return GraphSummaryResponse.continuous(TANK_ID, GraphMetric.TEMPERATURE,
                UTC_TO.minusHours(24), UTC_TO, sampleCount,
                new BigDecimal("26.8"), new BigDecimal("25.9"), new BigDecimal("25.1"), UTC_TO);
    }

    private static GraphSummaryResponse ammoniaSummary(AmmoniaLevel worst, Integer abnormalCount) {
        return GraphSummaryResponse.ammonia(TANK_ID, UTC_TO.minusHours(24), UTC_TO, 20,
                worst, abnormalCount, UTC_TO);
    }

    private static GraphHistoryResponse history() {
        return GraphHistoryResponse.of(TANK_ID, GraphMetric.TEMPERATURE, GraphInterval.HOUR,
                UTC_TO.minusHours(10), UTC_TO, false,
                List.of(GraphHistoryResponse.Point.continuous(UTC_TO.minusHours(1),
                        new BigDecimal("25.4"), new BigDecimal("25.1"),
                        new BigDecimal("25.9"), 720)));
    }

    private static GraphHistoryResponse levelHistory() {
        return GraphHistoryResponse.of(TANK_ID, GraphMetric.AMMONIA, GraphInterval.HOUR,
                UTC_TO.minusHours(10), UTC_TO, false,
                List.of(GraphHistoryResponse.Point.level(UTC_TO.minusHours(1),
                        AmmoniaLevel.ALERT, 20)));
    }
}
