package com.smartfishtank.control.entity;

/**
 * 명령이 <b>실제로 실행됐는가</b>. {@code device_command.execution_result}
 * ({@code S15P11E205-271}).
 *
 * <h2>{@link DispatchStatus} 와 무엇이 다른가</h2>
 *
 * <p>둘은 다른 질문에 답한다. 하나로 합치려 하지 마라.
 *
 * <pre>
 * DispatchStatus     우리가 보냈는가        백엔드가 안다 (MQTT publish 결과)
 * ExecutionResult    기기가 실제로 했는가   기기만 안다 (commands/result)
 * </pre>
 *
 * <p>{@code SENT} + {@code null} 은 정상 상태다 — "보냈고 아직 답이 없다".
 * 급여는 몇 초 걸리므로 명령 직후에는 <b>항상</b> 이 조합이다.
 *
 * <h2>🔴 값이 둘뿐이다. {@code TIMEOUT} 을 넣지 마라</h2>
 *
 * <p>결과가 영영 오지 않는 경우(기기 꺼짐·브로커 끊김)를 여기 담고 싶어지지만,
 * <b>그건 기기가 말해 준 사실이 아니라 기다리다 지친 쪽의 판단이다.</b> 누가 얼마나
 * 기다렸는지에 따라 달라지는 값을 기기의 응답 칸에 적으면, 나중에 늦게 도착한
 * 진짜 결과가 그걸 덮어써야 하는지 아닌지가 애매해진다.
 *
 * <p>기다림의 한계는 <b>앱이</b> 정한다({@code feed-section.tsx} 의 폴링 타임아웃).
 * DB 에는 {@code null} 로 남고, 그 뜻은 끝까지 "아직 모른다" 다.
 */
public enum ExecutionResult {

    /** 기기가 급여를 마쳤다고 답했다({@code success: true}). */
    SUCCESS,

    /**
     * 기기가 실패했다고 답했다({@code success: false}).
     *
     * <p>⚠️ {@code success} 필드가 <b>아예 없는</b> 경우도 여기로 온다. 계약서 5장은 이 필드를
     * 필수로 규정하지만 커밋된 펌웨어는 아직 문자열 {@code status} 를 보낸다
     * ({@code FeederInboundService} 의 경고 로그가 그 단서다).
     */
    FAILED
}
