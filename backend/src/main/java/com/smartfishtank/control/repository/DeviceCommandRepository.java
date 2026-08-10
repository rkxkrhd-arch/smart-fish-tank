package com.smartfishtank.control.repository;

import com.smartfishtank.control.entity.DeviceCommand;
import com.smartfishtank.control.entity.DispatchStatus;
import com.smartfishtank.control.entity.ExecutionResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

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

    /**
     * 기기가 보내 온 <b>실행 결과</b>를 명령에 기록한다({@code S15P11E205-271}).
     * 앱의 급여 모달이 이 값을 폴링한다.
     *
     * <h4>🔴 {@code execution_result IS NULL} 조건이 중복 배달을 막는다</h4>
     *
     * <p>{@code commands/result} 는 QoS 1 이라 <b>같은 결과가 두 번 도착할 수 있다.</b>
     * 조건이 없으면 두 번째 배달이 같은 행을 다시 쓰고, 호출자가 그걸 새 사건으로 보고
     * <b>알림함에 급여 알림을 두 개 만든다.</b>
     *
     * <p>그래서 <b>먼저 도착한 결과가 이긴다.</b> 두 번째는 0 을 받고 호출자가 조용히 멈춘다.
     * 늦게 온 쪽이 더 정확하다고 볼 근거가 없다 — 같은 메시지의 재전송이다.
     *
     * <p>⚠️ 그래서 반환값을 <b>반드시 확인해야 한다.</b> 0 을 무시하고 알림을 만들면
     * 이 조건이 있으나 마나다.
     *
     * @param commandId {@code commandId} 문자열이 아니라 <b>파싱된 숫자</b>다.
     *                  {@code "feed-12"} → {@code 12}
     * @return 1 이면 이 호출이 결과를 처음 기록했다.
     *         <b>0 이면 둘 중 하나</b> — 이미 결과가 기록된 명령(중복 배달)이거나
     *         존재하지 않는 {@code commandId} 다. 어느 쪽이든 알림을 새로 만들면 안 된다
     */
    @Modifying
    @Transactional
    @Query("""
            update DeviceCommand c
               set c.executionResult = :result,
                   c.executionReason = :reason,
                   c.resultedAt      = :resultedAt
             where c.commandId       = :commandId
               and c.executionResult is null
            """)
    int updateExecutionResult(@Param("commandId") Long commandId,
                              @Param("result") ExecutionResult result,
                              @Param("reason") String reason,
                              @Param("resultedAt") LocalDateTime resultedAt);
}
