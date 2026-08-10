package com.smartfishtank.graph.service;

import com.smartfishtank.alert.service.TankAccessGuard;
import com.smartfishtank.graph.domain.Aggregate;
import com.smartfishtank.graph.domain.BucketAggregate;
import com.smartfishtank.graph.domain.BucketLevel;
import com.smartfishtank.graph.domain.RollupHorizon;
import com.smartfishtank.graph.dto.GraphHistoryResponse;
import com.smartfishtank.graph.dto.GraphInterval;
import com.smartfishtank.graph.dto.GraphMetric;
import com.smartfishtank.graph.dto.GraphSummaryResponse;
import com.smartfishtank.graph.repository.SensorGraphRepository;
import com.smartfishtank.graph.repository.VisionActivityRepository;
import com.smartfishtank.sensor.entity.AmmoniaLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 그래프 화면({@code S15P11E205-227})이 쓰는 조회 두 개.
 *
 * <p>-228 이 조회 계층과 롤업 배치를 만들었지만 HTTP 경로가 없어 그 코드가 프로덕션에서
 * 한 번도 불리지 않는 상태였다. 이 클래스가 그 사이를 잇는다.
 *
 * <h2>요약과 본문은 창이 다르다 — 섞으면 안 된다</h2>
 *
 * <pre>
 * 요약 /graph/summary   언제나 현재 시각 기준 24시간. 화면의 시간/일 토글과 <b>무관</b>하다.
 * 본문 /graph/history   토글에 대응하는 버킷 N칸. 커서로 과거를 더 받는다.
 * </pre>
 *
 * 그래서 {@link #getSummary} 는 {@link GraphInterval} 을 <b>인자로 받지도 않는다.</b>
 * 받으면 언젠가 반드시 창 계산에 쓰이고, 그 순간 "토글을 바꿨더니 최고 수온이 변한다" 가 된다.
 *
 * <h2>🔴 원본이냐 롤업이냐 — 이 작업의 핵심 판단</h2>
 *
 * 경계는 {@link RollupHorizon} 한 곳에서만 정한다. 요지는 <b>직전 정시가 아니라 그보다
 * 한 시간 더 앞</b>이라는 것이다. 롤업 배치가 매시 5분에 돌기 때문에 정시 직후에는
 * 직전 버킷이 아직 롤업에 없고, 그것을 롤업에서 읽으면 그래프에 구멍이 뚫린다.
 * 근거 전문은 그 클래스의 javadoc 에 있다.
 *
 * <p><b>암모니아 요약만 이 규칙에서 빠진다.</b> 정상 이탈 횟수({@code countAmmoniaRisingEdges})는
 * 1시간 롤업이 버킷당 max 만 남기는 탓에 <b>구조적으로 원본을 요구한다</b>. 어차피 같은
 * 24시간을 원본으로 훑으므로 통계도 그 스캔에서 같이 받는다 — 롤업을 끼우면 쿼리만 늘고
 * 얻는 것이 없다.
 *
 * <h2>빈 구간은 0 이 아니라 없음이다</h2>
 *
 * {@link Aggregate#EMPTY} 는 {@code count} 만 0 이고 평균·최소·최대가 {@code null} 이다.
 * 그 {@code null} 을 응답까지 그대로 흘린다. 0 으로 채우면 pH 카드에 0 이 떠서
 * <b>산성 폭주로 읽힌다.</b> 지금 pH·암모니아·활동량이 실제로 0건이라 이 경로가 기본값이다.
 *
 * <p><b>시각을 인자로 받는 오버로드</b>가 있는 이유는 {@code SensorRollupService} 와 같다 —
 * 시계를 목킹하지 않고 컨테이너 없이 단위 테스트하기 위해서다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GraphQueryService {

    /**
     * 요약 창. <b>화면 토글과 무관한 고정값이다.</b>
     * {@link GraphInterval} 에서 끌어 쓰지 마라 — 그러면 토글이 통계를 바꾼다.
     */
    private static final Duration SUMMARY_WINDOW = Duration.ofHours(24);

    /** 한 화면이 10칸이라는 {@link GraphHistoryResponse} 의 전제와 같은 값이다. */
    private static final int DEFAULT_SIZE = 10;

    /**
     * {@code size} 보정 범위.
     *
     * <p>범위를 벗어난 값에 400 을 주지 않고 보정한다 — {@code AlertQueryController} 와 같은 판단이다.
     * 그래프는 <b>안 보이는 것이 가장 나쁘다.</b> 특히 {@code size=0} 은 창을 없애 언제나
     * 빈 그래프를 만드는데, 그것을 그대로 돌려주면 FE 는 "데이터가 없다" 로 읽는다.
     *
     * <p>상한을 두는 이유는 한 번의 요청이 롤업을 몇 년치 긁는 것을 막기 위해서다.
     * 일 단위 100칸이면 100일이고, 그것을 1시간 조각으로 접으면 2,400행이라 아직 가볍다.
     */
    private static final int MIN_SIZE = 1;
    private static final int MAX_SIZE = 100;

    private final SensorGraphRepository sensorGraphRepository;
    private final VisionActivityRepository visionActivityRepository;

    /**
     * 어항 접근 권한. {@code alert} 패키지에 있는 것이 어색하지만 {@code ActuatorQueryService} 와
     * 같은 이유로 그대로 쓴다 — 404/403 의 의미가 한 곳에 모여 있는 이점이 크고,
     * 옮기면 그 위에 쌓고 있는 다른 브랜치가 깨진다.
     *
     * <p>🔴 <b>보안 체인이 지켜주지 않는다.</b> {@code SecurityConfig.PUBLIC_PATHS} 에
     * {@code "/api/v1/tanks/**"} 가 이미 열려 있어(-58 전까지의 임시 상태) 인가는 여기서 직접 한다.
     */
    private final TankAccessGuard tankAccessGuard;

    /**
     * 파티션 프루닝용 {@code measured_at} 하한을 얼마나 당길지. <b>적재 쪽과 같은 프로퍼티를 쓴다</b> —
     * 여유폭이 두 곳에 따로 있으면 한쪽만 바뀌어 경계 행이 조용히 어긋난다.
     */
    @Value("${sensor.rollup.pruning-margin-days:1}")
    private long pruningMarginDays;

    // =====================================================================
    // 요약
    // =====================================================================

    /** @throws com.smartfishtank.common.exception.BusinessException 어항이 없으면 404, 구성원이 아니면 403 */
    @Transactional(readOnly = true)
    public GraphSummaryResponse getSummary(long tankId, long userId, GraphMetric metric) {
        return getSummary(tankId, userId, metric, LocalDateTime.now(ZoneOffset.UTC));
    }

    /** 테스트가 시계를 고정하려고 쓰는 오버로드. 프로덕션 호출부는 위의 것을 쓴다. */
    GraphSummaryResponse getSummary(long tankId, long userId, GraphMetric metric, LocalDateTime now) {
        tankAccessGuard.verifyMember(tankId, userId);

        LocalDateTime from = now.minus(SUMMARY_WINDOW);

        if (metric.source() == GraphMetric.Source.VISION_RESULT) {
            return activitySummary(tankId, metric, from, now);
        }
        if (metric.isLevel()) {
            return ammoniaSummary(tankId, from, now);
        }
        if (metric.isStep()) {
            return stepSummary(tankId, metric, from, now);
        }
        return continuousSummary(tankId, metric, from, now);
    }

    private GraphSummaryResponse continuousSummary(long tankId, GraphMetric metric,
                                                   LocalDateTime from, LocalDateTime to) {
        String sensorType = metric.sensorType().name();
        Aggregate window = aggregateWindow(tankId, sensorType, from, to);

        return GraphSummaryResponse.continuous(tankId, metric, from, to, window.count(),
                window.max(), window.average(), window.min(),
                sensorGraphRepository.findLastReceivedAt(tankId, sensorType));
    }

    /**
     * 계단형(염도) 요약. <b>집계 경로는 연속형과 똑같고 평균만 안 싣는다.</b>
     *
     * <p>쿼리를 따로 만들지 않는 이유 — {@link Aggregate} 가 이미 min·max·count 를 들고 있고
     * 롤업 조각과 원본 조각을 합치는 규칙({@link #aggregateWindow})도 그대로 맞다.
     * min·max 는 결합법칙을 만족하므로 조각을 어떤 순서로 합쳐도 정확하다.
     * <b>버리는 것은 평균 하나뿐이고, 그 이유는 {@code GraphSummaryResponse.step} 에 있다.</b>
     */
    private GraphSummaryResponse stepSummary(long tankId, GraphMetric metric,
                                             LocalDateTime from, LocalDateTime to) {
        String sensorType = metric.sensorType().name();
        Aggregate window = aggregateWindow(tankId, sensorType, from, to);

        return GraphSummaryResponse.step(tankId, metric, from, to, window.count(),
                window.max(), window.min(),
                sensorGraphRepository.findLastReceivedAt(tankId, sensorType));
    }

    /**
     * 암모니아 요약. <b>원본만 읽는다</b> — 이유는 클래스 javadoc 참조.
     *
     * <p>최악 등급을 {@code aggregateRaw} 의 {@code max} 에서 가져온다.
     * {@link AmmoniaLevel} 의 서수가 위험도 오름차순이라 수치 최댓값이 곧 최악 등급이고,
     * 같은 스캔에서 표본 수까지 나오므로 쿼리가 하나 줄어든다.
     */
    private GraphSummaryResponse ammoniaSummary(long tankId, LocalDateTime from, LocalDateTime to) {
        String sensorType = GraphMetric.AMMONIA.sensorType().name();
        LocalDateTime prunedFrom = prunedFrom(from);

        Aggregate window = sensorGraphRepository.aggregateRaw(tankId, sensorType, from, to, prunedFrom);
        Integer abnormalCount =
                sensorGraphRepository.countAmmoniaRisingEdges(tankId, sensorType, from, to, prunedFrom);

        return GraphSummaryResponse.ammonia(tankId, from, to, window.count(),
                toLevel(window.max()), abnormalCount,
                sensorGraphRepository.findLastReceivedAt(tankId, sensorType));
    }

    /**
     * 활동량 요약. 소스가 {@code vision_result} 라 롤업도 프루닝도 없다.
     *
     * <p>롤업 테이블의 {@code sensor_type} ENUM 에 {@code ACTIVITY} 가 없어 구조적으로
     * 롤업에 들어갈 수 없다. 대신 Jetson 시계는 정확해 {@code detected_at} 을 그대로 쓴다.
     */
    private GraphSummaryResponse activitySummary(long tankId, GraphMetric metric,
                                                 LocalDateTime from, LocalDateTime to) {
        Aggregate window = visionActivityRepository.aggregate(tankId, from, to);

        return GraphSummaryResponse.continuous(tankId, metric, from, to, window.count(),
                window.max(), window.average(), window.min(),
                visionActivityRepository.findLastDetectedAt(tankId));
    }

    /**
     * 24시간 창을 <b>롤업 한 덩어리 + 잘린 양 끝</b>으로 나눠 합친다.
     *
     * <p>{@link Aggregate} 가 평균이 아니라 합을 들고 다녀 {@link Aggregate#merge} 가
     * 결합법칙을 만족한다. 그래서 조각을 어떤 순서로 합치든 가중평균이 정확히 나온다.
     *
     * <p>롤업이 맡을 구간이 없으면(창이 통째로 최근이거나 24시간이 한 시간 격자에 안 걸리면)
     * <b>원본 한 번으로 끝낸다.</b> 빈 구간을 쿼리로 보내지 않는다.
     */
    private Aggregate aggregateWindow(long tankId, String sensorType,
                                      LocalDateTime from, LocalDateTime to) {
        RollupHorizon horizon = RollupHorizon.at(to);
        LocalDateTime rollupFrom = ceilToHour(from);
        LocalDateTime rollupTo = horizon.rollupEndWithin(to);

        if (!horizon.hasRollupPortion(from) || !rollupFrom.isBefore(rollupTo)) {
            return sensorGraphRepository.aggregateRaw(tankId, sensorType, from, to, prunedFrom(from));
        }

        Aggregate merged = sensorGraphRepository.aggregateRollup(tankId, sensorType, rollupFrom, rollupTo);

        // 창의 시작이 정시가 아니라 잘린 앞 조각
        if (from.isBefore(rollupFrom)) {
            merged = merged.merge(
                    sensorGraphRepository.aggregateRaw(tankId, sensorType, from, rollupFrom, prunedFrom(from)));
        }
        // 롤업이 아직 못 따라온 최근 조각 + 진행 중인 버킷
        if (rollupTo.isBefore(to)) {
            merged = merged.merge(
                    sensorGraphRepository.aggregateRaw(tankId, sensorType, rollupTo, to, prunedFrom(rollupTo)));
        }
        return merged;
    }

    // =====================================================================
    // 본문
    // =====================================================================

    /** @throws com.smartfishtank.common.exception.BusinessException 어항이 없으면 404, 구성원이 아니면 403 */
    @Transactional(readOnly = true)
    public GraphHistoryResponse getHistory(long tankId, long userId, GraphMetric metric,
                                           GraphInterval interval, LocalDateTime cursor, Integer size) {
        return getHistory(tankId, userId, metric, interval, cursor, size, LocalDateTime.now(ZoneOffset.UTC));
    }

    /**
     * 테스트가 시계를 고정하려고 쓰는 오버로드.
     *
     * <p>🔴 <b>창은 데이터가 아니라 시간 격자에서 나온다.</b> {@code from} 은 언제나
     * {@code cursor − size × interval} 이다. 응답 데이터에서 커서를 뽑으면 10시간이 통째로 빈
     * 구간에서 "가장 오래된 점" 이 없어 <b>페이징이 영구히 막힌다.</b> 지금 4개 지표 중 3개가
     * 실제로 그 상태라 예외가 아니라 기본 동작이다.
     */
    GraphHistoryResponse getHistory(long tankId, long userId, GraphMetric metric,
                                    GraphInterval interval, LocalDateTime cursor, Integer size,
                                    LocalDateTime now) {
        tankAccessGuard.verifyMember(tankId, userId);

        int pageSize = clampSize(size);
        LocalDateTime to = topOfWindow(interval, cursor, now);
        LocalDateTime from = to.minus(interval.step().multipliedBy(pageSize));

        List<GraphHistoryResponse.Point> points = metric.isLevel()
                ? levelPoints(tankId, metric, interval, from, to, now)
                : continuousPoints(tankId, metric, interval, from, to, now);

        return GraphHistoryResponse.of(tankId, metric, interval, from, to,
                existsOlderThan(tankId, metric, from), points);
    }

    /**
     * 이 페이지 창의 배타 상한.
     *
     * <p>커서가 없으면 <b>진행 중인 버킷까지 포함</b>한다 — 화면 오른쪽 끝 라벨이 "지금"·"오늘" 이라
     * 사용자는 현재 칸이 보이기를 기대한다. 그래서 절삭한 값이 아니라 거기에 한 칸을 더한 값이다.
     *
     * <p>커서가 있으면 <b>격자에 맞춘다.</b> 우리가 준 {@code nextCursor} 는 이미 정렬돼 있지만,
     * 클라이언트가 어긋난 값을 보내도 x축이 밀리지 않아야 한다.
     */
    private LocalDateTime topOfWindow(GraphInterval interval, LocalDateTime cursor, LocalDateTime now) {
        if (cursor != null) {
            return interval.truncate(cursor);
        }
        return interval.truncate(now).plus(interval.step());
    }

    /**
     * 연속형·계단형 칸들. 1시간 조각을 받아 <b>자바에서</b> 요청한 간격으로 접는다.
     *
     * <p>둘이 같은 메서드인 이유 — <b>접는 방식이 같다.</b> 차이는 마지막에 어느 칸을 싣는지
     * 하나뿐이다(계단형은 {@code avg} 를 버린다). 접는 코드를 복사하면 롤업 경계 규칙이
     * 두 벌이 되고, 이음매에서 칸이 어긋나는 사고는 한쪽만 고쳐서 생긴다.
     *
     * <p>{@code TreeMap} 이라 결과가 자동으로 버킷 시각 오름차순이다 — 원본 조각과 롤업 조각이
     * 섞여 들어와도 순서가 흔들리지 않는다.
     *
     * <p>빈 버킷은 애초에 행이 없어 여기 나타나지 않는다. 격자를 만들어 채우지 마라 —
     * 구멍을 0 으로 채우면 "수온이 0도로 떨어졌다" 로 보인다.
     */
    private List<GraphHistoryResponse.Point> continuousPoints(long tankId, GraphMetric metric,
                                                              GraphInterval interval,
                                                              LocalDateTime from, LocalDateTime to,
                                                              LocalDateTime now) {
        List<BucketAggregate> rows = metric.source() == GraphMetric.Source.VISION_RESULT
                ? visionActivityRepository.listHourBuckets(tankId, from, to)
                : sensorHourBuckets(tankId, metric.sensorType().name(), from, to, now);

        Map<LocalDateTime, Aggregate> folded = new TreeMap<>();
        for (BucketAggregate row : rows) {
            folded.merge(interval.truncate(row.bucketStart()), row.aggregate(), Aggregate::merge);
        }

        List<GraphHistoryResponse.Point> points = new ArrayList<>(folded.size());
        folded.forEach((bucketStart, aggregate) -> {
            if (aggregate.isEmpty()) {
                return;
            }
            points.add(metric.isStep()
                    // 계단형은 평균을 싣지 않는다 — 관측된 적 없는 중간값이다(Point.step).
                    ? GraphHistoryResponse.Point.step(bucketStart,
                            aggregate.min(), aggregate.max(), aggregate.count())
                    : GraphHistoryResponse.Point.continuous(bucketStart,
                            aggregate.average(), aggregate.min(), aggregate.max(), aggregate.count()));
        });
        return points;
    }

    /**
     * 등급형(암모니아) 칸들. 접는 방식이 연속형과 다르다 — <b>평균이 아니라 최댓값</b>이다.
     *
     * <p>최댓값도 결합법칙을 만족하므로 1시간 조각을 하루로 접을 때 최댓값끼리 다시 최댓값을
     * 취하면 된다. 표본 수만 더한다.
     */
    private List<GraphHistoryResponse.Point> levelPoints(long tankId, GraphMetric metric,
                                                         GraphInterval interval,
                                                         LocalDateTime from, LocalDateTime to,
                                                         LocalDateTime now) {
        Map<LocalDateTime, BucketLevel> folded = new TreeMap<>();
        for (BucketLevel row : sensorHourLevels(tankId, metric.sensorType().name(), from, to, now)) {
            if (row.maxValue() == null) {
                continue;   // 등급이 없는 버킷은 칸을 만들지 않는다. null 을 등급 자리에 넣지 않는다.
            }
            LocalDateTime bucketStart = interval.truncate(row.bucketStart());
            folded.merge(bucketStart, new BucketLevel(bucketStart, row.maxValue(), row.count()),
                    (kept, incoming) -> new BucketLevel(bucketStart,
                            kept.maxValue().max(incoming.maxValue()),
                            kept.count() + incoming.count()));
        }

        List<GraphHistoryResponse.Point> points = new ArrayList<>(folded.size());
        folded.forEach((bucketStart, level) -> points.add(
                GraphHistoryResponse.Point.level(bucketStart, toLevel(level.maxValue()), level.count())));
        return points;
    }

    /** {@code sensor_reading} 계열의 1시간 조각을 롤업·원본에서 나눠 모은다. 경계는 {@link RollupHorizon}. */
    private List<BucketAggregate> sensorHourBuckets(long tankId, String sensorType,
                                                    LocalDateTime from, LocalDateTime to,
                                                    LocalDateTime now) {
        RollupHorizon horizon = RollupHorizon.at(now);
        if (!horizon.hasRollupPortion(from)) {
            return sensorGraphRepository.listRawHourBuckets(tankId, sensorType, from, to, prunedFrom(from));
        }

        LocalDateTime rollupTo = horizon.rollupEndWithin(to);
        List<BucketAggregate> rows = new ArrayList<>(
                sensorGraphRepository.listRollupHourBuckets(tankId, sensorType, from, rollupTo));
        if (rollupTo.isBefore(to)) {
            rows.addAll(sensorGraphRepository.listRawHourBuckets(
                    tankId, sensorType, rollupTo, to, prunedFrom(rollupTo)));
        }
        return rows;
    }

    /** 등급판 {@link #sensorHourBuckets}. 경계 규칙이 같아야 이음매에서 칸이 어긋나지 않는다. */
    private List<BucketLevel> sensorHourLevels(long tankId, String sensorType,
                                               LocalDateTime from, LocalDateTime to,
                                               LocalDateTime now) {
        RollupHorizon horizon = RollupHorizon.at(now);
        if (!horizon.hasRollupPortion(from)) {
            return sensorGraphRepository.listRawHourLevels(tankId, sensorType, from, to, prunedFrom(from));
        }

        LocalDateTime rollupTo = horizon.rollupEndWithin(to);
        List<BucketLevel> rows = new ArrayList<>(
                sensorGraphRepository.listRollupHourLevels(tankId, sensorType, from, rollupTo));
        if (rollupTo.isBefore(to)) {
            rows.addAll(sensorGraphRepository.listRawHourLevels(
                    tankId, sensorType, rollupTo, to, prunedFrom(rollupTo)));
        }
        return rows;
    }

    /**
     * 이 창보다 과거에 행이 있는가.
     *
     * <p>🔴 <b>이게 없으면 죽은 센서에서 무한 스와이프가 난다.</b> 커서가 시간 격자를 따라가므로
     * 데이터가 영영 없는 지표에서도 빈 페이지가 끝없이 나온다.
     */
    private boolean existsOlderThan(long tankId, GraphMetric metric, LocalDateTime from) {
        return metric.source() == GraphMetric.Source.VISION_RESULT
                ? visionActivityRepository.existsOlderThan(tankId, from)
                : sensorGraphRepository.existsOlderThan(tankId, metric.sensorType().name(), from);
    }

    // =====================================================================
    // 잔손질
    // =====================================================================

    private int clampSize(Integer size) {
        if (size == null) {
            return DEFAULT_SIZE;
        }
        return Math.min(MAX_SIZE, Math.max(MIN_SIZE, size));
    }

    /** 정시로 올림. 이미 정시면 그대로다. 창의 잘린 앞 조각을 가르는 데 쓴다. */
    private static LocalDateTime ceilToHour(LocalDateTime time) {
        LocalDateTime floor = time.truncatedTo(ChronoUnit.HOURS);
        return floor.equals(time) ? time : floor.plusHours(1);
    }

    private LocalDateTime prunedFrom(LocalDateTime from) {
        return from.minusDays(pruningMarginDays);
    }

    /**
     * {@code sensor_reading.value} 의 서수를 등급으로 되돌린다.
     *
     * <p>{@code null} 이면 {@code null} 이다 — <b>표본이 없다는 사실을 등급으로 표현하지 않는다.</b>
     *
     * <p>모르는 서수가 오면 예외 대신 {@code null} 과 경고 로그다. HW 가 등급을 하나 추가했다는
     * 이유로 그래프 전체가 500 이 되면 안 된다({@link AmmoniaLevel#parse} 와 같은 판단).
     */
    private AmmoniaLevel toLevel(BigDecimal value) {
        if (value == null) {
            return null;
        }
        int ordinal = value.setScale(0, RoundingMode.HALF_UP).intValue();
        for (AmmoniaLevel level : AmmoniaLevel.values()) {
            if (level.level() == ordinal) {
                return level;
            }
        }
        log.warn("[graph] 모르는 암모니아 서수 value={} — AmmoniaLevel 에 없는 값이다", value);
        return null;
    }
}
