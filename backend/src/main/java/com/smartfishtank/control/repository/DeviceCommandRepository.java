package com.smartfishtank.control.repository;

import com.smartfishtank.control.entity.DeviceCommand;
import com.smartfishtank.control.entity.DispatchStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface DeviceCommandRepository extends JpaRepository<DeviceCommand, Long> {

    /**
     * 발행 결과를 명령에 기록한다.
     *
     * <p>⚠️ {@code @Transactional} 이 <b>서비스가 아니라 여기</b> 붙는 것이 이 저장소의 규칙이다
     * ({@code DeviceHeartbeatRepository.java:47}, {@code HeartbeatService.java:26-28}).
     * 서비스에 붙이면 rollback-only 전파 함정이 되살아난다({@code VisionService.java:42-49}).
     *
     * <p>⚠️ {@code @Modifying} 이 없으면 JPA 가 이 JPQL 을 조회로 취급해 실행 자체가 실패한다.
     *
     * @return 갱신된 행 수. 0 이면 그 사이 행이 사라진 것이다
     */
    @Modifying
    @Transactional
    @Query("update DeviceCommand c set c.dispatchStatus = :status where c.commandId = :commandId")
    int updateDispatchStatus(@Param("commandId") Long commandId,
                             @Param("status") DispatchStatus status);
}
