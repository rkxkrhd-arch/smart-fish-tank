package com.smartfishtank.livestock;

import com.smartfishtank.species.MarineSpecies;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 어항에 실제로 넣은 사육 생물 — tank_livestock 테이블과 매핑.
 * 컬럼 정의: resources/db/migration/V1__init.sql 297~310행
 *
 * <p>species 는 @ManyToOne 으로 연결해 어종 이름까지 함께 꺼낼 수 있게 한다.
 * tank 는 다른 도메인 소유라 엔티티를 만들지 않고 tankId(Long)만 보관한다.
 */
@Entity
@Table(name = "tank_livestock")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)   // JPA 전용. 외부에서 빈 객체 생성 차단
@AllArgsConstructor(access = AccessLevel.PRIVATE)    // @Builder 전용
@Builder
public class TankLivestock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long livestockId;

    private Long tankId;

    @ManyToOne(fetch = FetchType.LAZY)   // 실제로 쓸 때까지 어종을 조회하지 않는다
    @JoinColumn(name = "species_id")     // 이 필드가 매핑될 FK 컬럼
    private MarineSpecies species;

    private String nickname;

    private Integer quantity;

    private LocalDateTime addedAt;

    private LocalDateTime createdAt;

    /**
     * 수정 — 별명과 마릿수만 바꿀 수 있다.
     * null 인 항목은 변경하지 않는다(PATCH 의미: 보낸 것만 수정).
     */
    public void update(String nickname, Integer quantity) {
        if (nickname != null) {
            this.nickname = nickname;
        }
        if (quantity != null) {
            this.quantity = quantity;
        }
    }
}
