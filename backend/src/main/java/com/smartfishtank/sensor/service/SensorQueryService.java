package com.smartfishtank.sensor.service;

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

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;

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

        List<SensorLatestResponse.Item> items = sensorReadingRepository
                .findLatestPerSensor(tankId, prunedFrom).stream()
                .map(r -> toItem(r, now))
                // 센서 순서를 고정한다. DB 가 돌려주는 순서에 기대면 화면 항목이 요청마다 흔들린다.
                .sorted(Comparator.comparing(SensorLatestResponse.Item::sensorType))
                .toList();

        return new SensorLatestResponse(tankId, now, items);
    }

    private SensorLatestResponse.Item toItem(LatestReading r, LocalDateTime now) {
        // 신선도는 received_at(우리 시계)으로 잰다. measured_at 으로 재면 Pico 시계가
        // +9시간 미래라 ageSeconds 가 -32400 이 나오고 stale 판정이 영원히 false 가 된다.
        long ageSeconds = Duration.between(r.getReceivedAt(), now).getSeconds();
        long skewSeconds = Duration.between(r.getReceivedAt(), r.getMeasuredAt()).getSeconds();

        return new SensorLatestResponse.Item(
                SensorType.valueOf(r.getSensorType()),
                r.getValue(),
                r.getUnit(),
                r.getStatus(),
                r.getMeasuredAt(),
                r.getReceivedAt(),
                ageSeconds,
                ageSeconds > staleThresholdSeconds,
                skewSeconds
        );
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
