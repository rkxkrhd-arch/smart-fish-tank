package com.smartfishtank.control.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.smartfishtank.control.entity.FeedingSchedule;

import java.math.BigDecimal;
import java.time.LocalTime;

/** 급여 예약 1건 응답. */
public record FeedingScheduleResponse(
        Long scheduleId,
        @JsonFormat(pattern = "HH:mm") LocalTime feedTime,
        BigDecimal amountG,
        Boolean active
) {

    public static FeedingScheduleResponse from(FeedingSchedule schedule) {
        return new FeedingScheduleResponse(
                schedule.getScheduleId(),
                schedule.getFeedTime(),
                schedule.getAmountG(),
                schedule.getActive());
    }
}
