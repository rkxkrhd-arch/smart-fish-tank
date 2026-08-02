package com.smartfishtank.graph.dto;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 그래프 본문의 버킷 크기. 화면의 시간/일 토글에 1:1로 대응한다.
 *
 * <p>한 화면은 <b>10칸</b>이다 — 시간 토글이면 10시간, 일 토글이면 10일.
 * 왼쪽으로 스와이프하면 이전 10칸을 더 받는다(커서 페이징).
 *
 * <p>⚠️ <b>요약 통계는 이 토글과 무관하다.</b> 토글을 바꿔도 최고·평균·최저는 안 변한다 —
 * 언제나 현재 시각 기준 24시간이다. 여기 값을 요약 쿼리에 끌어 쓰지 마라.
 */
public enum GraphInterval {

    HOUR(Duration.ofHours(1)),
    DAY(Duration.ofDays(1));

    /**
     * 한국 시각 오프셋. 저장값은 UTC({@code received_at} = 서버가 찍은 UTC)인데
     * 사용자가 보는 "하루" 는 KST 자정 기준이라 {@link #DAY} 절삭에만 이 값이 필요하다.
     *
     * <p>{@code ZoneId.of("Asia/Seoul")} 대신 상수인 이유 — 한국은 서머타임이 없어
     * 오프셋이 +9로 고정이고, 존 변환을 끼우면 DB 에 바인딩할 {@code LocalDateTime} 을
     * 다시 뽑아내는 왕복이 생겨 오히려 실수하기 쉽다.
     */
    private static final long KST_OFFSET_HOURS = 9;

    private final Duration step;

    GraphInterval(Duration step) {
        this.step = step;
    }

    /** 버킷 하나의 길이. 창 크기는 {@code step × size} 다. */
    public Duration step() {
        return step;
    }

    /**
     * UTC 시각을 이 간격의 <b>버킷 시작</b>으로 절삭한다.
     *
     * <p><b>{@link #HOUR} 는 타임존을 신경 쓸 필요가 없다.</b> KST 오프셋이 정확히 +9시간
     * (분 단위 오프셋이 아님)이라 UTC 의 정시와 KST 의 정시가 같은 순간이다.
     *
     * <p><b>{@link #DAY} 는 반드시 KST 로 잘라야 한다.</b> UTC 자정으로 자르면 하루가
     * <b>KST 오전 9시에 시작</b>해서 일 그래프가 통째로 9시간 밀린다. 화면 축 라벨이
     * {@code "7/6"}·{@code "오늘"} 이라 사용자는 KST 자정을 기대한다.
     * 9시간 더해 자르고 다시 9시간 뺀다 — 결과는 여전히 UTC 축이라 그대로 바인딩할 수 있다.
     */
    public LocalDateTime truncate(LocalDateTime utc) {
        return switch (this) {
            case HOUR -> utc.truncatedTo(ChronoUnit.HOURS);
            case DAY -> utc.plusHours(KST_OFFSET_HOURS)
                    .truncatedTo(ChronoUnit.DAYS)
                    .minusHours(KST_OFFSET_HOURS);
        };
    }

    /**
     * {@code ?interval=hour} 같은 쿼리 파라미터를 해석한다. 생략하면 {@link #HOUR} 다.
     *
     * <p>잘못된 값은 <b>400</b> 이다 — 조용히 기본값으로 떨어뜨리지 않는다.
     * {@link com.smartfishtank.sensor.dto.Period#from(String)} 과 같은 이유로
     * {@code IllegalArgumentException} 이 아니라 {@link BusinessException} 을 던진다
     * (전자는 핸들러가 안 잡아서 500 이 된다).
     */
    public static GraphInterval from(String raw) {
        if (raw == null || raw.isBlank()) {
            return HOUR;
        }
        for (GraphInterval interval : values()) {
            if (interval.name().equalsIgnoreCase(raw)) {
                return interval;
            }
        }
        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE,
                "지원하지 않는 interval: " + raw + " (가능: HOUR, DAY)");
    }
}
