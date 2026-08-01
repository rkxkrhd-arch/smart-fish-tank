package com.smartfishtank.tank;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 어항 구성원 — tank_member 테이블과 매핑.
 * 컬럼 정의: resources/db/migration/V1__init.sql 36~46행
 *
 * <p>⚠️ 복합 PK 가 아니다. id 단독 PK 이고 중복은 UNIQUE KEY uq_member(tank_id, user_id)
 * 로 막는다. 할당 문서에는 복합 PK 로 적혀 있으나 실제 DDL 과 다르다 —
 * @EmbeddedId 로 만들면 ddl-auto: validate 에서 부팅이 실패한다.
 *
 * <p>알림 수신자를 찾는 쿼리(PushTokenRepository)가 tank_member 만 조인하고
 * tank.owner_id 는 보지 않는다. 어항을 만들 때 이 행을 함께 넣지 않으면
 * 본인이 만든 어항인데 본인에게 알림이 가지 않는다. DB 가 강제하지 않으므로
 * TankService 에서 한 트랜잭션으로 같이 저장해야 한다.
 */
@Entity
@Table(name = "tank_member")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)   // JPA 전용. 외부에서 빈 객체 생성 차단
@AllArgsConstructor(access = AccessLevel.PRIVATE)    // @Builder 전용
@Builder
public class TankMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // AUTO_INCREMENT 에 위임
    private Long id;

    private Long tankId;

    private Long userId;

    private LocalDateTime createdAt;
}
