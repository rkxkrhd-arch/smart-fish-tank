package com.smartfishtank.control.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * 급여 예약 수정 요청 (PATCH).
 *
 * <p>모든 필드가 선택이다. {@code null} 은 "비우기" 가 아니라 <b>"바꾸지 않는다"</b> 이다 —
 * 세 컬럼 모두 DB 가 {@code NOT NULL} 이라 애초에 비울 수도 없다.
 */
public record FeedingScheduleUpdateRequest(

        @JsonFormat(pattern = "HH:mm")
        LocalTime feedTime,

        @DecimalMin(value = "0.01", message = "급여량은 0보다 커야 합니다.")
        @Digits(integer = 4, fraction = 2, message = "급여량은 소수점 두 자리까지 가능합니다.")
        BigDecimal amountG,

        Boolean active
) {
}
