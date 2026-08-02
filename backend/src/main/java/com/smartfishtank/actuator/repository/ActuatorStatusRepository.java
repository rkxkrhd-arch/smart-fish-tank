package com.smartfishtank.actuator.repository;

import com.smartfishtank.control.entity.Actuator;
import com.smartfishtank.control.entity.ActuatorType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * 액추에이터 <b>상태</b> 조회·갱신 전용 리포지토리.
 *
 * <h2>🔴 이름이 {@code ActuatorRepository} 가 아닌 이유</h2>
 *
 * {@code com.smartfishtank.control.repository.ActuatorRepository} 가 이미 있다(S15P11E205-195).
 * 같은 이름을 다른 패키지에 두면 import 를 볼 때까지 어느 쪽인지 알 수 없어 읽는 사람이 헷갈린다.
 * 한 엔티티에 Spring Data 인터페이스가 둘인 것은 정상이므로, <b>이름을 달리해 남의 파일을
 * 한 줄도 건드리지 않는 쪽</b>을 택했다. {@code control} 쪽에 {@code findByTankId} 한 줄을 더하는
 * 대안도 있었지만, 그건 급여 도메인이 쓰지 않는 메서드를 그 인터페이스에 얹는 일이다.
 *
 * <h2>행을 새로 만들지 않는다</h2>
 *
 * 어항의 액추에이터 목록은 마이그레이션이 시드한다({@code V20260802_231} 5행,
 * {@code V20260802_195} 가 FEEDER 를 먼저 넣었을 수도 있다 — 어느 쪽이든 결과는 같다).
 * MQTT 메시지가 행을 만들게 하면 <b>오타 난 토픽 하나가 유령 장치를 만들어 낸다.</b>
 */
public interface ActuatorStatusRepository extends JpaRepository<Actuator, Long> {

    /** 상태 수신 경로. {@code uq_actuator_tank_type} 유니크 인덱스를 그대로 탄다. */
    Optional<Actuator> findByTankIdAndType(Long tankId, ActuatorType type);

    /**
     * 조회 API 경로. 정렬하지 않는다 — 응답 순서는 서비스가 {@link ActuatorType} 선언 순으로
     * 고정하므로 DB 정렬에 기대지 않는다.
     */
    List<Actuator> findByTankId(Long tankId);
}
