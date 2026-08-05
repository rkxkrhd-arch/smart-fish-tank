package com.smartfishtank.control.dto;

/**
 * 수동 급여 명령 — {@code smartfishtank/e205/commands/feeder} 로 나가는 JSON.
 * <b>retain=false · QoS 1</b> ({@code FEEDER_MQTT_CONTRACT.md} 3장).
 *
 * <pre>
 * {"commandId":"feed-123","action":"FEED"}
 * </pre>
 *
 * <p>🔴 <b>retain 을 걸면 안 된다.</b> 재접속한 기기가 옛 명령을 다시 받아 <b>유령 급여</b>가 난다.
 * 펌웨어도 방어한다 — {@code main.py:616-620} 이 retained 명령을
 * {@code RETAINED_COMMAND_NOT_ALLOWED} 로 거부한다.
 *
 * <h2>🔴 급여량을 싣지 않는다 (S15P11E205-257)</h2>
 *
 * <p>계약서 129행 — 기기가 {@code config/feeder/schedules} 로 저장해 둔 {@code targetGrams} 를 쓴다.
 * 131-139행이 <b>보내지 않을 필드</b>를 명시했다:
 * {@code targetGrams} · {@code amountGrams} · {@code durationMs} · {@code durationSec} · {@code type}.
 *
 * <p>결과적으로 <b>수동 급여는 저장된 급여 설정에 의존한다.</b> 한 번도 저장하지 않았으면
 * 기기에 급여량이 없어 {@code SCHEDULE_NOT_CONFIGURED} 로 실패한다 —
 * 그래서 {@code FeederCommandService} 가 발행 전에 저장값 유무를 먼저 확인한다.
 *
 * <p>🔴 <b>커밋된 펌웨어는 반대로 급여량을 요구한다</b>
 * ({@code smartFishTank_HW/main.py:454-457} — {@code durationMs} 또는 {@code targetGrams} 가
 * 없으면 {@code "durationMs or targetGrams is required"} 로 {@code INVALID_DURATION} 거부).
 * 계약서를 정본으로 삼기로 했으므로({@code S15P11E205-257} 결정) 계약서를 따른다.
 * <b>HW 팀의 펌웨어 갱신이 전제다.</b>
 *
 * <h2>{@code commandId} 는 문자열이고 고유해야 한다</h2>
 *
 * <p>계약서 141행 — 같은 {@code commandId} 를 다시 보내면 중복으로 거부된다. 그게 안전장치다.
 * QoS 1 은 at-least-once 라 브로커가 같은 메시지를 두 번 보낼 수 있고 백엔드는 그걸 막을 수 없다.
 * 기기가 이 값으로 걸러 주지 않으면 <b>사료가 두 번 나간다.</b>
 *
 * @param commandId {@code "feed-{device_command.command_id}"}. auto-increment 라 재사용되지 않는다
 * @param action    고정 {@code "FEED"}. 중지는 {@code "STOP"} 이지만 아직 쓰지 않는다
 */
public record FeederCommandMessage(
        String commandId,
        String action
) {
    public static final String ACTION_FEED = "FEED";

    /** 수동 급여 명령의 {@code commandId} 접두사. 사람이 로그에서 알아보기 위한 것이다. */
    private static final String COMMAND_ID_PREFIX = "feed-";

    public static FeederCommandMessage feedNow(Long commandId) {
        return new FeederCommandMessage(COMMAND_ID_PREFIX + commandId, ACTION_FEED);
    }
}
