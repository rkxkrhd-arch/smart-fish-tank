package com.smartfishtank.control.dto;

import java.util.List;

/**
 * {@code smartfishtank/e205/status/feeder} 로 들어오는 JSON. <b>retain=true</b>.
 *
 * <p>retain 이라 <b>구독하는 순간 즉시 한 건이 배달되고, 앱이 재시작할 때마다 같은 옛 메시지가
 * 또 들어온다.</b> 즉 이건 "새 소식" 이 아니라 대개 "옛 소식" 이다 —
 * 받을 때마다 이벤트 행을 남기면 재시작할 때마다 이력이 늘어난다.
 *
 * @param state       {@code "ON"}/{@code "OFF"}. 모르는 값은 UNKNOWN 으로 처리한다
 * @param feedLocked  수질 때문에 급여가 잠겼는지. <b>담을 컬럼이 없어 오늘은 로그로만 남긴다</b>
 * @param feedLocks   잠금 사유 코드. HW 가 보낼지 미확정
 */
public record FeederStatusPayload(
        String state,
        Boolean feedLocked,
        List<String> feedLocks,
        String reportedAt
) {
}
