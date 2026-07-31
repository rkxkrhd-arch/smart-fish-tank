package com.smartfishtank.sensor.dto;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;

import java.time.Duration;

/**
 * 이력 조회 기간과 버킷 크기. 계약은 {@code docs/api-spec/endpoint-draft.md} 의 {@code Period} 다.
 *
 * <p><b>버킷 크기는 "점 개수를 200~500 으로 고정" 하는 값으로 정했다.</b>
 * 5초 주기 원본을 그대로 내려보내면 24시간이 17,280 점이라 JSON 이 수백 KB 가 되고
 * 모바일에서 렌더링이 불가능하다.
 *
 * <pre>
 *   period  버킷    점 개수   원본 점 개수
 *   1h      30초     120        720
 *   24h     5분      288     17,280
 *   7d      1시간    168    120,960
 *   30d     6시간    120    518,400
 *   90d     1일       90
 *   1y      1일      365
 * </pre>
 *
 * <p><b>문서상 소스는 {@code _1m}/{@code _1h}/{@code _1d} 롤업 테이블이지만 아무도 채우지 않는다.</b>
 * 그래서 지금은 원본 {@code sensor_reading} 에 즉석 {@code GROUP BY} 로 집계한다.
 * 롤업 잡을 만들지 않은 이유는 지각 데이터와 기기 시계 버그다 —
 * "직전 1분을 집계" 하는 잡을 돌리면 Pico 시계가 +9시간 미래라 빈 버킷만 나온다.
 *
 * <p>응답 형식을 {@code {bucket, avg, min, max, count}} 로 고정해 두었으므로
 * 나중에 소스를 롤업 테이블로 바꿔도 <b>API 계약은 바뀌지 않는다</b>(롤업 테이블의 컬럼 구성과 동일하다).
 *
 * <p>⚠️ {@code bucketSeconds} 는 반드시 86400 의 약수여야 한다. 버킷 경계를 자정 기준
 * "하루 안에서의 초" 로 계산하기 때문이다({@code SensorReadingRepository} 참조).
 */
public enum Period {

    H1("1h", Duration.ofHours(1), 30),
    H24("24h", Duration.ofHours(24), 300),
    D7("7d", Duration.ofDays(7), 3_600),
    D30("30d", Duration.ofDays(30), 21_600),
    D90("90d", Duration.ofDays(90), 86_400),
    Y1("1y", Duration.ofDays(365), 86_400);

    private final String code;
    private final Duration window;
    private final int bucketSeconds;

    Period(String code, Duration window, int bucketSeconds) {
        this.code = code;
        this.window = window;
        this.bucketSeconds = bucketSeconds;
    }

    public String code() {
        return code;
    }

    public Duration window() {
        return window;
    }

    public int bucketSeconds() {
        return bucketSeconds;
    }

    /**
     * {@code ?period=24h} 같은 쿼리 파라미터를 해석한다. 생략하면 {@code 24h} 다.
     *
     * <p>대소문자를 가리지 않는다. 잘못된 값은 <b>400</b> 이다 — 조용히 기본값으로 떨어뜨리지 않는다.
     * 오타가 난 요청이 "왜 24시간 그래프가 아니지" 로 돌아오는 것을 막는다.
     *
     * <p>{@code IllegalArgumentException} 이 아니라 {@link BusinessException} 을 던지는 이유 —
     * {@code GlobalExceptionHandler} 는 {@code IllegalArgumentException} 을 잡지 않아서
     * catch-all 로 떨어져 <b>500</b> 이 된다(실측 확인). 그 핸들러에
     * {@code IllegalArgumentException} 을 추가하는 방법도 있지만, 그러면 내부 버그에서 나온
     * 예외까지 전부 400 이 되어 진짜 서버 오류를 클라이언트 잘못으로 감춘다.
     */
    public static Period from(String raw) {
        if (raw == null || raw.isBlank()) {
            return H24;
        }
        for (Period p : values()) {
            if (p.code.equalsIgnoreCase(raw)) {
                return p;
            }
        }
        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE,
                "지원하지 않는 period: " + raw + " (가능: 1h, 24h, 7d, 30d, 90d, 1y)");
    }
}
