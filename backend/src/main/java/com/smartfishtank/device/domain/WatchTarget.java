package com.smartfishtank.device.domain;

import java.time.LocalDateTime;

/**
 * 감시 대상 어항 하나와, 그 어항에서 <b>확인된</b> 기기들.
 *
 * <h2>🔴 "붙어 있을 것 같은 기기" 가 아니라 "살아 있던 것을 본 기기" 다</h2>
 *
 * 온보딩({@code -221})이 사용자마다 어항을 만든다. 전 어항을 감시하면 하드웨어가 한 번도
 * 붙은 적 없는 어항까지 "기기 연결 끊김" 알림을 받는다 — 신규 사용자 전원에게 오탐이 나간다.
 * 그래서 대상을 만들 때 증거를 요구한다.
 *
 * <pre>
 * PICO    설정 watchdog.pico.tanks 에 적힌 어항만        (device 테이블에 행이 없어서)
 * JETSON  device 행이 ACTIVE 이고 last_seen_at 이 있는 어항만
 * </pre>
 *
 * <p>Jetson 쪽에서 {@code last_seen_at IS NULL} 을 제외하는 것이 핵심이다 —
 * {@code V20260730_1} 이 시드한 행은 heartbeat 를 한 번도 못 받았어도 존재한다.
 * 그 행까지 감시하면 브로커가 꺼져 있는 환경에서 곧바로 오탐이 난다.
 *
 * @param tankId           어항 식별자
 * @param pico             이 어항에 Pico 가 있는가. {@code false} 면 센서 수신을 조회하지 않는다
 * @param jetsonLastSeenAt Jetson 의 마지막 생존 신고(UTC). Jetson 이 없거나 한 번도 신고한 적이
 *                         없으면 {@code null} 이고, 그때는 Jetson 을 판정하지 않는다
 */
public record WatchTarget(long tankId, boolean pico, LocalDateTime jetsonLastSeenAt) {

    /** Jetson 을 판정할 근거가 있는가. */
    public boolean hasJetson() {
        return jetsonLastSeenAt != null;
    }
}
