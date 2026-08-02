package com.smartfishtank.control.dto;

import java.math.BigDecimal;

/**
 * {@code smartfishtank/e205/commands/feeder} 로 나가는 JSON. <b>retain=false</b>.
 *
 * <p>retain 을 걸면 재접속한 기기가 옛 {@code FEED_NOW} 를 다시 받아 <b>유령 급여</b>가 난다
 * ({@code docs/api-spec/mqtt-topic-contract.md:119}).
 *
 * <p>{@code commandId} 는 급여기가 <b>중복 실행을 거르는 열쇠</b>다. MQTT QoS 1 은 at-least-once 라
 * 브로커가 같은 메시지를 두 번 보낼 수 있고, 그건 백엔드가 막을 수 없다 —
 * 우리는 한 번 보냈다고만 알기 때문이다. 급여기가 이 값을 기억해 거르지 않으면 사료가 두 번 나간다.
 * (거르는지 여부는 HW 회신 대기 중.)
 *
 * @param commandId   device_command.command_id. 재사용되지 않는다
 * @param type        고정 {@code "FEED_NOW"}
 * @param durationSec 모터 회전 시간(초). 그램이 아니다 — 환산은 백엔드가 끝냈다
 * @param issuedAt    발행 시각(KST 벽시계 + offset)
 */
public record FeederCommandMessage(
        Long commandId,
        String type,
        BigDecimal durationSec,
        String issuedAt
) {
    public static final String TYPE_FEED_NOW = "FEED_NOW";

    public static FeederCommandMessage feedNow(Long commandId, BigDecimal durationSec, String issuedAt) {
        return new FeederCommandMessage(commandId, TYPE_FEED_NOW, durationSec, issuedAt);
    }
}
