package com.smartfishtank.control.repository;

import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * {@code actuator} 조회.
 *
 * <p>조회 메서드를 미리 늘리지 않는다 — {@code VisionResultRepository:9-11} 과 같은 이유다.
 */
public interface ActuatorRepository extends JpaRepository<Actuator, Long> {

    /**
     * 어항의 특정 타입 장치 1건.
     *
     * <p>한 어항에 같은 타입이 둘 이상 생기면 이 시그니처가 깨진다(비결정적 1건).
     * 지금은 V20260802_195 시드가 FEEDER 를 1행만 넣고, 어항도 하나뿐이라 성립한다.
     */
    Optional<Actuator> findByTankIdAndType(Long tankId, ActuatorType type);
}
