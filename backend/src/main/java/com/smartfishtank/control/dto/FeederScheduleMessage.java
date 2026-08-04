package com.smartfishtank.control.dto;

import java.math.BigDecimal;

/**
 * 예약 목록의 항목 하나.
 *
 * @param scheduleId feeding_schedule.schedule_id
 * @param time       <b>한국 시간 벽시계</b> {@code "HH:mm"}. epoch·UTC 가 아니다 —
 *                   기기 시계가 어긋나도 로컬 시각 표시만 맞으면 동작하게 하려는 것이다
 * @param durationSec 모터 회전 시간(초)
 */
public record FeederScheduleMessage(
        Long scheduleId,
        String time,
        BigDecimal durationSec
) {
}
