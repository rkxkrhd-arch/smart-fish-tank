package com.smartfishtank.control.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

import java.math.BigDecimal;

/**
 * {@code POST /api/v1/tanks/{tankId}/feed} 요청 본문. <b>전체가 선택이다.</b>
 *
 * <p>화면에서 입력한 급여량을 그대로 보낸다(2026-08-04 결정 — FE 가 값을 준다).
 *
 * <h2>왜 본문 전체를 {@code required = false} 로 두나</h2>
 *
 * <p>{@code amountG} 를 생략하면 <b>저장된 급여 설정</b>({@code tank_setting.feed_amount_g}),
 * 그것도 없으면 서버 기본값(0.5g — 임의값)으로 내려간다.
 * 즉 <b>본문 없이 부르던 기존 호출이 그대로 동작한다.</b>
 *
 * <p>이 폴백 사슬이 필요한 이유 — 급여기는 <b>초</b> 단위로만 받는다. 양이 정해지지 않으면
 * 명령을 만들 수 없고, 0초를 보낼지 무한을 보낼지 알 수 없다. 그래서 어디서든 값을 얻어야 한다.
 *
 * @param amountG 급여량(그램). {@code null} 이면 저장된 설정 → 서버 기본값 순으로 대체된다
 */
public record FeedRequest(

        @DecimalMin(value = "0.01", message = "급여량은 0보다 커야 합니다.")
        @Digits(integer = 4, fraction = 2, message = "급여량은 소수점 두 자리까지 가능합니다.")
        BigDecimal amountG
) {

    /** 본문이 아예 없을 때 쓰는 값. {@code null} 분기를 호출부에 흘리지 않는다. */
    public static FeedRequest empty() {
        return new FeedRequest(null);
    }
}
