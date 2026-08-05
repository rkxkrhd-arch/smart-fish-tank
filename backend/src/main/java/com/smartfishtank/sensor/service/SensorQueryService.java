package com.smartfishtank.sensor.service;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.alert.service.SpeciesThresholdResolver;
import com.smartfishtank.sensor.domain.SalinityEstimate;
import com.smartfishtank.sensor.domain.SalinityUnits;
import com.smartfishtank.sensor.domain.TankLevelState;
import com.smartfishtank.sensor.dto.Period;
import com.smartfishtank.sensor.dto.SensorHistoryResponse;
import com.smartfishtank.sensor.dto.SensorLatestResponse;
import com.smartfishtank.sensor.entity.SensorType;
import com.smartfishtank.sensor.repository.SensorReadingRepository;
import com.smartfishtank.sensor.repository.projection.HistoryBucket;
import com.smartfishtank.sensor.repository.projection.LatestReading;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 센서 조회. <b>시각 기준은 전부 여기서 계산해 바인딩 파라미터로 넘긴다.</b>
 *
 * <p>네이티브 쿼리에 {@code NOW()} 를 쓰지 않는 이유는 {@link SensorReadingRepository} 주석에 있다 —
 * 요약하면 JDBC 의 {@code serverTimezone=Asia/Seoul} 때문에 저장값이 KST 로 밀려 있는데
 * MySQL 의 {@code NOW()} 는 UTC 라 9시간 어긋난다. 바인딩은 저장과 같은 경로라 안전하다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SensorQueryService {

    private final SensorReadingRepository sensorReadingRepository;

    /**
     * 판정 구간. <b>알림과 같은 것을 쓴다</b> — 화면 배지와 푸시 등급이 갈라지면 안 된다.
     *
     * <p>{@code alert} 패키지에 있는 것을 조회 계층이 부르는 것이 어색하지만, 여기서
     * 도감 범위를 다시 읽어 구간을 만들면 <b>임계값이 두 벌</b>이 된다. 두 벌이 되는 순간
     * 한쪽만 고치는 사고가 난다 — 이미 FE 가 자기 밴드를 하드코딩해 두 벌이고
     * ({@code mobile/constants/telemetry-status.ts}), 이 필드가 그것을 걷어낼 수 있게 하는 쪽이다.
     * {@code GraphQueryService} 가 같은 이유로 {@code alert.service.TankAccessGuard} 를 쓴다.
     *
     * <p>캐시하지 않는다 — 그쪽이 캐시하지 않기로 한 이유가 그대로 적용된다
     * ({@code SpeciesThresholdResolver} javadoc).
     */
    private final SpeciesThresholdResolver thresholdResolver;

    /**
     * 이 시간을 넘게 못 받은 값은 {@code stale} 이다.
     *
     * <p>기본 60초 근거(2026-07-30 실측) — Pico 는 정상일 때 <b>5초 주기</b>로 보낸다.
     * 60초면 12번 연속 빠진 것이라 "지금 값이 아니다" 로 보는 게 맞다.
     *
     * <p>⚠️ Pico 는 현재 5~10분 단위로 {@code exceeded timeout} 이 반복되고 사이클이 11~12분이다.
     * 그래서 이 임계값이면 <b>stale=true 가 자주 뜬다. 그게 사실이므로 의도한 동작이다.</b>
     * 임계값을 올려 감추면 "죽은 기기의 옛 값" 을 현재값으로 보여주게 된다 — 이 필드의 존재 이유가 사라진다.
     */
    @Value("${sensor.stale-threshold-seconds:60}")
    private long staleThresholdSeconds;

    /**
     * 파티션 프루닝용 하한을 지금으로부터 얼마나 뒤로 잡을지.
     *
     * <p>{@code latest} 는 "가장 최근 값" 이라 원칙적으로 기간 제한이 없어야 하지만,
     * 조건이 없으면 전 파티션을 스캔한다. 7일이면 고장난 센서의 마지막 값도 대개 잡히고
     * 파티션은 한두 개만 읽는다. 이보다 오래된 값밖에 없는 센서는 응답에서 빠지는데,
     * 그 경우 "7일 넘게 값이 없다" 가 사실이므로 빠지는 것이 맞다.
     */
    @Value("${sensor.latest-lookback-days:7}")
    private long latestLookbackDays;

    /**
     * 기기 시계 오차 허용치. 이력 조회의 <b>상한</b>에 더한다.
     *
     * <p>🔴 이게 없으면 이력 조회가 <b>항상 빈 배열</b>을 돌려준다.
     * Pico 의 {@code measuredAt} 이 실제보다 정확히 +9시간이라
     * {@code measured_at < now} 조건에 단 한 행도 걸리지 않기 때문이다.
     *
     * <p>상한을 넓혀도 점 개수는 늘지 않는다 — GROUP BY 는 <b>데이터가 있는 버킷만</b> 만들고,
     * 5초 주기 1시간치는 어차피 30초 버킷 120개다. 창만 넓어질 뿐이다.
     *
     * <p>HW 가 시계를 고치면 0 으로 내리고 결국 이 설정을 지워야 한다.
     * 참고로 AI(Jetson)는 이미 정확한 UTC+Z 를 보낸다 — 즉 이건 Pico 하나만의 문제다.
     */
    @Value("${sensor.clock-skew-tolerance-hours:12}")
    private long clockSkewToleranceHours;

    /**
     * 센서별 최신 1건씩.
     *
     * <p>{@code readOnly = true} 인 이유 — 조회 전용이라 Hibernate 의 더티 체킹과 flush 를 끈다.
     * 5초마다 폴링될 엔드포인트라 이 차이가 누적된다.
     */
    @Transactional(readOnly = true)
    public SensorLatestResponse getLatest(Long tankId) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime prunedFrom = now.minusDays(latestLookbackDays);

        List<LatestReading> rows = sensorReadingRepository.findLatestPerSensor(tankId, prunedFrom);

        // 어종이 0행이면 빈 맵이 온다. 그때는 stage 가 전부 null 이고 그게 정직한 상태다 —
        // 판정 기준이 없는데 "정상" 을 지어내지 않는다.
        Map<SensorType, ThresholdBand> bands = thresholdResolver.resolve(tankId);
        TankLevelState levelState = levelStateOf(rows);

        List<SensorLatestResponse.Item> items = rows.stream()
                .map(r -> toItem(r, now, bands, levelState))
                // 센서 순서를 고정한다. DB 가 돌려주는 순서에 기대면 화면 항목이 요청마다 흔들린다.
                .sorted(Comparator.comparing(SensorLatestResponse.Item::sensorType))
                .toList();

        return new SensorLatestResponse(tankId, now, items);
    }

    /**
     * 최신 수위 행 → 수위 등급. <b>수위·염도 두 칸의 {@code stage} 가 여기서 나온다.</b>
     *
     * <p>염도 행에는 등급이 안 적혀 있다({@code status='DERIVED'}). 되찾는 유일한 길이
     * 같은 telemetry 가 만든 수위 행의 코드이고, 그 왕복은 {@code TankLevelState} 가 소유한다.
     *
     * <p>⚠️ 두 행이 <b>같은 메시지에서 왔다고 보장할 수는 없다.</b> 센서별로 각각 최신
     * 1건이라 이론적으로는 수위 행만 새로 들어온 순간이 있다. 하지만 둘은 같은 payload 에서
     * 함께 만들어지므로(하나가 있으면 다른 하나도 있다) 어긋나는 창은 한 메시지 폭이고,
     * 그 폭에서 틀리더라도 표시가 한 틱 늦는 것뿐이다. 판정({@code stage})은 염도 <b>값</b>으로
     * 하므로 이 값에 매달려 있지 않다.
     */
    private TankLevelState levelStateOf(List<LatestReading> rows) {
        for (LatestReading r : rows) {
            if (SensorType.WATER_LEVEL.name().equals(r.getSensorType())) {
                return TankLevelState.ofLevelCode(r.getValue());
            }
        }
        return null;
    }

    private SensorLatestResponse.Item toItem(LatestReading r, LocalDateTime now,
                                             Map<SensorType, ThresholdBand> bands,
                                             TankLevelState levelState) {
        // 신선도는 received_at(우리 시계)으로 잰다. measured_at 으로 재면 Pico 시계가
        // +9시간 미래라 ageSeconds 가 -32400 이 나오고 stale 판정이 영원히 false 가 된다.
        long ageSeconds = Duration.between(r.getReceivedAt(), now).getSeconds();
        long skewSeconds = Duration.between(r.getReceivedAt(), r.getMeasuredAt()).getSeconds();

        SensorType sensorType = SensorType.valueOf(r.getSensorType());

        return new SensorLatestResponse.Item(
                sensorType,
                r.getValue(),
                r.getUnit(),
                r.getStatus(),
                r.getMeasuredAt(),
                r.getReceivedAt(),
                ageSeconds,
                ageSeconds > staleThresholdSeconds,
                skewSeconds,
                stageOf(sensorType, r.getValue(), bands, levelState),
                sensorType == SensorType.SALINITY ? levelState : null,
                sgOf(sensorType, r.getValue())
        );
    }

    /**
     * 염도를 <b>비중(SG)</b> 으로도 내려준다({@code S15P11E205-271}).
     *
     * <h2>왜 두 단위를 다 주나</h2>
     *
     * <p>사용자가 비중계로 읽고 입력하는 값이 SG 다(온보딩·수동 제어의 염도 입력칸).
     * 화면이 ppt 로만 보여주면 <b>자기가 넣은 값과 화면의 값이 다른 단위</b>라
     * 1.023 을 저장했는데 30.56 이 뜬다. 그래서 표시는 SG 로 한다.
     *
     * <p>{@code value}(ppt)를 그대로 두는 이유 — 판정 구간이
     * {@code marine_species.salinity_min/max}(26.60~33.20 ppt)라 도감과 나란히 보려면 필요하고,
     * 그래프·집계도 ppt 로 쌓여 있다. {@code SalinityBaselineResponse} 가 이미 같은 이유로
     * {@code sg}·{@code ppt} 를 둘 다 내린다.
     *
     * <p>🔴 <b>환산은 서버에서만 한다.</b> {@link SalinityUnits#toSg} 가 유일한 자리다 —
     * 앱이 환산을 구현하면 앵커(1.020=26.60 · 1.025=33.20)가 두 벌이 되고, 그중 하나는
     * 앵커가 바뀌는 날 반드시 남는다.
     *
     * @return 염도가 아니거나 값이 없으면 {@code null} — 다른 센서에는 SG 라는 개념이 없다
     */
    private BigDecimal sgOf(SensorType sensorType, BigDecimal value) {
        if (sensorType != SensorType.SALINITY || value == null) {
            return null;
        }
        return SalinityUnits.toSg(value);
    }

    /**
     * 이 센서의 표시 등급. 판정 기준이 없으면 {@code null} 이다.
     *
     * <h2>🔴 수위와 염도는 <b>같은 등급</b>을 받는다 (S15P11E205-258)</h2>
     *
     * <p>염도는 수위에서 역산한 값이라({@code SalinityCalculator}) 원인이 하나다. 그런데 등급을
     * 각자 계산하면 <b>한 사건에 화면이 두 등급을 말한다</b> — 수위 {@code CAUTION} 구간의
     * 염도 35.3853 ppt 는 도감 여유폭 상한 35.20 을 넘어 "위험" 으로 나온다.
     * 그래서 염도 등급도 {@code TankLevelState.stage()} 에서 가져온다({@link SalinityEstimate}).
     *
     * <p>{@code null} 이 나오는 경우가 셋이다.
     * <pre>
     * 보충통          어항 수위가 아니라 보충통 잔량이라 어항 등급과 무관하다
     * 암모니아        등급이 {@code status} 칸에 이름 그대로 있어 한 번 더 접을 이유가 없다
     * 어종 0행        수온·pH 는 도감이 없으면 판정 기준이 없다 — 수위·염도는 영향받지 않는다
     * </pre>
     */
    private Stage stageOf(SensorType sensorType, BigDecimal value,
                          Map<SensorType, ThresholdBand> bands, TankLevelState levelState) {

        // 수위와 염도는 물리 등급이 정본이다. 도감을 보지 않으므로 어종이 0행이어도 등급이 나온다.
        if (sensorType == SensorType.WATER_LEVEL || sensorType == SensorType.SALINITY) {
            return levelState == null ? null : levelState.stage();
        }

        ThresholdBand band = bands.get(sensorType);
        return band == null || value == null ? null : Stage.of(band.classify(value));
    }

    /**
     * 기간별 이력을 즉석 GROUP BY 로 다운샘플한다.
     *
     * <p>범위 값은 여기서 계산해 바인딩한다. 상한에 {@link #clockSkewToleranceHours} 를 더하는
     * 이유는 필드 주석에 있다 — 안 더하면 Pico 데이터가 전부 걸러진다.
     */
    @Transactional(readOnly = true)
    public SensorHistoryResponse getHistory(Long tankId, SensorType sensorType, Period period) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime from = now.minus(period.window());
        LocalDateTime to = now.plusHours(clockSkewToleranceHours);

        List<SensorHistoryResponse.Point> points = sensorReadingRepository
                .findHistoryBuckets(tankId, sensorType.name(), from, to, period.bucketSeconds())
                .stream()
                .map(this::toPoint)
                .toList();

        if (points.isEmpty()) {
            // 빈 결과는 정상일 수도(기간에 데이터 없음), 시계 오차 때문일 수도 있다.
            // 둘을 구분하려면 창 경계가 로그에 있어야 한다.
            log.debug("[sensor] 이력 없음 tankId={} sensorType={} period={} from={} to={}",
                    tankId, sensorType, period.code(), from, to);
        }

        return new SensorHistoryResponse(
                tankId, sensorType, period.code(), period.bucketSeconds(),
                from, to, points.size(), points);
    }

    private SensorHistoryResponse.Point toPoint(HistoryBucket b) {
        return new SensorHistoryResponse.Point(
                b.getBucket(), b.getAvgValue(), b.getMinValue(), b.getMaxValue(), b.getSampleCount());
    }
}
