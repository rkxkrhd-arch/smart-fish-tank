package com.smartfishtank.ai.service;

import com.smartfishtank.ai.prompt.GraphContext.Profile;
import com.smartfishtank.ai.prompt.GraphContext.Profile.Swing;
import com.smartfishtank.ai.prompt.PromptUnits;
import com.smartfishtank.ai.entity.BehaviorLevel;
import com.smartfishtank.graph.domain.BucketAggregate;
import com.smartfishtank.graph.domain.OutsideDwell;
import com.smartfishtank.graph.domain.RawProfile;
import com.smartfishtank.graph.domain.StateDwell;
import com.smartfishtank.graph.dto.GraphMetric;
import com.smartfishtank.graph.repository.SensorGraphRepository;
import com.smartfishtank.graph.repository.VisionActivityRepository;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.sensor.entity.AmmoniaLevel;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 원본 24시간을 훑어 {@link Profile} 하나를 만든다. {@code S15P11E205-274}.
 *
 * <h2>🔴 이 클래스가 "원본을 다 넘긴다" 의 구현이다</h2>
 *
 * 사용자 요구는 "{@code sensor_reading} 의 24시간 값을 다 들고 가서 분석해 달라" 였다.
 * 읽는 범위는 그대로 지킨다 — <b>세는 주체만 SQL 이다.</b> 프롬프트에 원본을 실을 수 없는
 * 이유(17,280행 ≈ 26만 토큰 · 컨텍스트 128k · 타임아웃 8초 · 모델이 목록에서 통계를 못 뽑음)는
 * {@code RawProfile} javadoc 에 정리돼 있다.
 *
 * <h2>{@link GraphAiContextFactory} 와 나눈 이유</h2>
 *
 * <pre>
 * GraphAiContextFactory   이미 만들어진 조회 결과를 <b>옮겨 담는다</b>. 새 SQL 을 쓰지 않는 것이 규율이다
 * GraphProfileFactory     원본을 <b>새로 훑는다</b>. 화면에 없는 숫자를 만드는 유일한 자리다
 * </pre>
 *
 * 합치면 그 규율이 흐려진다 — "새 SQL 을 쓰지 않는다" 는 말이 한 클래스 안에서 반은
 * 참이고 반은 거짓이 되고, 그러면 다음 사람이 화면과 어긋나는 집계를 아무 데나 추가한다.
 *
 * <h2>지표마다 채우는 칸이 다르다</h2>
 *
 * <pre>
 * 수온 · pH    시각 · 표준편차 · 범위 밖 체류 · 급변 · 결측
 * 암모니아      시각(최고 등급이 처음 나온 때) · 등급별 체류 · 이탈 시각 · 결측
 * 활동량        시각 · 표준편차 · 급변 · 결측 · 행동 판정 체류 · <b>야간/주간 대비</b>
 * 염도          시각 · 결측만
 * </pre>
 *
 * 🔴 <b>안 맞는 칸을 억지로 채우지 않는다.</b> 암모니아의 표준편차는 서수(0~3)의 분산이라
 * 물리적 의미가 없고, 그것을 {@code "변동폭 0.42"} 로 적으면 모델이 <b>농도가 흔들렸다</b>고
 * 설명한다. 염도의 급변도 마찬가지다 — 계단값이라 두 계단 사이의 "변화율" 은 존재하지 않는다
 * ({@code GraphMetric.ValueKind.STEP} 의 보간 금지와 같은 판단).
 *
 * <h2>🔴 실패해도 요약을 죽이지 않는다</h2>
 *
 * 여기서 나는 예외는 전부 삼키고 {@code null} 을 돌려준다. 이 특징들은 <b>요약을 풍부하게
 * 하는 덧붙임</b>이지 요약의 전제가 아니다. 윈도우 함수 하나가 MySQL 버전 때문에 실패했다고
 * 카드가 고정 문구로 떨어지면, 있던 기능이 없는 기능 때문에 사라지는 셈이다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GraphProfileFactory {

    /** 프롬프트에 적을 시각 형식. {@code GraphAiContextFactory.KST_FORMAT} 과 같아야 한다. */
    private static final DateTimeFormatter KST_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    /** 급변·결측 구간처럼 <b>같은 날 안</b>의 짧은 구간에 쓴다. 날짜가 정보를 주지 않는 자리다. */
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);

    /** 15분 격자. {@code SensorGraphRepository.listRawQuarterBuckets} 의 절삭 단위와 같아야 한다. */
    private static final int QUARTER_MINUTES = 15;

    /**
     * 결측으로 <b>보고할</b> 최소 길이(분).
     *
     * <p>15분 한 칸이 비는 것은 흔하다 — Pico 가 5~10분씩 끊긴다는 것이 이미 알려진 동작이다
     * ({@code Aggregate} javadoc). 그런 칸을 다 실으면 프롬프트가 결측 목록이 되고, 모델이
     * <b>정상 동작을 기기 이상으로</b> 설명한다. 30분부터가 사람이 볼 만한 구멍이다.
     */
    private static final int GAP_REPORT_MINUTES = 30;

    /** 결측 구간을 몇 개까지 실을지. 긴 것부터 고른다 — 가장 긴 구멍이 통계를 가장 많이 왜곡한다. */
    private static final int GAP_LIMIT = 3;

    /** 정상 이탈 시각을 몇 개까지 실을지. 200자 요약에 반영되는 것은 앞의 몇 개다. */
    private static final int ESCAPE_LIMIT = 5;

    /**
     * 야간의 KST 경계. 어류의 휴식 시간대다.
     *
     * <p>🔴 <b>이 값으로 정상/이상을 판정하지 않는다.</b> 판정 주체는 Jetson 이고
     * ({@code BehaviorLevel} javadoc) 여기서 하는 것은 두 시간대의 평균을 나란히 <b>보여주는</b>
     * 것뿐이다. 모델이 "야간에 낮은 것이 정상입니다" 라고 쓸 수 있게 하는 재료다.
     */
    private static final int NIGHT_FROM_HOUR_KST = 0;
    private static final int NIGHT_TO_HOUR_KST = 6;

    private final SensorGraphRepository sensorGraphRepository;
    private final VisionActivityRepository visionActivityRepository;

    /** 파티션 프루닝 여유폭. {@code GraphQueryService} 와 <b>같은 프로퍼티</b>여야 한다. */
    @Value("${sensor.rollup.pruning-margin-days:1}")
    private long pruningMarginDays;

    /**
     * @param from      요약 창의 하한(UTC 나체). {@code GraphSummaryResponse.from} 을 그대로 받는다 —
     *                  여기서 다시 계산하면 통계와 창이 어긋나 "통계에 없는 급변" 이 생긴다
     * @param to        요약 창의 배타 상한(UTC 나체)
     * @param normalMin 여유폭을 더하지 않은 도감 하한. {@code null} 이면 범위 밖 체류를 계산하지 않는다 —
     *                  근거는 {@code SensorGraphRepository.dwellOutsideRaw}
     * @return 실을 것이 하나도 없으면 {@code null}. 조립부는 그때 분석 줄을 만들지 않는다
     */
    public Profile build(long tankId, GraphMetric metric, SensorType sensorType,
                         LocalDateTime from, LocalDateTime to,
                         BigDecimal normalMin, BigDecimal normalMax) {
        try {
            Profile profile = metric.source() == GraphMetric.Source.VISION_RESULT
                    ? activityProfile(tankId, from, to)
                    : sensorProfile(tankId, metric, sensorType, from, to, normalMin, normalMax);

            return profile == null || profile.isEmpty() ? null : profile;

        } catch (Exception e) {
            // 🔴 덧붙임이 본체를 죽이지 않는다. 클래스 javadoc 참조.
            log.warn("[AI] 24시간 특징 추출 실패 — 그 줄들만 빼고 요약을 만든다 (tankId={} metric={}): {}",
                    tankId, metric, e.toString());
            return null;
        }
    }

    // ================================================================= 지표별 조립

    private Profile sensorProfile(long tankId, GraphMetric metric, SensorType sensorType,
                                  LocalDateTime from, LocalDateTime to,
                                  BigDecimal normalMin, BigDecimal normalMax) {

        String type = metric.sensorType().name();
        LocalDateTime prunedFrom = from.minusDays(pruningMarginDays);

        RawProfile raw = sensorGraphRepository.profileRaw(tankId, type, from, to, prunedFrom);
        if (raw.isEmpty()) {
            return null;   // 표본이 없다. 호출부가 이미 0건을 걸렀지만 창이 달라질 수 있어 다시 본다.
        }

        List<BucketAggregate> quarters =
                sensorGraphRepository.listRawQuarterBuckets(tankId, type, from, to, prunedFrom);

        // 등급형은 최고 등급이 처음 나온 시각만 의미가 있다. 최저는 "정상이 처음 나온 때" 라
        // 아무 정보가 아니고, 표준편차·급변은 서수의 분산이라 물리적 의미가 없다.
        boolean level = metric.isLevel();
        boolean step = metric.isStep();

        // 🔴 한 번만 조회한다. 상한·하한을 각자 조회하게 두면 같은 24시간 스캔이 두 번 돈다.
        OutsideDwell dwell = bandDwell(tankId, type, from, to, prunedFrom, normalMin, normalMax);

        return new Profile(
                kst(raw.maxAt()),
                level ? null : kst(raw.minAt()),
                level || step ? null : number(raw.stddev(), sensorType),
                dwellText(dwell, true),
                dwellText(dwell, false),
                level || step ? null : steepest(quarters, sensorType),
                gaps(quarters, from, to),
                level ? levelDwell(tankId, type, from, to, prunedFrom) : List.of(),
                level ? escapes(tankId, type, from, to, prunedFrom) : List.of(),
                null);   // 야간/주간 대비는 활동량 전용이다.
    }

    private Profile activityProfile(long tankId, LocalDateTime from, LocalDateTime to) {
        RawProfile raw = visionActivityRepository.profile(tankId, from, to);
        if (raw.isEmpty()) {
            return null;
        }

        List<BucketAggregate> quarters = visionActivityRepository.listQuarterBuckets(tankId, from, to);

        return new Profile(
                kst(raw.maxAt()),
                kst(raw.minAt()),
                // 🔴 활동량은 정수라 자리수 0 이다. "0.42" 를 주면 모델이 0.01 단위로 측정되는
                //    값으로 읽고 정밀도를 언급한다(GraphAiContextFactory.number 와 같은 판단).
                number(raw.stddev(), 0),
                null,   // 도감에 활동량 범위가 없다. 기준 없음을 0분으로 적으면 안 된다.
                null,
                steepest(quarters, null),
                gaps(quarters, from, to),
                behaviorDwell(tankId, from, to),
                List.of(),   // 이탈 시각은 등급형(암모니아) 전용이다.
                dayNight(quarters));
    }

    // ================================================================= 범위 밖 체류

    /**
     * 기준이 있을 때만 조회한다. {@code null} 을 임계값으로 넘기면 모든 CASE 가 0 이 되어
     * <b>"범위 밖 0분"</b> 이 프롬프트에 적히는데, 기준이 없는 것과 기준 안에 있는 것은
     * 정반대 뜻이다({@code dwellOutsideRaw} javadoc).
     */
    private OutsideDwell bandDwell(long tankId, String sensorType,
                                   LocalDateTime from, LocalDateTime to, LocalDateTime prunedFrom,
                                   BigDecimal normalMin, BigDecimal normalMax) {
        if (normalMin == null || normalMax == null) {
            return OutsideDwell.NONE;
        }
        return sensorGraphRepository.dwellOutsideRaw(
                tankId, sensorType, from, to, prunedFrom, normalMin, normalMax);
    }

    /**
     * {@code "4시간 12분(17.5%)"}.
     *
     * <p>🔴 <b>0 이면 {@code null} 이다 — {@code "0분"} 을 적지 않는다.</b> 그 글자가
     * 문장에 새어 나와 "0분 초과했습니다" 가 된다. 벗어난 적이 없다는 사실은
     * 통계(최고·최저)와 적정 범위 줄에서 모델이 스스로 읽는다.
     *
     * @param above {@code true} 면 상한 초과, {@code false} 면 하한 미달
     */
    private String dwellText(OutsideDwell dwell, boolean above) {
        if (dwell == null || !dwell.measurable()) {
            return null;
        }
        long seconds = above ? dwell.aboveSeconds() : dwell.belowSeconds();
        if (seconds <= 0) {
            return null;
        }

        String duration = duration(seconds);
        if (duration == null) {
            return null;
        }

        BigDecimal ratio = BigDecimal.valueOf(seconds * 100.0 / dwell.observedSeconds())
                .setScale(1, RoundingMode.HALF_UP);
        return duration + "(관측 시간의 " + ratio.toPlainString() + "%)";
    }

    // ================================================================= 급변

    /**
     * 이웃한 15분 칸 사이에서 <b>평균이 가장 크게 움직인</b> 구간.
     *
     * <p>🔴 <b>이웃이 실제로 붙어 있을 때만 비교한다.</b> 03:00 과 07:00 사이의 차이는
     * "15분 급변" 이 아니라 4시간 동안의 변화인데, 그것을 급변으로 적으면 모델이
     * <b>일어나지 않은 사건</b>을 설명한다. 결측이 흔한 지표에서는 이 조건이 대부분을 걸러낸다.
     *
     * @return 비교할 이웃 쌍이 없으면 {@code null}
     */
    private Swing steepest(List<BucketAggregate> quarters, SensorType sensorType) {
        BucketAggregate best = null;
        BucketAggregate bestPrev = null;
        BigDecimal bestDelta = null;

        for (int i = 1; i < quarters.size(); i++) {
            BucketAggregate prev = quarters.get(i - 1);
            BucketAggregate curr = quarters.get(i);

            if (!curr.bucketStart().equals(prev.bucketStart().plusMinutes(QUARTER_MINUTES))) {
                continue;   // 붙어 있지 않다. 이 사이의 변화는 15분의 것이 아니다.
            }
            BigDecimal before = prev.aggregate().average();
            BigDecimal after = curr.aggregate().average();
            if (before == null || after == null) {
                continue;
            }

            BigDecimal delta = after.subtract(before);
            if (bestDelta == null || delta.abs().compareTo(bestDelta.abs()) > 0) {
                bestDelta = delta;
                bestPrev = prev;
                best = curr;
            }
        }

        if (bestDelta == null || bestDelta.signum() == 0) {
            return null;   // 한 칸뿐이거나 전혀 움직이지 않았다. 급변이라고 부를 것이 없다.
        }

        String delta = number(bestDelta.abs(), sensorType);
        if (delta == null) {
            return null;
        }
        // 🔴 부호를 반드시 붙인다. 오른 것과 내린 것은 사용자가 할 조치가 정반대다.
        String signed = (bestDelta.signum() > 0 ? "+" : "-") + delta;

        return new Swing(hhmm(bestPrev.bucketStart()) + "~" + hhmm(best.bucketStart()), signed);
    }

    // ================================================================= 결측

    /**
     * 15분 격자에서 <b>행이 없는 연속 구간</b>들.
     *
     * <p>🔴 이게 있으면 통계의 분모가 24시간이 아니라는 뜻이다. 그 사실을 주지 않으면 모델은
     * 12시간만 관측된 창을 <b>온전한 하루</b>로 설명한다 — 마지막 수신 시각 한 줄로는
     * <b>중간에 뚫린 구멍</b>을 알 수 없다.
     *
     * <p>긴 것부터 고른 뒤 <b>시간 순으로 되돌린다.</b> 고르는 기준과 읽는 순서가 다르다 —
     * 중요한 것은 가장 긴 구멍이지만, 문장으로 읽힐 때는 시간 순서여야 흐름이 된다.
     */
    private List<String> gaps(List<BucketAggregate> quarters, LocalDateTime from, LocalDateTime to) {
        if (quarters.isEmpty()) {
            return List.of();
        }

        // 격자를 15분에 맞춘다. from 은 now-24h 라 정렬돼 있지 않다.
        LocalDateTime cursor = floorToQuarter(from);
        LocalDateTime limit = floorToQuarter(to);

        Map<LocalDateTime, Boolean> present = new HashMap<>();
        for (BucketAggregate bucket : quarters) {
            present.put(bucket.bucketStart(), Boolean.TRUE);
        }

        List<LocalDateTime[]> found = new ArrayList<>();
        LocalDateTime gapStart = null;

        while (!cursor.isAfter(limit)) {
            if (present.containsKey(cursor)) {
                if (gapStart != null) {
                    found.add(new LocalDateTime[]{gapStart, cursor});
                    gapStart = null;
                }
            } else if (gapStart == null) {
                gapStart = cursor;
            }
            cursor = cursor.plusMinutes(QUARTER_MINUTES);
        }
        // 🔴 창의 끝에서 끊긴 구간은 싣지 않는다. 그것은 "마지막 수신 시각" 이 이미 말하고,
        //    여기에 또 적으면 같은 사실이 두 줄이 되어 모델이 두 사건으로 읽는다.

        return found.stream()
                .filter(gap -> Duration.between(gap[0], gap[1]).toMinutes() >= GAP_REPORT_MINUTES)
                .sorted(Comparator.comparingLong(
                        (LocalDateTime[] gap) -> Duration.between(gap[0], gap[1]).toMinutes())
                        .reversed())
                .limit(GAP_LIMIT)
                .sorted(Comparator.comparing(gap -> gap[0]))
                .map(gap -> kst(gap[0]) + "~" + hhmm(gap[1]))
                .toList();
    }

    // ================================================================= 상태별 체류

    /**
     * 암모니아 등급별 체류 시간. {@code "정상 21시간 40분 · 주의 1시간 20분"} 의 각 조각이다.
     *
     * <p>🔴 <b>0 인 등급은 담지 않는다.</b> {@code "경고 0분"} 을 보면 모델이 그 등급을
     * 언급하게 되고, 일어나지 않은 일이 문장에 들어간다({@code stageCounts} 와 같은 판단).
     *
     * <p>위험한 등급부터 적는다 — 조회는 서수 오름차순(= 정상부터)이라 뒤집는다.
     * 그 순서가 모델이 심각도를 읽는 순서다.
     */
    private List<String> levelDwell(long tankId, String sensorType,
                                    LocalDateTime from, LocalDateTime to, LocalDateTime prunedFrom) {
        List<StateDwell> rows =
                sensorGraphRepository.ammoniaLevelDwell(tankId, sensorType, from, to, prunedFrom);

        List<String> parts = new ArrayList<>(rows.size());
        for (int i = rows.size() - 1; i >= 0; i--) {
            StateDwell row = rows.get(i);
            String label = levelLabel(row.levelOrdinal());
            String duration = duration(row.seconds());
            if (label != null && duration != null) {
                parts.add(label + " " + duration);
            }
        }
        return parts;
    }

    /**
     * 활동량의 행동 판정별 체류 시간.
     *
     * <p>🔴 모르는 값·{@code null} 은 <b>담지 않는다.</b> {@code BehaviorLevel.parse} 가
     * {@code empty} 를 돌려주는 값들이고, 그것을 {@code "이상 없음"} 으로 접으면
     * <b>판정이 없던 시간을 정상이라고</b> 말하게 된다(그 클래스 javadoc 의 경고 그대로다).
     * 대신 판정이 온 시간만 합쳐 보여주므로, 합이 24시간에 못 미치는 것 자체가 단서가 된다.
     */
    private List<String> behaviorDwell(long tankId, LocalDateTime from, LocalDateTime to) {
        List<String> parts = new ArrayList<>();

        for (StateDwell row : visionActivityRepository.behaviorDwell(tankId, from, to)) {
            String duration = duration(row.seconds());
            if (duration == null) {
                continue;
            }
            BehaviorLevel.parse(row.key())
                    .ifPresent(level -> parts.add(behaviorLabel(level) + " " + duration));
        }
        return parts;
    }

    /**
     * {@code BehaviorLevel} → 화면과 같은 한국어.
     *
     * <p>🔴 {@code "정상 · 주의 · 위험"} 으로 적지 않는다. 그 세 단어는 암모니아의 <b>등급</b>이고,
     * 활동량의 축은 <b>방향</b>이다 — 저활동과 과활동은 둘 다 이상인데 조치가 정반대다.
     * 같은 단어를 쓰면 모델이 {@code LOW} 를 "덜 위험한 상태" 로 읽는다. 실제로는
     * 저활동이 폐사·질병 의심이라 과활동보다 급하다({@code BehaviorLevel} javadoc).
     */
    private static String behaviorLabel(BehaviorLevel level) {
        return switch (level) {
            case LOW -> "저활동";
            case NORMAL -> "이상 없음";
            case HIGH -> "과활동";
        };
    }

    /** 서수 → 화면과 같은 한국어. {@code GraphAiContextFactory.levelLabel} 과 글자까지 같아야 한다. */
    private static String levelLabel(Integer ordinal) {
        if (ordinal == null) {
            return null;
        }
        for (AmmoniaLevel level : AmmoniaLevel.values()) {
            if (level.level() == ordinal) {
                return switch (level) {
                    case SAFE -> "정상";
                    case ALERT -> "주의";
                    case ALARM -> "경고";
                    case TOXIC -> "위험";
                };
            }
        }
        return null;   // 모르는 서수. 예외 대신 그 칸을 뺀다(GraphQueryService.toLevel 과 같은 판단).
    }

    // ================================================================= 이탈 시각

    /**
     * 암모니아가 정상을 벗어난 시각들.
     *
     * <p>횟수는 {@code GraphContext.abnormalCount} 가 이미 말한다. 여기서 더하는 것은
     * <b>언제</b> 인데, 그게 있어야 모델이 급여 시각과 나란히 놓고 읽을 수 있다 —
     * 이 티켓에서 급여 절을 암모니아에 실은 이유가 그것이다.
     */
    private List<String> escapes(long tankId, String sensorType,
                                 LocalDateTime from, LocalDateTime to, LocalDateTime prunedFrom) {
        return sensorGraphRepository
                .listAmmoniaEscapeTimes(tankId, sensorType, from, to, prunedFrom, ESCAPE_LIMIT)
                .stream()
                .map(this::kst)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    // ================================================================= 야간/주간

    /**
     * 야간과 주간의 <b>가중평균</b> 대비. 활동량 전용이다.
     *
     * <p>표본 수로 가중한다 — 칸마다 표본 수가 달라(Jetson 이 끊긴다) 단순평균을 내면
     * 표본 3건인 칸이 720건인 칸과 같은 무게를 갖는다({@code Aggregate} javadoc 의 실측
     * 근거와 같은 함정이다).
     *
     * @return 한쪽 시간대에 표본이 없으면 {@code null} — <b>비교할 수 없는 것을 비교하지 않는다.</b>
     *         한쪽만 보여주면 모델이 그것을 "평소" 로 삼아 없는 대비를 만든다
     */
    private String dayNight(List<BucketAggregate> quarters) {
        BigDecimal nightSum = BigDecimal.ZERO;
        long nightCount = 0;
        BigDecimal daySum = BigDecimal.ZERO;
        long dayCount = 0;

        for (BucketAggregate bucket : quarters) {
            if (bucket.aggregate().isEmpty()) {
                continue;
            }
            // 🔴 버킷 시각은 UTC 나체다. KST 로 옮겨야 "야간" 이 사용자의 밤과 같아진다.
            int hour = bucket.bucketStart().atOffset(ZoneOffset.UTC)
                    .withOffsetSameInstant(KST).getHour();

            if (hour >= NIGHT_FROM_HOUR_KST && hour < NIGHT_TO_HOUR_KST) {
                nightSum = nightSum.add(bucket.aggregate().sum());
                nightCount += bucket.aggregate().count();
            } else {
                daySum = daySum.add(bucket.aggregate().sum());
                dayCount += bucket.aggregate().count();
            }
        }

        if (nightCount == 0 || dayCount == 0) {
            return null;
        }

        String night = number(nightSum.divide(BigDecimal.valueOf(nightCount), 0, RoundingMode.HALF_UP), 0);
        String day = number(daySum.divide(BigDecimal.valueOf(dayCount), 0, RoundingMode.HALF_UP), 0);

        return "야간(00~06시) 평균 " + night + " · 그 외 시간 평균 " + day;
    }

    // ================================================================= 표기

    /**
     * {@code 15120} → {@code "4시간 12분"}.
     *
     * <p>초는 1분 미만일 때만 쓴다. {@code "4시간 12분 30초"} 는 200자 요약에 들어갈 정밀도가
     * 아니고, 모델이 그 자리수를 <b>정밀하게 관리되고 있다</b>는 근거로 읽는다.
     *
     * @return {@code 0} 이하면 {@code null} — 호출부가 그 줄을 빼도록 한다
     */
    static String duration(long seconds) {
        if (seconds <= 0) {
            return null;
        }
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;

        if (hours > 0) {
            return minutes > 0 ? hours + "시간 " + minutes + "분" : hours + "시간";
        }
        if (minutes > 0) {
            return minutes + "분";
        }
        return seconds + "초";
    }

    /** UTC 나체 → KST {@code "MM-dd HH:mm"}. {@code null} 은 {@code null} 이다. */
    private String kst(LocalDateTime utc) {
        return utc == null ? null
                : utc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KST).format(KST_FORMAT);
    }

    /** UTC 나체 → KST {@code "HH:mm"}. 구간의 끝처럼 날짜가 이미 앞에 있는 자리에 쓴다. */
    private String hhmm(LocalDateTime utc) {
        return utc == null ? null
                : utc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KST).format(HH_MM);
    }

    private static LocalDateTime floorToQuarter(LocalDateTime time) {
        LocalDateTime hour = time.truncatedTo(ChronoUnit.HOURS);
        return hour.plusMinutes((time.getMinute() / QUARTER_MINUTES) * (long) QUARTER_MINUTES);
    }

    private static String number(BigDecimal value, SensorType sensorType) {
        return PromptUnits.number(value, sensorType);
    }

    private static String number(BigDecimal value, int scale) {
        return PromptUnits.number(value, scale);
    }
}
