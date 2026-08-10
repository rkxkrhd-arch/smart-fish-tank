package com.smartfishtank.ai.service;

import com.smartfishtank.ai.prompt.GraphContext;
import com.smartfishtank.ai.prompt.GraphContext.AlertFlow;
import com.smartfishtank.ai.prompt.GraphContext.AlertNote;
import com.smartfishtank.ai.prompt.GraphContext.Feeding;
import com.smartfishtank.ai.prompt.GraphContext.Profile;
import com.smartfishtank.ai.prompt.GraphContext.SpeciesNote;
import com.smartfishtank.ai.prompt.GraphContext.TrendPoint;
import com.smartfishtank.ai.prompt.PromptUnits;
import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.AlertDirection;
import com.smartfishtank.alert.domain.AlertType;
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
import com.smartfishtank.sensor.entity.AmmoniaLevel;
import com.smartfishtank.species.Aggression;
import com.smartfishtank.species.MarineSpecies;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

/**
 * 이미 만들어진 조회 결과들을 모아 {@link GraphContext} 하나로 만든다.
 *
 * <h2>새 SQL 을 쓰지 않는다</h2>
 *
 * 통계와 버킷은 {@code GraphQueryService} 가 준 것을 그대로 쓴다. 같은 집계를 다시 짜면
 * <b>화면과 요약이 서로 다른 숫자를 말하게 된다</b> — 그것도 롤업 경계({@code RollupHorizon})
 * 같은 미묘한 곳에서 갈라져서, 두 값이 어긋난 뒤에야 알게 된다.
 * 여기서 새로 읽는 것은 <b>어종과 알림</b> 둘뿐이다.
 *
 * <h2>🔴 시각은 전부 KST 로 옮긴다</h2>
 *
 * 그래프 계층의 {@code LocalDateTime} 은 <b>UTC 나체</b>다. 그대로 프롬프트에 실으면 모델이
 * 9시간 어긋난 시각을 문장에 쓴다 — "새벽 5시경 최고치" 가 사용자에게는 오후 2시다.
 * 예외도 500 도 나지 않고 <b>그럴듯하게 틀린다.</b>
 *
 * <p>변환은 {@code atOffset(UTC).withOffsetSameInstant(KST)} 다.
 * 🔴 {@code atOffset(KST)} 를 쓰면 UTC 벽시계에 {@code +09:00} 딱지만 붙어 <b>9시간 미래</b>가 된다
 * ({@code AlertQueryService:323} 이 같은 함정을 기록해 두었다).
 *
 * <h2>모델에게 영문 enum 을 보내지 않는다</h2>
 *
 * 등급·성향·방향을 전부 한국어로 옮긴다. 화면이 쓰는 말과 같은 말이어야 한다 —
 * 카드가 "경고 등급" 이라고 쓰는데 차트 라벨이 다른 단어면 사용자는 둘을 다른 것으로 읽는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GraphAiContextFactory {

    /**
     * 프롬프트에 적을 시각 형식. <b>연도를 넣지 않는다</b> — 24시간 창이라 연도가 정보를 주지
     * 않는데, 모델이 그것을 "이 데이터는 2026년의 것" 같은 문장으로 되풀이한다.
     */
    private static final DateTimeFormatter KST_FORMAT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    /**
     * 예약 급여 시각의 형식. <b>날짜가 없다</b> — 매일 같은 시각이라 날짜를 붙이면 모델이
     * 그날 하루의 사건으로 읽는다.
     */
    private static final DateTimeFormatter FEED_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    /** 한국은 서머타임이 없어 고정 오프셋이면 충분하다({@code GraphInterval} 과 같은 판단). */
    private static final ZoneOffset KST = ZoneOffset.ofHours(9);

    /** 요약 창. {@code GraphQueryService.SUMMARY_WINDOW} 와 같은 값이어야 알림 구간이 통계 구간과 맞는다. */
    private static final int SUMMARY_WINDOW_HOURS = 24;

    /**
     * 프롬프트에 실을 어종 수 상한.
     *
     * <p>어항에 20종이 있어도 200자 요약에 반영되는 것은 앞의 몇 종이다. 전부 실으면
     * 토큰의 대부분이 어종 목록이 되고, 정작 값의 움직임을 설명할 여지가 줄어든다.
     */
    private static final int SPECIES_LIMIT = 5;

    /**
     * 사육 메모 길이 상한(코드포인트).
     *
     * <p>🔴 {@code substring} 이 아니라 코드포인트로 센다. 도감 메모에 이모지가 섞이면
     * 서로게이트 페어가 반으로 쪼개져 <b>깨진 문자</b>가 프롬프트에 들어가고, 모델은 그것을
     * 이상한 토큰으로 읽는다({@code LlmAnswerParser} 와 같은 판단).
     */
    private static final int CARE_NOTE_MAX = 80;

    /**
     * 등급 변화를 한 번에 몇 건까지 읽나. <b>안전망이지 설계값이 아니다.</b>
     *
     * <p>{@code AlertRepository.findTop200By...} 의 숫자와 반드시 같아야 한다 — 파생 쿼리는
     * 메서드 이름에 상한이 박혀 있어 컴파일러가 이 둘을 맞춰주지 않는다. 어긋나면
     * {@code truncated} 가 영원히 {@code false} 가 되어 <b>잘린 사실이 조용히 사라진다.</b>
     */
    private static final int ALERT_FETCH_LIMIT = 200;

    /**
     * 프롬프트에 원본으로 실을 최근 전이 수.
     *
     * <p>3건이면 "올랐다가 내려왔다" 같은 방향 변화가 보인다. 2건은 방향을 알 수 없고,
     * 5건이면 200자 요약에 다 못 담긴다.
     */
    private static final int RECENT_ALERT_LIMIT = 3;

    /**
     * 프롬프트에 실을 급여 기록 수 상한.
     *
     * <p>하루 급여는 많아도 몇 번이다. 이 상한에 닿는 것은 기기가 결과를 반복 발행하는
     * 이상 상황이고, 그때 목록으로 프롬프트를 채우지 않는다.
     */
    private static final int FEEDING_LIMIT = 6;

    /**
     * 급여 기록을 <b>실어 주는 지표</b> (2026-08-05 사용자 결정).
     *
     * <pre>
     * 활동량    급여 전후로 활동이 오르는 것이 정상이다. 안 오르면 그것이 신호다
     * 암모니아  사료 과다는 암모니아 상승의 대표적 원인이다
     * </pre>
     *
     * <p>🔴 <b>수온·pH·염도에는 싣지 않는다.</b> 급여와 인과가 없는데 절을 실으면 모델이
     * <b>억지 인과를 만든다</b> — 프롬프트에 있는 것은 관련 있는 것이라고 읽기 때문이다.
     * {@code GraphPromptBuilder} 가 알림 없는 구간에서 원인을 아예 묻지 않는 것과 같은 규율이다.
     *
     * <p>{@code Set} 인 이유는 <b>지표가 늘어도 여기만 고치면 되게</b> 하려는 것이다.
     * {@code switch} 로 쓰면 새 지표마다 컴파일이 막히는데, 급여 연동은 "빠뜨리면 기능이
     * 조용히 없는" 쪽이 아니라 "넣으면 거짓이 생기는" 쪽이라 기본값이 <b>제외</b> 여야 한다.
     */
    private static final Set<GraphMetric> FEEDING_METRICS =
            Set.of(GraphMetric.ACTIVITY, GraphMetric.AMMONIA);

    private final TankLivestockRepository livestockRepository;
    private final AlertRepository alertRepository;
    private final FeedingSettingRepository feedingSettingRepository;

    /**
     * 원본 24시간 특징. <b>이 클래스가 유일하게 "새 SQL" 을 부르는 자리</b>이고, 그래서
     * 별 클래스에 가둬 뒀다 — 근거는 {@link GraphProfileFactory} javadoc.
     */
    private final GraphProfileFactory profileFactory;

    /**
     * @param summary {@code GraphQueryService.getSummary} 결과. 창은 언제나 24시간이다
     * @param history {@code GraphQueryService.getHistory} 결과. <b>사용자가 지금 보는 버킷</b>이다 —
     *                이게 있어야 요약이 화면과 맞는다
     */
    public GraphContext build(long tankId, GraphMetric metric, GraphInterval interval,
                              GraphSummaryResponse summary, GraphHistoryResponse history) {

        SensorType sensorType = alertSensorType(metric);

        // 🔴 어종은 여기서 한 번만 읽는다. 어종 절과 교집합 계산이 같은 목록을 쓰기 때문에
        //    각자 조회하게 두면 조회 하나가 세 번이 된다 — @EntityGraph 로 species 를 JOIN 해
        //    오는 쿼리라 값이 싸지 않다.
        List<TankLivestock> livestock = livestockRepository.findByTankId(tankId, Sort.unsorted());
        Band band = Band.of(metric, livestock);

        return new GraphContext(
                GraphContext.SCHEMA_VERSION,
                tankId,
                metric.name(),
                labelOf(metric, sensorType),
                interval.name(),
                kst(summary.from()),
                kst(summary.to()),
                summary.sampleCount(),
                number(summary.max(), metric, sensorType),
                number(summary.avg(), metric, sensorType),
                number(summary.min(), metric, sensorType),
                unitOf(metric, sensorType),
                levelLabel(summary.worstLevel()),
                summary.abnormalCount(),
                kst(summary.lastReceivedAt()),
                PromptUnits.number(band.min(), sensorType),
                PromptUnits.number(band.max(), sensorType),
                trendOf(history, metric, sensorType),
                speciesOf(livestock),
                alertsOf(tankId, metric, sensorType, summary.to()),
                // 🔴 창을 요약과 <b>똑같이</b> 넘긴다. 여기서 now() 를 다시 부르면 통계에 없는
                //    급변이 프롬프트에 실려, 모델이 화면에 없는 사건을 설명한다.
                profileFactory.build(tankId, metric, sensorType,
                        summary.from(), summary.to(), band.min(), band.max()),
                feedingOf(tankId, metric, summary.to()));
    }

    // ================================================================= 지표 표기

    /**
     * {@link GraphMetric} → {@code alert.sensor_type} 의 값.
     *
     * <p>🔴 {@code GraphMetric.sensorType()} 을 쓰지 않는다. 그건 {@code sensor.entity.SensorType}
     * (5값)이고 {@code alert} 는 {@code notification.entity.SensorType}(6값)이다.
     * 이름이 같아 <b>import 만 틀려도 컴파일이 통과하고 의미가 조용히 어긋난다.</b>
     *
     * <p>{@code switch} 를 쓰는 이유는 <b>지표가 추가되면 컴파일이 막히게</b> 하려는 것이다.
     * {@code map.get(...)} 이면 새 지표가 조용히 {@code null} 이 되어 알림 근거가 사라진다.
     *
     * @return {@code ACTIVITY} 는 {@code null} — {@code vision_result} 에서 오는 값이라
     *         {@code alert.sensor_type} 에 대응하는 항목이 없다
     */
    private static SensorType alertSensorType(GraphMetric metric) {
        return switch (metric) {
            case TEMPERATURE -> SensorType.TEMPERATURE;
            case PH -> SensorType.PH;
            case AMMONIA -> SensorType.AMMONIA;
            case SALINITY -> SensorType.SALINITY;
            case ACTIVITY -> null;
        };
    }

    /**
     * 사람이 읽는 지표 이름.
     *
     * <p>{@code ACTIVITY} 만 직접 적는다 — {@code SensorType} 이 아니라 이름을 가져올 곳이 없다.
     * {@link com.smartfishtank.ai.prompt.NoDataMessages} 가 쓰는 말과 같은 단어여야 한다.
     */
    private static String labelOf(GraphMetric metric, SensorType sensorType) {
        return metric == GraphMetric.ACTIVITY ? "활동량" : PromptUnits.labelOf(sensorType);
    }

    /**
     * 프롬프트에 적을 단위.
     *
     * <p>🔴 {@code GraphMetric.unit()} 을 쓰지 않는다. 그쪽은 {@code sensor_reading.unit} 에
     * 실제로 저장되는 값이라 수온이 {@code "C"} 이고 암모니아가 {@code "LEVEL"} 이다.
     * 프롬프트는 <b>모델의 입력</b>이라 {@code "℃"} 여야 하고, 등급형에는 단위가 없어야 한다 —
     * {@code "경고 LEVEL"} 을 보면 모델이 LEVEL 을 수치 단위로 읽는다.
     */
    private static String unitOf(GraphMetric metric, SensorType sensorType) {
        if (metric.isLevel() || metric == GraphMetric.ACTIVITY) {
            return "";
        }
        return PromptUnits.unitOf(sensorType);
    }

    /**
     * 자리수를 고정한 값 문자열.
     *
     * <p>{@code ACTIVITY} 는 {@code vision_result.activity_level} 이 정수라 소수점을 붙이지 않는다.
     * {@code "5.00"} 을 주면 모델이 <b>0.01 단위로 측정되는 값</b>으로 읽고 정밀도를 언급한다.
     */
    private static String number(BigDecimal value, GraphMetric metric, SensorType sensorType) {
        if (metric == GraphMetric.ACTIVITY) {
            return PromptUnits.number(value, 0);
        }
        return PromptUnits.number(value, sensorType);
    }

    /**
     * 암모니아 등급 → 화면과 같은 한국어.
     *
     * <p>{@code AlertStage.label()} 과 글자까지 같다. FE 의 {@code Nh3Level} 도 같은 네 단어라
     * 카드와 차트가 어긋나지 않는다.
     *
     * @return 연속형 지표는 {@code null} — 등급이라는 개념이 없다
     */
    private static String levelLabel(AmmoniaLevel level) {
        if (level == null) {
            return null;
        }
        return switch (level) {
            case SAFE -> "정상";
            case ALERT -> "주의";
            case ALARM -> "경고";
            case TOXIC -> "위험";
        };
    }

    // ================================================================= 시각

    /** UTC 나체 → KST 문자열. {@code null} 은 {@code null} 이다 — "없음" 을 시각으로 표현하지 않는다. */
    private static String kst(LocalDateTime utc) {
        return utc == null ? null : utc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KST).format(KST_FORMAT);
    }

    // ================================================================= 추이

    /**
     * 화면에 그려진 버킷들을 그대로 옮긴다.
     *
     * <p>등급형은 대표값이 평균이 아니라 <b>그 칸에서 가장 위험했던 등급</b>이다
     * ({@code GraphHistoryResponse.Point#level}). 연속형은 평균을 쓴다 — 칸마다 최고·최저까지
     * 주면 10칸 × 3값이라 입력이 통계 표처럼 커지고, 정작 <b>흐름</b>이 안 보인다.
     *
     * <p>계단형(염도)은 {@code avg} 가 {@code null} 이라 연속형 규칙을 그대로 쓰면
     * <b>모든 칸이 걸러져 추이가 통째로 빈다</b> — 표본이 있는데 "추이 없음" 이 되는 것은
     * 사실과 다르다. 그래서 최저~최고로 적는다({@link #stepLabel}).
     */
    private static List<TrendPoint> trendOf(GraphHistoryResponse history,
                                            GraphMetric metric, SensorType sensorType) {
        List<TrendPoint> points = new ArrayList<>(history.points().size());

        for (GraphHistoryResponse.Point point : history.points()) {
            String value;
            if (metric.isLevel()) {
                value = levelLabel(point.level());
            } else if (metric.isStep()) {
                value = stepLabel(point, metric, sensorType);
            } else {
                value = number(point.avg(), metric, sensorType);
            }

            if (value != null) {
                points.add(new TrendPoint(kst(point.bucketStart()), value));
            }
        }
        return points;
    }

    /**
     * 계단형 버킷 한 칸의 표기. <b>평균을 만들어 넣지 않는다.</b>
     *
     * <pre>
     * min == max   "36.2900"        그 칸 내내 수위 상태가 한 가지였다
     * min != max   "26.3927~36.2900" 그 칸에 상태가 바뀌었다
     * </pre>
     *
     * <p>두 번째 모양이 중요하다 — 평균 하나로 접으면 "상태가 바뀌었다" 는 사실이 사라지고,
     * 모델은 그 자리를 서서히 변한 것으로 설명한다. 염도는 계단이라 그건 거짓이다.
     */
    private static String stepLabel(GraphHistoryResponse.Point point,
                                    GraphMetric metric, SensorType sensorType) {
        String min = number(point.min(), metric, sensorType);
        String max = number(point.max(), metric, sensorType);

        if (min == null) {
            return max;
        }
        if (max == null || min.equals(max)) {
            return min;
        }
        return min + "~" + max;
    }

    // ================================================================= 어종

    /**
     * 이름·수량·성향·사육 메모만 싣는다.
     *
     * <p>도감 범위를 종마다 싣지 않는 근거는 {@link SpeciesNote} javadoc 에 있다 —
     * 44종의 환경 범위가 전부 같아서 똑같은 줄이 반복되고, 모델이 그것을 종별 사실로 읽는다.
     */
    private static List<SpeciesNote> speciesOf(List<TankLivestock> tankLivestock) {
        List<SpeciesNote> notes = new ArrayList<>();

        for (TankLivestock livestock : tankLivestock) {
            MarineSpecies species = livestock.getSpecies();
            if (species == null) {
                continue;   // 도감에 없는 생물. 이름조차 없어 문장에 쓸 것이 없다.
            }
            if (notes.size() >= SPECIES_LIMIT) {
                break;
            }
            notes.add(new SpeciesNote(
                    species.getCommonName(),
                    livestock.getQuantity(),
                    aggressionLabel(species.getAggression()),
                    careNote(species.getCareNote())));
        }
        return notes;
    }

    /** {@code marine_species.aggression} 에서 <b>유일하게 종별로 갈리는</b> 구조화된 값이다. */
    private static String aggressionLabel(Aggression aggression) {
        if (aggression == null) {
            return null;
        }
        return switch (aggression) {
            case PEACEFUL -> "온순함";
            case SEMI_AGGRESSIVE -> "다소 공격적";
            case AGGRESSIVE -> "공격적";
        };
    }

    /**
     * 도감 메모를 다듬는다.
     *
     * <p>실제 값이 {@code "[OATA:MODERATE] 흰동가리는 …"} 형태라 앞의 태그를 떼어낸다.
     * 떼지 않으면 모델이 <b>{@code OATA:MODERATE} 를 요약 문장에 그대로 인용한다</b> —
     * 사용자에게는 아무 뜻도 없는 글자다.
     */
    private static String careNote(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }

        String text = raw.trim();
        if (text.startsWith("[")) {
            int close = text.indexOf(']');
            if (close >= 0) {
                text = text.substring(close + 1).trim();
            }
        }
        if (text.isBlank()) {
            return null;
        }
        if (text.codePointCount(0, text.length()) <= CARE_NOTE_MAX) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, CARE_NOTE_MAX)) + "…";
    }

    // ================================================================= 도감 교집합

    /**
     * 이 어항 어종들의 도감 범위 <b>교집합</b>. 프롬프트에 한 줄로 나간다.
     *
     * <pre>
     * 하한 = max(모든 어종의 min)      상한 = min(모든 어종의 max)
     * </pre>
     *
     * "가장 깐깐한 기준" 이 곧 교집합이고, 그래야 모든 어종이 산다
     * ({@code SpeciesThresholdResolver} 와 같은 계산이다).
     *
     * <h2>🔴 여유폭을 더하지 않는다</h2>
     *
     * {@code SpeciesThresholdResolver} 를 주입해 쓰지 않는 이유다. 그쪽은 도감 범위에
     * <b>±여유폭</b>을 얹은 <b>알림 판정용</b> 구간이라 수온이 27.0 까지 "정상" 으로 보인다.
     * 여기서 필요한 것은 "이 물고기가 건강한 구간" 이고, 그건 여유폭 없는 도감 범위다.
     * 판정 구간을 적정 범위로 보여주면 모델이 <b>주의 구간을 괜찮다고</b> 설명한다.
     *
     * <p>두 끝을 한 record 로 묶은 이유는 <b>같은 계산을 두 번 돌지 않기 위해서</b>다.
     * 하한과 상한을 따로 구하면 어종 목록을 두 번 훑고, 무엇보다 교집합이 비었을 때
     * 한쪽만 {@code null} 이 되는 어긋난 상태를 만들 수 있다.
     */
    private record Band(BigDecimal min, BigDecimal max) {

        private static final Band NONE = new Band(null, null);

        /**
         * @return 교집합이 성립하지 않거나 도감에 범위가 없으면 양쪽이 {@code null}.
         *         <b>"확인 안 됨" 으로 적지 않는다</b> — 기준이 비어 있는 것을 모델이 이상 신호로 읽는다
         */
        static Band of(GraphMetric metric, List<TankLivestock> tankLivestock) {
            // 암모니아는 어종과 무관하게 독성이 고정이고({@code AmmoniaLevel} javadoc),
            // 활동량은 도감 항목이 아니다. 둘 다 도감 범위가 없다.
            if (metric != GraphMetric.TEMPERATURE && metric != GraphMetric.PH) {
                return NONE;
            }

            BigDecimal strictMin = null;
            BigDecimal strictMax = null;

            for (TankLivestock livestock : tankLivestock) {
                MarineSpecies species = livestock.getSpecies();
                if (species == null) {
                    continue;
                }

                BigDecimal min = metric == GraphMetric.TEMPERATURE
                        ? species.getTempMin() : species.getPhMin();
                BigDecimal max = metric == GraphMetric.TEMPERATURE
                        ? species.getTempMax() : species.getPhMax();
                if (min == null || max == null) {
                    continue;   // 한쪽만 있는 어종은 구간을 만들 수 없다(도감 범위는 nullable 이다)
                }

                strictMin = strictMin == null || min.compareTo(strictMin) > 0 ? min : strictMin;
                strictMax = strictMax == null || max.compareTo(strictMax) < 0 ? max : strictMax;
            }

            if (strictMin == null || strictMin.compareTo(strictMax) > 0) {
                // 교집합이 비었다 = 함께 살 수 없는 조합이다. 뒤집힌 구간을 보여주면 모델이
                // "적정 범위 26.0 ~ 24.0" 을 읽고 아무 값이나 이상이라고 말한다.
                return NONE;
            }
            // 🔴 원값을 그대로 담는다. 여기서 문자열로 만들면 GraphProfileFactory 가 체류 시간을
            //    계산할 때 그것을 다시 파싱해야 하고, 자리수를 줄인 값이 임계값으로 쓰여
            //    26.00 을 26.0 으로 반올림한 경계에서 체류 시간이 조용히 어긋난다.
            //    표기는 프롬프트에 실을 때 한 번만 한다.
            return new Band(strictMin, strictMax);
        }
    }

    // ================================================================= 알림

    /**
     * 통계 창과 <b>같은 24시간</b>의 알림.
     *
     * <p>창이 다르면 "통계에는 안 나타나는 알림" 이나 그 반대가 생겨, 모델이 설명할 수 없는
     * 근거를 받는다.
     *
     * <p>정렬을 <b>오래된 순으로 되돌린다.</b> 조회는 최신순이지만(최근 5건을 고르려면 그래야 한다)
     * 프롬프트에서는 시간 순서대로 읽히는 편이 "어떻게 흘러갔는지" 를 설명하기 쉽다.
     *
     * @param to 통계 창의 상한. {@code GraphSummaryResponse.to} 를 그대로 받는다 —
     *           여기서 {@code now()} 를 다시 부르면 통계와 창이 미세하게 어긋난다
     */
    private AlertFlow alertsOf(long tankId, GraphMetric metric, SensorType sensorType,
                               LocalDateTime to) {
        if (sensorType == null) {
            return null;   // 활동량. alert.sensor_type 에 대응값이 없어 조회할 것이 없다.
        }

        // 최신순으로 받아 오래된 순으로 되돌린다. 프롬프트에서는 시간 순서로 읽혀야 흐름이 된다.
        List<Alert> alerts = new ArrayList<>(alertRepository
                .findTop200ByTankIdAndSensorTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
                        tankId, sensorType, to.minusHours(SUMMARY_WINDOW_HOURS), to));
        if (alerts.isEmpty()) {
            return null;
        }
        Collections.reverse(alerts);

        boolean truncated = alerts.size() >= ALERT_FETCH_LIMIT;
        if (truncated) {
            // 🔴 조용히 자르지 않는다. 이게 로그에 안 남으면 "요약이 왜 실제와 다르지" 를
            //    추적할 수 없다 — 프롬프트에도 "이상" 으로 표시된다.
            log.warn("[AI] 등급 변화가 조회 상한에 걸렸다 — 횟수를 하한으로만 말한다 "
                    + "(tankId={} metric={} limit={})", tankId, metric, ALERT_FETCH_LIMIT);
        }

        List<AlertNote> recent = new ArrayList<>(RECENT_ALERT_LIMIT);
        for (Alert alert : alerts.subList(Math.max(0, alerts.size() - RECENT_ALERT_LIMIT),
                alerts.size())) {
            recent.add(noteOf(alert, metric, sensorType));
        }

        // 전이가 3건 이하면 recent 에 전부 들어 있어 첫 전이를 따로 싣지 않는다.
        AlertNote first = alerts.size() > RECENT_ALERT_LIMIT
                ? noteOf(alerts.get(0), metric, sensorType) : null;

        return new AlertFlow(alerts.size(), stageCounts(alerts), first, recent, truncated);
    }

    private AlertNote noteOf(Alert alert, GraphMetric metric, SensorType sensorType) {
        return new AlertNote(
                stageLabel(alert),
                directionLabel(alert.getDirection()),
                alertValue(alert, metric, sensorType),
                kst(alert.getTriggeredAt()));
    }

    /**
     * 등급별 전이 횟수. <b>위험도 내림차순으로 넣는다.</b>
     *
     * <p>이 순서가 모델이 심각도를 읽는 순서다. 사전순으로 두면 {@code "정상 복귀"} 가 맨 앞에
     * 와서 모델이 그것을 요약의 결론으로 삼는다 — 실제로는 위험 16회가 더 중요한 사실이다.
     *
     * <p>0인 등급은 담지 않는다. {@code "경고 0회"} 를 보면 모델이 그 등급을 언급하게 되고,
     * 일어나지 않은 일을 문장에 넣는 셈이 된다.
     */
    private LinkedHashMap<String, Integer> stageCounts(List<Alert> alerts) {
        // Stage 는 NORMAL·CAUTION·WARNING·DANGER 넷이다. 위험한 것부터 센다.
        Stage[] order = {Stage.DANGER, Stage.WARNING, Stage.CAUTION, Stage.NORMAL};

        LinkedHashMap<String, Integer> counts = new LinkedHashMap<>();
        for (Stage stage : order) {
            int n = 0;
            for (Alert alert : alerts) {
                if (alert.getStage() == stage) {
                    n++;
                }
            }
            if (n > 0) {
                // 회복은 "정상 N회" 보다 "정상 복귀 N회" 가 흐름으로 읽힌다.
                counts.put(stage == Stage.NORMAL ? "정상 복귀" : stage.toAlertStage().label(), n);
            }
        }
        return counts;
    }

    /** {@code Stage} → 한국어. 변환표를 새로 만들지 않고 {@code AlertStage.label()} 을 빌린다. */
    private static String stageLabel(Alert alert) {
        return alert.getStage() == null ? null : alert.getStage().toAlertStage().label();
    }

    private static String directionLabel(AlertDirection direction) {
        if (direction == null) {
            return null;
        }
        return direction == AlertDirection.UP ? "상한 초과" : "하한 미달";
    }

    /**
     * 알림의 측정값.
     *
     * <p>🔴 <b>등급형은 값을 싣지 않는다.</b> {@code alert.measured_value} 에 암모니아는 서수(0~3)가
     * 들어 있어 그대로 실으면 모델이 <b>{@code "2.0"} 을 농도로 읽는다.</b> 등급은 이미
     * {@code stage} 로 전달된다({@code ReportContext.AlertFacts#value} 와 같은 판단).
     */
    private static String alertValue(Alert alert, GraphMetric metric, SensorType sensorType) {
        if (metric.isLevel()) {
            return null;
        }
        return number(alert.getMeasuredValue(), metric, sensorType);
    }

    // ================================================================= 급여

    /**
     * 최근 24시간 급여 기록 (S15P11E205-274). 근거는 {@link Feeding} javadoc.
     *
     * <h4>🔴 이력의 정본은 {@code alert} 다 — {@code actuator_event} 가 아니다</h4>
     *
     * {@code actuator_event} 는 스키마에 남아 있지만 <b>기록하는 코드가 없다</b>
     * (2026-08-04 "급여 이력이 필요 없다" 결정으로 제거됐다 —
     * {@code FeederInboundService} javadoc). 그쪽을 보면 영원히 0행이고, 그러면 급여 절이
     * <b>영영 안 나가는데 화면에서는 "급여가 없었다" 와 구별되지 않는다.</b>
     *
     * <p>2026-08-05({@code -271})부터 {@code FeederInboundService.notifyFeedResult} 가
     * {@code Alert.feeding} 을 만든다. 수동·예약 <b>둘 다</b> 남는다.
     *
     * <h4>절을 만드는 조건이 <b>실제 기록</b>이다</h4>
     *
     * 🔴 예약 시각만으로 절을 만들면 안 된다. {@code -271} 이전 급여는 <b>어디에도 남지
     * 않았고</b> 그 구간에서는 "예약이 있는데 기록이 없는" 모양이 되는데, 모델은 그것을
     * <b>"예약된 시각에 급여가 확인되지 않았습니다"</b> 로 쓴다 — 거짓일 수 있고 사용자를
     * 기기 점검으로 보낸다. {@link AlertFlow} 를 비었을 때 {@code null} 로 두는 것과 같은 규율이다.
     *
     * @param to 요약 창의 상한. {@code alertsOf} 와 <b>같은 값</b>을 받는다 — 두 절의 창이
     *           다르면 "알림에는 있는데 급여에는 없는" 시각이 생겨 모델이 흐름을 잘못 잇는다
     * @return 이 지표에 급여를 싣지 않거나 기록이 없으면 {@code null}
     */
    private Feeding feedingOf(long tankId, GraphMetric metric, LocalDateTime to) {
        if (!FEEDING_METRICS.contains(metric)) {
            return null;
        }

        List<Alert> fed = new ArrayList<>(alertRepository
                .findTop50ByTankIdAndAlertTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
                        tankId, AlertType.FEEDING, to.minusHours(SUMMARY_WINDOW_HOURS), to));
        if (fed.isEmpty()) {
            return null;
        }

        // 최신순으로 받아 오래된 순으로 되돌린다 — alertsOf 와 같은 이유다.
        Collections.reverse(fed);
        if (fed.size() > FEEDING_LIMIT) {
            // 🔴 오래된 쪽을 버린다. 급여는 "지금 상태" 가 아니라 "언제 줬나" 라서
            //    앞쪽을 남기면 하루의 절반만 보여주게 된다 — 최근 것을 남긴다.
            fed = fed.subList(fed.size() - FEEDING_LIMIT, fed.size());
        }

        List<Feeding.Event> events = new ArrayList<>(fed.size());
        for (Alert alert : fed) {
            events.add(new Feeding.Event(kst(alert.getTriggeredAt()), fedSuccessfully(alert)));
        }

        Optional<FeedingSettings> settings = feedingSettingRepository.find(tankId);

        return new Feeding(
                events,
                // 🔴 feed_time 은 한국 시간 벽시계다. KST 로 변환하지 마라 —
                //    변환하면 9시간 밀린 예약 시각이 프롬프트에 나간다
                //    ({@code FeederScheduleMessage.time} 이 그 계약을 못 박았다).
                settings.map(FeedingSettings::feedTime)
                        .map(time -> List.of(time.format(FEED_TIME_FORMAT)))
                        .orElse(List.of()),
                settings.map(FeedingSettings::active).orElse(null));
    }

    /**
     * 이 급여가 성공했나.
     *
     * <p>{@code FeederInboundService} 가 성공을 {@code Stage.NORMAL}, 실패를
     * {@code Stage.CAUTION} 으로 만든다. 🔴 <b>{@code message} 를 읽어 판단하지 않는다</b> —
     * 알림 문구는 개편 대상이고({@code AlertNote} javadoc) 문구로 판정하면 그때 조용히 깨진다.
     *
     * <p>등급이 없는 행은 <b>실패로 보지 않는다.</b> 옛 행일 수 있고, 실패로 단정하면
     * 모델이 "급여가 실패했습니다" 라고 쓴다 — 일어나지 않은 일이다.
     */
    private static boolean fedSuccessfully(Alert alert) {
        return alert.getStage() == null || alert.getStage() == Stage.NORMAL;
    }
}
