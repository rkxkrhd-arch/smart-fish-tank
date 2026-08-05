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
 * @param active   자동 급여 사용 여부. {@code control/config} 의 {@code feeder} 키로 나가
 *                 <b>예약 실행만</b> 막는다. 저장된 시각·급여량은 지우지 않는다
 */
public record FeedingSettings(LocalTime feedTime, BigDecimal amountG, boolean active) {

    /** 설정 행이 없거나 급여를 설정한 적 없는 어항의 기본값. */
    public static FeedingSettings none() {
        return new FeedingSettings(null, null, false);
    }

    /**
     * 기기에 내려보낼 값이 갖춰졌는가 — <b>시각과 급여량이 둘 다 있는가</b>.
     *
     * <h2>🔴 {@code active} 를 보지 않는다 (S15P11E205-257)</h2>
     *
     * <p>이전에는 {@code active &&} 가 앞에 붙어 있었고, 그래서 자동 급여를 끄면
     * {@code config/feeder/schedules} 에 <b>빈 배열</b>이 발행됐다. 계약서 99-100행이
     * 그것을 금지한다 — 빈 배열은 기기에 저장된 급여량까지 지우고, 그러면
     * <b>수동 급여까지 불가능</b>해진다(수동 급여 명령에 급여량이 실리지 않으므로).
     *
     * <p>이제 이 판단은 "예약을 발행할 수 있는가" 이고, <b>켜져 있는가는 별개</b>다.
     * ON/OFF 는 {@link FeederAutoFeedMessage} 가 {@code control/config} 로 따로 보낸다.
     *
     * <p>수동 급여도 이 값을 본다 — 기기가 저장된 급여량으로 급여하므로,
     * 한 번도 발행된 적 없으면 기기에 급여량이 없다.
     */
    public boolean isPublishable() {
        return feedTime != null && amountG != null
                && amountG.compareTo(BigDecimal.ZERO) > 0;
    }
}
