package com.smartfishtank.control.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * 급여 설정 조회·저장 응답.
 *
 * <p>{@code feedTime}·{@code amountG} 는 설정한 적 없으면 {@code null} 이다.
 * 화면은 그때 자기 기본값(18:00 등)을 보여 주면 되고, <b>서버가 기본값을 만들어 주지 않는다</b> —
 * 서버가 채워 주면 "사용자가 정한 값" 과 "우리가 지어낸 값" 이 구분되지 않는다.
 *
 * @param publishable 기기에 내려갈 수 있는 상태인가. {@code active} 가 켜져 있어도
 *                    시각이나 양이 없으면 {@code false} 다. 화면이 "설정 미완성" 을 표시할 근거다
 */
public record FeedingSettingResponse(

        @JsonFormat(pattern = "HH:mm")
        LocalTime feedTime,

        BigDecimal amountG,

        boolean active,

        boolean publishable
) {

    public static FeedingSettingResponse of(FeedingSettings s) {
        return new FeedingSettingResponse(s.feedTime(), s.amountG(), s.active(), s.isPublishable());
    }
}
