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
 * <h2>🔴 {@code feed_g_per_sec} 은 더 이상 쓰이지 않는다 (S15P11E205-257)</h2>
 *
 * <p>그램 → 모터 회전 시간 환산이 <b>기기 몫으로 넘어갔다</b>
 * ({@code FEEDER_MQTT_CONTRACT.md} 56행 — Pico 가 자기 {@code gramsPerSecond} 보정값으로 계산한다).
 * 백엔드는 그램을 그대로 발행하므로 이 계수를 읽지 않는다.
 *
 * <p>덕분에 오래 막혀 있던 경로가 풀렸다 — 이 컬럼은 실측값을 받지 못해 계속 {@code NULL} 이었고
 * (V20260802_195 시드가 NULL 로 넣는다) 그래서 <b>모든 급여 명령이 환산 단계에서 거부됐다.</b>
 *
 * <p><b>컬럼과 필드는 남겨 둔다.</b> 아무도 읽지 않는 nullable 컬럼이라 해가 없고,
 * 드롭은 새 마이그레이션이 필요하다 — 이미 적용된 {@code V20260802_195} 를 편집하면
 * Flyway 가 {@code flyway_schema_history} 에 저장한 체크섬과 어긋나 <b>모든 환경의 부팅이 막힌다.</b>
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

    /**
     * 1초 돌렸을 때 나오는 사료의 그램 수.
     *
     * <p>🔴 <b>읽는 코드가 없다</b>({@code S15P11E205-257} — 환산은 기기가 한다).
     * 값도 NULL 이다. 새로 읽지 마라 — 클래스 javadoc 참고.
     */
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
     *         {@code updatedAt} 도 건드리지 않는다 — 장치 상태 토픽은 retain=true 라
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
