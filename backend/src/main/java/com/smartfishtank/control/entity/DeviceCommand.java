package com.smartfishtank.control.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

import static lombok.AccessLevel.PROTECTED;

/**
 * {@code device_command} 한 행 — <b>명령을 보냈다는 기록</b>. 실행됐다는 뜻이 아니다.
 *
 * <pre>
 * command_id        BIGINT AUTO_INCREMENT
 * tank_id           BIGINT      NOT NULL   -- fk_command_tank
 * actuator_id       BIGINT                 -- fk_command_actuator. nullable
 * issued_by         BIGINT      NOT NULL   -- fk_command_user → user(user_id)
 * command_type      ENUM('TURN_ON','TURN_OFF','FEED_NOW','SET_TARGET_TEMP') NOT NULL
 * payload           JSON                   -- 매핑하지 않는다(아래 참고)
 * validation_result ENUM('ACCEPTED','REJECTED') NOT NULL
 * reject_reason     VARCHAR(255)
 * dispatch_status   ENUM('SENT','FAILED','PENDING') NOT NULL
 * created_at        DATETIME(3) NOT NULL
 * </pre>
 *
 * <p><b>{@code payload} 컬럼을 매핑하지 않았다.</b> 읽지도 쓰지도 않기 때문이다.
 * Hibernate 6 의 {@code @JdbcTypeCode(SqlTypes.JSON)} 이 필요한데 저장소에 전례가 0건이라
 * 지금 도입할 이유가 없다. {@code ddl-auto: validate} 는 "엔티티에 있는 것이 테이블에 있는가" 만
 * 검사하고 반대 방향은 보지 않으므로, 매핑하지 않아도 부팅이 막히지 않는다.
 * 컬럼이 NULL 허용이라 INSERT 도 통과한다.
 */
@Entity
@Table(name = "device_command")
@Getter
@NoArgsConstructor(access = PROTECTED)
@AllArgsConstructor
public class DeviceCommand {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "command_id")
    private Long commandId;

    @Column(name = "tank_id")
    private Long tankId;

    @Column(name = "actuator_id")
    private Long actuatorId;

    @Column(name = "issued_by")
    private Long issuedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "command_type")
    private CommandType commandType;

    @Enumerated(EnumType.STRING)
    @Column(name = "validation_result")
    private ValidationResult validationResult;

    @Column(name = "reject_reason")
    private String rejectReason;

    @Enumerated(EnumType.STRING)
    @Column(name = "dispatch_status")
    private DispatchStatus dispatchStatus;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    /**
     * 발행을 시도할 명령. 저장 시점에는 아직 보내지 않았으므로 {@link DispatchStatus#PENDING} 이다.
     *
     * <p>저장이 발행보다 먼저인 이유는 둘이다.
     * <ol>
     *   <li>payload 에 {@code commandId} 를 넣어야 하는데 그 값은 INSERT 후에 생긴다</li>
     *   <li>발행 먼저면 "사료는 나갔는데 기록이 없는" 상태가 가능하고, 그건 <b>영영 관측되지 않는다</b>.
     *       반대(기록은 있고 발행 실패)는 {@code dispatch_status} 로 보인다</li>
     * </ol>
     */
    public static DeviceCommand pendingFeed(Long tankId, Long actuatorId, Long issuedBy, LocalDateTime now) {
        return new DeviceCommand(null, tankId, actuatorId, issuedBy, CommandType.FEED_NOW,
                ValidationResult.ACCEPTED, null, DispatchStatus.PENDING, now);
    }

    /**
     * 발행하지 않고 거부된 명령. 사유가 남아야 나중에 왜 안 나갔는지 알 수 있다.
     *
     * <p>{@code dispatch_status} 가 {@link DispatchStatus#FAILED} 인 이유 —
     * 거부된 명령은 <b>확실히 나가지 않았다</b>. {@code PENDING}("모른다")과 구분된다.
     */
    public static DeviceCommand rejectedFeed(Long tankId, Long actuatorId, Long issuedBy,
                                             String reason, LocalDateTime now) {
        return new DeviceCommand(null, tankId, actuatorId, issuedBy, CommandType.FEED_NOW,
                ValidationResult.REJECTED, reason, DispatchStatus.FAILED, now);
    }
}
