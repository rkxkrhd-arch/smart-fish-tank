package com.smartfishtank.species;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 어종 도감 — marine_species 테이블과 매핑되는 Entity.
 * 컬럼 정의: resources/db/migration/V1__init.sql 276~295행
 */
@Entity                              // 이 클래스는 DB 테이블과 짝이다
@Table(name = "marine_species")      // 짝지을 테이블 이름
@Getter                              // Lombok: getXxx() 자동 생성
@NoArgsConstructor                   // Lombok: 빈 생성자 (JPA가 요구)
@AllArgsConstructor(access = AccessLevel.PRIVATE)   // @Builder 전용 생성자
@Builder                             // MarineSpecies.builder()...build() 로 생성
public class MarineSpecies {

    @Id                                                  // 기본키(PK)
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // AUTO_INCREMENT 에 위임
    private Long speciesId;

    private String commonName;       // JPA가 commonName <-> common_name 자동 변환
    private String scientificName;
    private Integer minTankLiter;

    // 적정 환경 범위 — DECIMAL 컬럼은 오차 없는 BigDecimal 로 받는다
    private BigDecimal tempMin;
    private BigDecimal tempMax;
    private BigDecimal phMin;
    private BigDecimal phMax;
    private BigDecimal salinityMin;
    private BigDecimal salinityMax;

    @Enumerated(EnumType.STRING)     // enum을 숫자가 아니라 문자열로 저장/조회
    private Aggression aggression;

    @Enumerated(EnumType.STRING)
    private Diet diet;

    private Boolean reefSafe;

    @Enumerated(EnumType.STRING)
    private CareLevel careLevel;

    private String careNote;

    private LocalDateTime createdAt;
}
