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

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static lombok.AccessLevel.PROTECTED;

/**
 * {@code actuator_event} 한 행 — 장치가 <b>실제로 동작한 기록</b>.
 *
 * <p>🔴 {@code device_command} 와 역할이 다르다. 이 구분이 무너지면 스키마가 뒤엉킨다.
 * <pre>
 * device_command  = "보냈다"   명령을 발행했다는 기록
 * actuator_event  = "됐다"     실제로 실행됐다는 기록
 * cause_ref       = 둘을 잇는 끈 (FK 가 없으므로 규약으로 고정한다 — CauseRef 참고)
 * </pre>
 *
 * <pre>
 * event_id    BIGINT AUTO_INCREMENT
 * actuator_id BIGINT      NOT NULL   -- fk_event_actuator → actuator(actuator_id)
 * action      ENUM('ON','OFF')                    NOT NULL
 * cause       ENUM('SCHEDULE','MANUAL','AUTO')    NOT NULL
 * cause_ref   VARCHAR(100)                        -- nullable
 * started_at  DATETIME(3) NOT NULL
 * ended_at    DATETIME(3)
 * result      ENUM('SUCCESS','FAILED')            NOT NULL
 * amount_g    DECIMAL(6,2)
 * created_at  DATETIME(3) NOT NULL
 * UNIQUE uq_event_cause (actuator_id, cause_ref)  -- V20260802_195 에서 추가
 * </pre>
 *
 * <p>⚠️ {@code uq_event_cause} 는 QoS 1 재전송을 막는 장치다. MySQL 은 UNIQUE 에서 NULL 을
 * 서로 다르게 보므로, {@code cause_ref} 가 {@code null} 인 행은 중복이 걸리지 않는다.
 * 그건 의도된 것이다 — 막으면 대응 명령이 없는 실행을 저장할 수 없다.
 *
 * <p>⚠️ 시각은 전부 <b>UTC</b> 다. 컬럼이 {@code DATETIME(3)} 이라 타임존을 담지 못하므로
 * 기존 테이블들과 기준을 맞춰야 비교가 성립한다({@code VisionService.java:57-60} 과 같은 이유).
 */
@Entity
@Table(name = "actuator_event")
@Getter
@NoArgsConstructor(access = PROTECTED)
@AllArgsConstructor
public class ActuatorEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "event_id")
    private Long eventId;

    @Column(name = "actuator_id")
    private Long actuatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action")
    private EventAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "cause")
    private EventCause cause;

    /** {@code "command:12"} · {@code "schedule:3"} · {@code null}. {@link com.smartfishtank.control.support.CauseRef} 가 만든다. */
    @Column(name = "cause_ref")
    private String causeRef;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "ended_at")
    private LocalDateTime endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "result")
    private EventResult result;

    @Column(name = "amount_g")
    private BigDecimal amountG;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    /**
     * 급여 실행 결과 1건.
     *
     * <p>인자가 8개고 같은 타입이 연달아 있어 {@code new} 로 쓰면 순서를 틀려도 컴파일이 통과한다.
     * 이름 붙인 팩토리로 "이건 급여 결과다" 라는 의도를 남긴다.
     *
     * <p>{@code action} 이 항상 {@link EventAction#ON} 인 이유는 {@link EventAction} 주석 참고.
     */
    public static ActuatorEvent feedResult(Long actuatorId,
                                           EventCause cause,
                                           String causeRef,
                                           LocalDateTime startedAt,
                                           LocalDateTime endedAt,
                                           EventResult result,
                                           BigDecimal amountG,
                                           LocalDateTime createdAt) {
        return new ActuatorEvent(null, actuatorId, EventAction.ON, cause, causeRef,
                startedAt, endedAt, result, amountG, createdAt);
    }
}
