package com.smartfishtank.control.dto;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * 급여 설정. {@code tank_setting} 의 {@code feed_time}·{@code feed_amount_g}·
 * {@code auto_control_feed} 다({@code feed_active} 였던 것을 {@code V20260805_252} 가 개명했다 —
 * 대시보드가 장치 네 칸을 하나의 자동제어 기준으로 읽기 때문이다).
 *
 * <h2>왜 {@code tank_setting} 인가 (S15P11E205-249)</h2>
 *
 * <p>{@code feeding_schedule} 테이블을 없애고 어항당 1행으로 접었다. 근거는
 * {@code V20260805_249} 주석에 있다 — 요지는 <b>어항당 N개 예약이 실제로 동작한 적이 없다</b>는 것이다.
 * 화면에 목록 UI 가 없고, 엔드포인트 4개 중 FE 가 부르는 것이 0개였고,
 * 예약 이력 기록이 {@code uq_event_cause} UNIQUE 에 막혀 2회차부터 폐기됐다.
 *
 * <h2>🔴 {@code feedTime} 은 벽시계다</h2>
 *
 * <p>{@code TIME} 컬럼이고 "매일 18:00" 이라는 <b>반복 규칙</b>이다. 순간이 아니다.
 * 그래서 UTC 정렬 대상이 아니다 — {@code V20260803_243} 이 22개 컬럼을 -9시간 시프트할 때
 * 이 값을 일부러 제외한 것과 같은 이유다. <b>여기에 타임존 변환을 넣지 마라.</b>
 *
 * @param feedTime 급여 시각. 설정한 적 없으면 {@code null}
 * @param amountG  급여량(그램). 설정한 적 없으면 {@code null}
 * @param active   자동 급여 사용 여부. {@code false} 면 발행 목록이 빈 배열이 되어 기기가 예약을 잊는다
 */
public record FeedingSettings(LocalTime feedTime, BigDecimal amountG, boolean active) {

    /** 설정 행이 없거나 급여를 설정한 적 없는 어항의 기본값. */
    public static FeedingSettings none() {
        return new FeedingSettings(null, null, false);
    }

    /**
     * 기기에 내려보낼 수 있는 상태인가.
     *
     * <p>{@code active} 만으로는 부족하다 — 시각이나 양이 없으면 명령을 만들 수 없다.
     * 셋을 함께 보는 판단을 호출자마다 반복하지 않도록 여기 둔다.
     */
    public boolean isPublishable() {
        return active && feedTime != null && amountG != null
                && amountG.compareTo(BigDecimal.ZERO) > 0;
    }
}
