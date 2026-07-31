package com.smartfishtank.sensor.dto;

import com.smartfishtank.sensor.entity.SensorType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * {@code GET /api/v1/tanks/{tankId}/sensors/history} 응답.
 *
 * <p><b>{@code points} 의 형식을 {@code {bucket, avg, min, max, count}} 로 고정한다.</b>
 * 이것이 {@code sensor_reading_1m}/{@code _1h}/{@code _1d} 롤업 테이블의 컬럼 구성과 같아서,
 * 나중에 데이터 소스를 롤업 테이블로 바꿔도 <b>API 계약이 바뀌지 않는다.</b>
 *
 * <p>빈 버킷은 <b>내려보내지 않는다.</b> {@code GROUP BY} 는 데이터가 있는 버킷만 만든다.
 * Pico 가 5~10분 단위로 끊기므로 실제로 구멍이 자주 생기고, 그것을 0 으로 채우면
 * "수온이 0도로 떨어졌다" 로 보인다. 구멍은 구멍으로 두고 클라이언트가 선을 끊어 그려야 한다.
 */
public record SensorHistoryResponse(
        Long tankId,
        SensorType sensorType,
        String period,
        int bucketSeconds,
        LocalDateTime from,
        LocalDateTime to,
        int pointCount,
        List<Point> points
) {

    /**
     * @param bucket 버킷 시작 시각. {@code measured_at} 을 {@code bucketSeconds} 단위로 절삭한 값이다.
     *               ⚠️ Pico 시계가 +9시간 미래라 <b>현재 이 값도 +9시간 미래다.</b>
     *               HW 가 시계를 고치면 자동으로 정상이 된다 — 서버에서 보정하지 않는다
     *               (보정하면 나중에 고쳐졌을 때 이중 보정이 된다).
     * @param count  그 버킷에 실제로 들어온 원본 행 수. 5초 주기라 30초 버킷이면 6 이 정상이고,
     *               그보다 작으면 그 구간에 유실이 있었다는 뜻이다. 진단에 쓸 수 있게 노출한다.
     */
    public record Point(
            LocalDateTime bucket,
            BigDecimal avg,
            BigDecimal min,
            BigDecimal max,
            long count
    ) {
    }
}
