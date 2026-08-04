package com.smartfishtank.actuator.dto;

import com.smartfishtank.control.entity.ActuatorState;
import com.smartfishtank.control.entity.ActuatorType;

import java.time.LocalDateTime;

/**
 * 장치 한 칸. <b>"트리거가 걸려 있나" 와 "지금 도나" 를 함께 준다.</b>
 *
 * <p>두 값을 한 응답에 담는 이유 — 이것이 이 API 의 존재 이유다. 따로 주면 화면이
 * {@code GET /settings} 와 {@code GET /actuators} 를 각각 부르고 <b>둘을 짝지어야 한다.</b>
 * 그 매핑(센서 축 → 장치)이 화면에 생기면 규칙이 두 벌이 되고, 한쪽만 고치는 사고가 난다.
 *
 * @param device      장치 종류. {@code HEATER} 는 응답에 없다 — 하드웨어에 히터가 없다
 *                    ({@code device_controller.py:23} 의 {@code DEVICES})
 * @param label       화면에 그대로 쓸 한글 이름
 * @param autoEnabled 자동제어가 켜져 있나. {@code tank_setting.auto_control_*} 에서 온다.
 *                    🔴 <b>"지금 전원이 들어와 있다" 는 뜻이 아니다</b> —
 *                    "조건이 되면 켜라" 는 규칙이 활성화됐다는 뜻이다
 * @param power       실제 전원. {@code actuator.current_state} 에서 온다.
 *                    {@code UNKNOWN} 은 아직 상태를 받은 적이 없다는 뜻이다
 * @param updatedAt   {@code power} 가 마지막으로 갱신된 시각(UTC).
 *                    🔴 <b>반드시 화면에 반영할 것.</b> 장치 상태는 {@code retain=true} 로 오고
 *                    브로커에 마지막 값이 남는다. 라즈베리파이가 죽어도 그 값은 살아 있어서
 *                    <b>죽은 값이 최신값처럼</b> 보인다. {@code null} 이면 수신 이력이 없다
 */
public record DeviceControlItem(
        ActuatorType device,
        String label,
        boolean autoEnabled,
        ActuatorState power,
        LocalDateTime updatedAt
) {
}
