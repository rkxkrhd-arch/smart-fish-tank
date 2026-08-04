package com.smartfishtank.graph.service;

import com.smartfishtank.graph.repository.SensorRollupRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * {@code sensor_reading_1h} 롤업 적재 로직.
 *
 * <p><b>왜 이게 이 티켓에 들어오는가</b> — 롤업 테이블 세 개는 {@code V1__init.sql} 에 있지만
 * <b>채우는 코드가 레포 전체에 0건</b>이었다(실측). 테이블만 있고 배치가 없어서,
 * "닫힌 버킷은 롤업에서 읽는다" 는 전제대로 만들면 그래프가 <b>100% 빈 배열</b>이 된다.
 * 그래서 적재를 같이 만든다.
 *
 * <p><b>지각 데이터를 걱정하지 않아도 된다.</b> 버킷 축이 {@code received_at} 이라
 * "수신 시각이 나중에 바뀌는" 일이 원리적으로 없다. 한 시간이 지나면 그 버킷은 진짜로 닫힌다.
 * (축이 {@code measured_at} 이었다면 기기가 늦게 보낸 값이 이미 집계한 버킷에 끼어들어
 * 재집계가 필수였을 것이다.)
 *
 * <p><b>트리거는 이 클래스에 없다.</b> {@code @Scheduled}·기동 이벤트는
 * {@link SensorRollupScheduler} 가 들고 있고, 여기는 "언제" 를 인자로 받는다.
 * 그래야 시계를 목킹하지 않고 순수 단위 테스트를 쓸 수 있다 — 메모리 규율 때문에
 * 컨테이너 없는 테스트가 중요하다(설계서 §1.6).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SensorRollupService {

    private final SensorRollupRepository sensorRollupRepository;

    /**
     * 파티션 프루닝용 {@code measured_at} 하한을 {@code from} 에서 얼마나 더 당길지.
     *
     * <p>0 으로 내리지 마라. 지금은 기기 시계가 +9시간 미래라 {@code measured_at > received_at} 이지만
     * <b>HW 가 시계를 고치는 순간 부등호가 뒤집혀</b> 경계 행이 조용히 사라진다.
     * 파티션이 월 단위라 하루쯤 당겨도 프루닝 효과는 그대로다(EXPLAIN 실측 — 추가 비용 0).
     */
    @Value("${sensor.rollup.pruning-margin-days:1}")
    private long pruningMarginDays;

    /**
     * 닫힌 1시간 버킷들을 집계해 롤업 테이블에 반영한다.
     *
     * <p><b>진행 중인 버킷은 건드리지 않는다.</b> 상한을 {@code now} 가 아니라
     * <b>{@code now} 를 정시로 절삭한 값</b>으로 잡는 이유다. {@code now} 를 그대로 쓰면
     * 아직 5초 데이터가 들어오는 중인 현재 시각 버킷을 절반만 집계해 저장하게 되고,
     * 그 버킷을 조회하면 실제보다 표본이 적은 평균이 나온다.
     * 진행 중 버킷은 조회 시점에 원본에서 직접 계산한다.
     *
     * <p>멱등하다 — 같은 구간을 몇 번 돌려도 결과가 같다. 그래서 {@code lookback} 을
     * 넉넉히 잡아 재시작으로 생긴 구멍을 덮어도 부작용이 없다.
     *
     * @param now      기준 시각(UTC). 호출부가 주입한다 — 테스트에서 시계를 목킹하지 않기 위해서다.
     * @param lookback {@code now} 로부터 얼마나 뒤까지 다시 집계할지.
     * @return 영향받은 행 수. 갱신된 버킷은 MySQL 이 2로 세므로 버킷 개수와 일치하지 않는다.
     */
    @Transactional
    public int rollUpClosedHours(LocalDateTime now, Duration lookback) {
        LocalDateTime currentBucketStart = now.truncatedTo(ChronoUnit.HOURS);
        LocalDateTime from = currentBucketStart.minus(lookback).truncatedTo(ChronoUnit.HOURS);

        if (!from.isBefore(currentBucketStart)) {
            // lookback 이 0 이하면 닫힌 버킷이 하나도 없다. 빈 구간을 쿼리로 보내지 않는다.
            log.debug("[rollup] 닫힌 버킷 없음 now={} lookback={}", now, lookback);
            return 0;
        }

        LocalDateTime prunedFrom = from.minusDays(pruningMarginDays);
        int affected = sensorRollupRepository.upsertHourlyBuckets(from, currentBucketStart, prunedFrom);

        log.info("[rollup] 1h 롤업 반영 from={} to={} affectedRows={}", from, currentBucketStart, affected);
        return affected;
    }

    /**
     * 원본에 남아 있는 <b>전 구간</b>을 롤업으로 다시 만든다. 기동 시 한 번 부른다.
     *
     * <p><b>🔴 이건 "가짜 데이터 백필" 이 아니다.</b> 관제탑이 금지한 것은 <b>없는 값을 지어내는
     * 시드</b>다. 여기서 하는 일은 <b>이미 {@code sensor_reading} 에 실제로 들어와 있는 행을
     * 1시간 버킷으로 묶어 옮기는 것</b>이라 새 사실을 만들지 않는다. 이게 없으면
     * <b>배포 이전에 실제로 수신된 데이터가 그래프에서 영원히 안 보인다</b> —
     * 스케줄 잡은 앞으로 들어올 것만 처리하기 때문이다.
     *
     * <p>원본이 비어 있으면 아무것도 하지 않는다. 현재 DB 가 실제로 그 상태라 이 경로가 자주 탄다.
     *
     * @return 영향받은 행 수. 원본이 비었으면 0.
     */
    @Transactional
    public int rebuildAllFromRaw(LocalDateTime now) {
        LocalDateTime oldest = sensorRollupRepository.findOldestReceivedAt();
        if (oldest == null) {
            log.info("[rollup] 원본이 비어 있어 재집계할 것이 없다");
            return 0;
        }

        LocalDateTime currentBucketStart = now.truncatedTo(ChronoUnit.HOURS);
        // 가장 오래된 행이 속한 버킷부터 덮는다. 그 버킷을 통째로 다시 계산해야
        // 앞부분만 집계된 상태로 남지 않는다.
        Duration span = Duration.between(oldest.truncatedTo(ChronoUnit.HOURS), currentBucketStart);

        log.info("[rollup] 기동 재집계 시작 oldest={} span={}h", oldest, span.toHours());
        return rollUpClosedHours(now, span);
    }
}
