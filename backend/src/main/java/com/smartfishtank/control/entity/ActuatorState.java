package com.smartfishtank.control.entity;

/**
 * {@code actuator.current_state} — V1__init.sql:80.
 *
 * <p>{@code UNKNOWN} 은 "아직 상태를 한 번도 받지 못했다" 는 뜻이다.
 * {@code OFF} 와 다르다 — 저쪽은 꺼져 있음을 확인한 상태다.
 */
public enum ActuatorState {
    ON, OFF, UNKNOWN
}
