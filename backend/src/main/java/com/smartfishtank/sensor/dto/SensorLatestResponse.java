package com.smartfishtank.sensor.dto;

import com.smartfishtank.sensor.entity.SensorType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * {@code GET /api/v1/tanks/{tankId}/sensors/latest} 응답.
 *
 * <p>센서별로 <b>각각</b> 최신 1건을 담는다. "최신 {@code measured_at} 의 행 전부" 가 아니다 —
 * 지금 {@code PH}·{@code AMMONIA} 센서가 고장나 <b>행 자체가 없어서</b> 그렇게 하면 두 센서가 통째로 빠진다.
 * 센서별로 뽑아야 "pH 는 3시간 전 값" 같은 표현이 가능하다.
 */
public record SensorLatestResponse(
        Long tankId,
        LocalDateTime serverTime,
        List<Item> sensors
) {

    /**
     * @param ageSeconds 이 값을 <b>우리가 받은 지</b> 몇 초 지났나. {@code received_at} 기준이다.
     *                   {@code measured_at} 을 쓰지 않는 이유는 Pico 시계가 +9시간 미래라
     *                   음수가 나오기 때문이다. {@code received_at} 은 우리 시계라 기기 버그에 면역이다.
     * @param stale      {@code ageSeconds} 가 임계값을 넘었나. <b>기기가 죽었을 때 옛 값을
     *                   현재값처럼 보여주는 것을 막는 유일한 방어선이다.</b>
     *                   telemetry 가 {@code retain=true} 라 Pico 가 꺼져 있어도 앱 재시작 때
     *                   낡은 값이 "현재값" 으로 재배달된다 — 2026-07-30 실측으로 확인했다.
     * @param clockSkewSeconds {@code measuredAt - receivedAt}. 기기 시계가 얼마나 어긋났는지 그대로 노출한다.
     *                   Pico 는 현재 약 +32,400초(9시간)다. 0 에 가까워지면 HW 가 고친 것이다.
     */
    public record Item(
            SensorType sensorType,
            BigDecimal value,
            String unit,
            String status,
            LocalDateTime measuredAt,
            LocalDateTime receivedAt,
            long ageSeconds,
            boolean stale,
            long clockSkewSeconds
    ) {
    }
}
