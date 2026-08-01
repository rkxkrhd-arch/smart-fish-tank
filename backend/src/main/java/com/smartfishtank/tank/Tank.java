package com.smartfishtank.tank;

import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 어항 — tank 테이블과 매핑.
 * 컬럼 정의: resources/db/migration/V1__init.sql 21~34행
 *
 * <p>owner_id 는 user 를 가리키는 FK 지만 User 엔티티로 물지 않고 Long 으로만 보관한다.
 * 이 도메인의 API 에서 소유자의 이름·이메일이 필요한 곳이 없고, 권한 검사는
 * tank_member 로 통일하기로 했기 때문이다(소유권이 tank.owner_id 와 tank_member
 * 두 곳에 중복돼 있는데 통합은 발표 후로 미뤘다). TankLivestock 이 tankId 를
 * Long 으로 두는 것과 같은 방식.
 *
 * <p>tank_id = 1 은 V2 시드가 넣은 데모 어항이고 TelemetryService 가 상수로 참조한다.
 */
@Entity
@Table(name = "tank")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)   // JPA 전용. 외부에서 빈 객체 생성 차단
@AllArgsConstructor(access = AccessLevel.PRIVATE)    // @Builder 전용
@Builder
public class Tank {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // AUTO_INCREMENT 에 위임
    private Long tankId;

    private Long ownerId;

    private String name;

    @Enumerated(EnumType.STRING)   // 없으면 기본값 ORDINAL 이라 숫자로 저장된다
    private TankSize tankSize;

    private Integer volumeLiter;

    /** setup_date 는 DATE 컬럼 — 시각이 없으므로 LocalDateTime 이 아니다. */
    private LocalDate setupDate;

    private String description;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    /**
     * 수정 — PATCH 의미대로 <b>보낸 항목만</b> 바꾼다. null 인 항목은 건드리지 않는다.
     *
     * <p>save() 를 부르지 않아도 트랜잭션 커밋 시 JPA 더티 체킹이 UPDATE 를 만든다.
     *
     * <p>ownerId 는 바꿀 수 없다. 소유자 이전은 별개의 기능이고, 여기서 열어두면
     * 수정 요청으로 남에게 어항을 떠넘길 수 있다.
     */
    public void update(String name, TankSize tankSize, Integer volumeLiter,
                       LocalDate setupDate, String description, LocalDateTime now) {
        if (name != null) {
            this.name = name;
        }
        if (tankSize != null) {
            this.tankSize = tankSize;
        }
        if (volumeLiter != null) {
            this.volumeLiter = volumeLiter;
        }
        if (setupDate != null) {
            this.setupDate = setupDate;
        }
        if (description != null) {
            this.description = description;
        }
        this.updatedAt = now;
    }
}
