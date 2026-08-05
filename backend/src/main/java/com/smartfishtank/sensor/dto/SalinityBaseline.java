package com.smartfishtank.sensor.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code tank_setting} 에 저장된 기준 염도 한 건. <b>저장 단위 그대로(ppt)</b> 들고 있다.
 *
 * <p>SG 로 바꾸는 것은 응답을 만드는 자리({@code SalinityBaselineResponse})에서만 한다 —
 * 저장·계산은 ppt, 입력·표시는 SG 라는 경계를 이 record 가 넘지 않는다.
 *
 * @param ppt        기준 염도(ppt). <b>{@code null} 일 수 있다</b> — 행은 있는데 염도를
 *                   설정한 적 없는 어항이다. 온보딩에서 염도를 안 보내도 다른 도메인
 *                   ({@code auto_control_*} · {@code feed_*})이 행을 만들 수 있다
 * @param baselineAt 그 값이 정해진 시각(UTC). {@code ppt} 가 {@code null} 이면 함께 {@code null} 이다
 */
public record SalinityBaseline(BigDecimal ppt, LocalDateTime baselineAt) {

    /** 염도가 실제로 설정돼 있는가. 행의 유무와 다르다. */
    public boolean isSet() {
        return ppt != null;
    }
}
