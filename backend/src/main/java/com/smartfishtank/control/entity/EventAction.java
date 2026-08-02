package com.smartfishtank.control.entity;

/**
 * {@code actuator_event.action} — V1__init.sql:93.
 *
 * <p>급여를 표현할 값이 없어 항상 {@link #ON} 을 쓴다. 급여는 "잠깐 켰다 끄는 것" 이고,
 * 급여 여부는 {@code actuator.type = FEEDER} 로 구분된다.
 */
public enum EventAction {
    ON, OFF
}
