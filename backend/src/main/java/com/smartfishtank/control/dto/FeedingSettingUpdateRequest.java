package com.smartfishtank.control.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * {@code PUT /api/v1/tanks/{tankId}/feeding} 요청.
 *
 * <p>전체 교체다. 세 값이 모두 필요하다 — 일부만 보내는 것은 PATCH 의 의미이고,
 * 그러면 {@code false}·{@code null} 과 "안 보냄" 이 구분되지 않는다.
 * {@code AutoControlSettings} 가 boxed 타입을 쓰는 것과 같은 이유다.
 *
 * @param feedTime 급여 시각. {@code "18:00"} 형식
 * @param amountG  급여량(그램)
 * @param active   자동 급여 사용 여부. {@code false} 면 기기에 빈 목록이 내려가 예약이 지워진다
 */
public record FeedingSettingUpdateRequest(

        /**
         * {@code HH:mm} 24시간 표기.
         *
         * <p>🔴 <b>벽시계다.</b> 타임존을 붙이지 마라 — "매일 18:00" 은 반복 규칙이고
         * 순간이 아니다. 기기가 자기 시계로 판단한다({@code FeedingSettings} javadoc).
         */
        @NotNull(message = "feedTime 은 필수입니다.")
        @JsonFormat(pattern = "HH:mm")
        LocalTime feedTime,

        @NotNull(message = "amountG 는 필수입니다.")
        @DecimalMin(value = "0.01", message = "급여량은 0보다 커야 합니다.")
        @Digits(integer = 4, fraction = 2, message = "급여량은 소수점 두 자리까지 가능합니다.")
        BigDecimal amountG,

        @NotNull(message = "active 는 필수입니다.")
        Boolean active
) {

    public FeedingSettings toSettings() {
        return new FeedingSettings(feedTime, amountG, Boolean.TRUE.equals(active));
    }
}
