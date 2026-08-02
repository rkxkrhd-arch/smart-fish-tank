package com.smartfishtank.control.entity;

/**
 * {@code actuator_event.result} — V1__init.sql:98.
 *
 * <p>⚠️ {@code UNKNOWN} 이 <b>없다.</b> "결과를 모른다" 를 담을 자리가 없으므로,
 * 결과가 오지 않은 급여는 행을 만들지 않는다({@code device_command.dispatch_status} 로만 남는다).
 * 임의로 값을 추가하면 DB ENUM 에 없어 저장이 실패한다.
 */
public enum EventResult {
    SUCCESS, FAILED
}
