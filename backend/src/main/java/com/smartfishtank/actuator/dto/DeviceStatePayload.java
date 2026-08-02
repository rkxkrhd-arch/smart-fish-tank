package com.smartfishtank.actuator.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.smartfishtank.control.entity.ActuatorState;

import java.util.Optional;

/**
 * {@code smartfishtank/e205/device/*} 페이로드.
 *
 * <p>실측({@code auto_control_runtime.py:135}) — {@code {"state": "ON"}} 또는 {@code {"state": "OFF"}}.
 * 필드가 하나뿐이고 어항 식별자도 시각도 없다. 그래서 어항은 상수로, 시각은 우리 서버 시계로 정한다
 * ({@code ActuatorStateService} 참조).
 *
 * <p>{@code @JsonIgnoreProperties(ignoreUnknown = true)} 를 붙인 이유 — 하드웨어가 나중에 필드를
 * 하나 더 붙여도 파싱이 깨지지 않아야 한다. 여기서 깨지면 <b>모든 장치 상태가 한꺼번에 멈춘다.</b>
 * 계약을 느슨하게 읽는 것이 아니라, 우리가 안 쓰는 필드 때문에 죽지 않게 하는 것이다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DeviceStatePayload(String state) {

    /**
     * {@code state} 문자열을 {@link ActuatorState} 로 해석한다.
     *
     * <p><b>이 해석을 {@code ActuatorState} enum 에 넣지 않는 이유</b> — 그 enum 은
     * {@code control} 패키지(S15P11E205-195) 소유이고, {@code "ON"}/{@code "OFF"} 문자열 규칙은
     * enum 의 일반 성질이 아니라 <b>MQTT 페이로드 계약</b>이다. 계약이 바뀌면 여기만 고치면 된다.
     *
     * <p><b>{@code UNKNOWN} 은 일부러 받지 않는다.</b> HW 는 {@code ON}/{@code OFF} 만 보내므로
     * {@code "UNKNOWN"} 이 오면 그것 자체가 계약 위반이고, 통과시키면 <b>멀쩡한 상태가 "모름" 으로
     * 덮인다.</b> {@code UNKNOWN} 은 "아직 아무것도 못 받았다" 를 뜻하는 값이지 수신할 값이 아니다.
     *
     * <p>대소문자와 앞뒤 공백은 허용한다 — 의미가 같은데 거절하면 조용한 미갱신이 된다.
     *
     * @return 해석 성공 시 {@code ON} 또는 {@code OFF}, 그 외에는 {@link Optional#empty()}
     */
    public Optional<ActuatorState> toState() {
        if (state == null) {
            return Optional.empty();
        }
        String normalized = state.trim().toUpperCase();
        if (ActuatorState.ON.name().equals(normalized)) {
            return Optional.of(ActuatorState.ON);
        }
        if (ActuatorState.OFF.name().equals(normalized)) {
            return Optional.of(ActuatorState.OFF);
        }
        return Optional.empty();
    }
}
