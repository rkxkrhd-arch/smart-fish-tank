package com.smartfishtank.control.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * 급여 예약 등록 요청.
 *
 * @param feedTime 매일 반복되는 <b>한국 시간 벽시계</b> 시각. {@code "09:00"}
 * @param amountG  급여량(그램). 생략하면 서버 기본값(0.5g — 임의값)
 * @param active   생략하면 활성
 */
public record FeedingScheduleCreateRequest(

        // TIME 컬럼이라 초는 의미가 없다. HH:mm 으로 고정해 FE 와 형식을 못박는다.
        @NotNull(message = "급여 시각은 필수입니다.")
        @JsonFormat(pattern = "HH:mm")
        LocalTime feedTime,

        // DECIMAL(6,2) — 정수 4자리 + 소수 2자리를 넘으면 DB 가 거부하므로 미리 막는다.
        @DecimalMin(value = "0.01", message = "급여량은 0보다 커야 합니다.")
        @Digits(integer = 4, fraction = 2, message = "급여량은 소수점 두 자리까지 가능합니다.")
        BigDecimal amountG,

        Boolean active
) {
}
