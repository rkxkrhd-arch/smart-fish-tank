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
 * {@code actuator} 한 행 — 어항에 달린 장치 하나.
 *
 * <pre>
 * actuator_id    BIGINT AUTO_INCREMENT
 * tank_id        BIGINT      NOT NULL   -- fk_actuator_tank → tank(tank_id)
 * type           ENUM('HEATER','COOLING_FAN','AIR_PUMP','FEEDER') NOT NULL
 * name           VARCHAR(50) NOT NULL
 * current_state  ENUM('ON','OFF','UNKNOWN') NOT NULL
 * feed_g_per_sec DECIMAL(6,3)           -- nullable. FEEDER 만 의미가 있다
 * created_at     DATETIME(3) NOT NULL
 * updated_at     DATETIME(3) NOT NULL
 * </pre>
 *
 * <p><b>{@code tankId} 를 {@code @ManyToOne Tank} 로 만들지 않았다.</b> {@code tank} 는 다른 도메인
 * 소유다. 같은 테이블에 엔티티가 둘 생기면 머지 충돌이 나거나 소유가 흐려진다.
 * {@code TankLivestockRepository.java:37-38} 이 같은 이유로 같은 선택을 했다.
 *
 * <p>🔴 {@code feed_g_per_sec} 은 <b>현재 NULL 이다</b>(V20260802_195 시드가 NULL 로 넣는다).
 * HW 실측값을 받지 못했다. 이 값이 없으면 그램을 모터 회전 초로 바꿀 수 없어
 * 급여 명령이 발행되지 않는다 — {@code FeedAmountConverter} 참고.
 */
@Entity
@Table(name = "actuator")
@Getter
@NoArgsConstructor(access = PROTECTED)
@AllArgsConstructor
public class Actuator {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "actuator_id")
    private Long actuatorId;

    @Column(name = "tank_id")
    private Long tankId;

    // @Enumerated 를 생략하면 기본값이 ORDINAL 이라 0,1,2 숫자로 저장하려 든다.
    // 문자열 컬럼이라 실패하거나, 더 나쁘게는 enum 순서를 바꿨을 때 기존 데이터의 의미가 뒤바뀐다.
    @Enumerated(EnumType.STRING)
    @Column(name = "type")
    private ActuatorType type;

    @Column(name = "name")
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "current_state")
    private ActuatorState currentState;

    /** 1초 돌렸을 때 나오는 사료의 그램 수. <b>실측 전이라 NULL 이다.</b> */
    @Column(name = "feed_g_per_sec")
    private BigDecimal feedGPerSec;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /**
     * 장치 상태를 바꾼다.
     *
     * <p>{@code @Setter} 를 열지 않은 이유 — 아무나 아무 필드를 바꿀 수 있으면
     * "언제 왜 바뀌었는지" 를 추적할 수 없다. 상태 변경은 이 메서드 하나로만 일어난다.
     *
     * @return 실제로 값이 바뀌었으면 {@code true}. 같은 값이면 {@code false} 이고
     *         {@code updatedAt} 도 건드리지 않는다 — {@code status/feeder} 는 retain=true 라
     *         앱이 재시작할 때마다 같은 값이 다시 들어오는데, 그때마다 UPDATE 를 날릴 이유가 없다
     */
    public boolean changeState(ActuatorState next, LocalDateTime now) {
        if (next == null || next == this.currentState) {
            return false;
        }
        this.currentState = next;
        this.updatedAt = now;
        return true;
    }
}
