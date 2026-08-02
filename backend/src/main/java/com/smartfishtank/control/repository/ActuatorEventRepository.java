package com.smartfishtank.control.repository;

import com.smartfishtank.control.entity.ActuatorEvent;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * {@code actuator_event} 저장.
 *
 * <p>⚠️ {@code save()} 는 {@code uq_event_cause (actuator_id, cause_ref)} 위반 시
 * {@code DataIntegrityViolationException} 을 던진다. MQTT QoS 1 재전송으로
 * <b>실제로 일어나는 일</b>이므로 호출부가 반드시 잡아야 한다.
 * 잡지 않으면 Paho 콜백 밖으로 새어 연결이 끊긴다.
 */
public interface ActuatorEventRepository extends JpaRepository<ActuatorEvent, Long> {
}
