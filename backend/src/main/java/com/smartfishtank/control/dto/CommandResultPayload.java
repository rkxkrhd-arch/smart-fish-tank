package com.smartfishtank.control.dto;

/**
 * {@code smartfishtank/e205/commands/result} 로 들어오는 JSON
 * ({@code FEEDER_MQTT_CONTRACT.md} 5장).
 *
 * <pre>
 * 성공  {"commandId":"feed-123","success":true}
 * 실패  {"commandId":"feed-123","success":false,"reason":"SCHEDULE_NOT_CONFIGURED"}
 * </pre>
 *
 * <h2>🔴 {@code status} 문자열 → {@code success} 불리언 (S15P11E205-257)</h2>
 *
 * <p>계약서 5장이 성공 여부를 불리언 하나로 고정했다. 이전에는 {@code status:"SUCCESS"} 문자열을
 * 받아 우리가 판정했고, {@code scheduleId}·{@code durationSec}·{@code finishedAt} 도 함께 받았다.
 * 계약서 페이로드에는 그 세 필드가 없다.
 *
 * <p>⚠️ 이 저장소에 커밋된 펌웨어는 <b>여전히 {@code status} 를 보낸다</b>
 * ({@code smartFishTank_HW/main.py:479-491} — {@code status} 는
 * {@code ACCEPTED}/{@code SUCCESS}/{@code FAILED}/{@code REJECTED}/{@code DUPLICATE}).
 * 계약서를 정본으로 삼기로 했으므로({@code S15P11E205-257} 결정) {@code success} 를 읽는다.
 * <b>HW 팀 갱신 전에는 {@code success} 가 {@code null} 로 들어온다</b> —
 * 그때 조용히 실패 처리하지 않고 로그에 원문을 남기려고 {@code Boolean}(nullable)로 받는다.
 *
 * <h2>{@code commandId} 는 문자열이다</h2>
 *
 * <p>우리가 보낸 값({@code "feed-{command_id}"})이 그대로 돌아온다.
 * {@code Long} 으로 받으면 접두사 때문에 <b>파싱 단계에서</b> 예외가 나고 payload 전체를 잃는다.
 *
 * <p>모르는 필드가 더 와도 파싱은 통과한다 — 주입받는 {@code ObjectMapper} 가
 * {@code FAIL_ON_UNKNOWN_PROPERTIES=false} 이기 때문이다. 직접 {@code new ObjectMapper()} 를
 * 만들면 이 성질이 사라진다({@code VisionService.java:86-88}).
 *
 * @param commandId 우리가 보낸 명령 식별자. 예약 실행 결과는 오지 않는다(계약서 205행)
 * @param success   성공 여부. <b>{@code null} 이면 "모른다"</b> — 필드가 아예 없었다는 뜻이다
 * @param reason    실패 사유 코드({@code SCHEDULE_NOT_CONFIGURED} 등). 성공이면 없다
 */
public record CommandResultPayload(
        String commandId,
        Boolean success,
        String reason
) {

    /**
     * 성공으로 볼 것인가.
     *
     * <p>🔴 {@code null} 은 <b>실패</b>다. 모르는 값을 성공으로 오인하면
     * "급여 완료" 알림이 헛나간다 — 사용자는 사료가 나왔다고 믿는다.
     */
    public boolean isSuccess() {
        return Boolean.TRUE.equals(success);
    }
}
