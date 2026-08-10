package com.smartfishtank.control.dto;

import com.smartfishtank.control.entity.DeviceCommand;

import java.time.LocalDateTime;

/**
 * 급여 명령 1건의 현재 상태 — {@code GET /api/v1/tanks/{tankId}/feed/commands/{commandId}}
 * ({@code S15P11E205-271}). <b>급여 버튼을 누른 모달이 이걸 폴링한다.</b>
 *
 * <h2>두 상태를 함께 준다. 합치지 마라</h2>
 *
 * <pre>
 * dispatchStatus    우리가 보냈는가        SENT · PENDING · FAILED
 * executionResult   기기가 실제로 했는가   SUCCESS · FAILED · null(아직 모른다)
 * </pre>
 *
 * <p>앱이 화면을 정하는 규칙은 이렇다.
 *
 * <pre>
 * executionResult == "SUCCESS"                    급여 완료
 * executionResult == "FAILED"                     급여 실패 (executionReason 을 보여 준다)
 * executionResult == null                         아직 급여 중 — <b>계속 폴링</b>
 * </pre>
 *
 * <p>🔴 <b>{@code dispatchStatus} 로 실패를 판단하면 안 된다.</b> {@code PENDING} 은
 * "브로커에 닿았는지 모른다" 는 뜻이고 그 상태에서도 급여는 성공할 수 있다(QoS 1).
 * {@code FeedController} 가 같은 이유로 같은 경고를 달고 있다.
 *
 * @param commandId       {@code POST /feed} 가 돌려준 그 값
 * @param dispatchStatus  발행 결과. 문자열로 내린다 — 다른 급여 응답({@link FeedResponse})과
 *                        같은 모양이어야 앱이 한 가지로 다룬다
 * @param rejectReason    발행 전에 거부된 경우의 사유. 있으면 기기까지 가지도 않았다
 * @param executionResult {@code "SUCCESS"} · {@code "FAILED"} · {@code null}.
 *                        <p>🔴 {@code null} 이 "실패" 가 아니다. <b>"아직 모른다"</b> 다.
 *                        기기가 꺼져 있으면 이 값은 영영 채워지지 않는다 — 기다림을 언제
 *                        포기할지는 <b>앱이</b> 정한다(폴링 타임아웃). 서버는 없는 사실을
 *                        지어내지 않는다
 * @param executionReason 실패 사유 원문({@code SCHEDULE_NOT_CONFIGURED} 등).
 *                        모르는 값이 올 수 있으니 앱은 <b>일반 문구로 떨어뜨릴 준비</b>를 해 둔다
 * @param resultedAt      결과를 받은 시각(UTC). 아직이면 {@code null}
 */
public record FeedCommandStatusResponse(
        Long commandId,
        String dispatchStatus,
        String rejectReason,
        String executionResult,
        String executionReason,
        LocalDateTime resultedAt
) {

    public static FeedCommandStatusResponse from(DeviceCommand command) {
        return new FeedCommandStatusResponse(
                command.getCommandId(),
                command.getDispatchStatus() == null ? null : command.getDispatchStatus().name(),
                command.getRejectReason(),
                // enum 을 그대로 내리지 않고 이름만 내린다. 값이 늘어도 앱이 안 죽는 것은
                // 앱 쪽 규율이고(모르는 문자열 → 일반 처리), 서버가 도울 수 있는 것은
                // 형태를 문자열로 고정해 주는 것뿐이다.
                command.getExecutionResult() == null ? null : command.getExecutionResult().name(),
                command.getExecutionReason(),
                command.getResultedAt());
    }
}
