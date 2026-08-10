package com.smartfishtank.control.entity;

/**
 * {@code device_command.dispatch_status} — V1__init.sql:115.
 *
 * <p>세 값의 뜻이 미묘하게 다르다. 특히 {@link #PENDING} 은 "아직 처리 중" 이 아니다.
 *
 * <ul>
 *   <li>{@link #SENT} — 브로커가 PUBACK 을 돌려줬다</li>
 *   <li>{@link #FAILED} — 연결 자체가 없어 <b>확실히 나가지 않았다</b></li>
 *   <li>{@link #PENDING} — <b>모른다.</b> 타임아웃 등으로 예외가 났지만
 *       {@code automaticReconnect=true} + QoS 1 이라 이미 도착했을 수 있다</li>
 * </ul>
 *
 * <p>최종 판정은 이 값이 아니라 {@code commands/result} 가 한다.
 * <b>Publish 성공 ≠ 실행 성공</b>({@code docs/api-spec/mqtt-topic-contract.md:134}).
 */
public enum DispatchStatus {
    SENT, FAILED, PENDING
}
