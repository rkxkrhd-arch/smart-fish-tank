package com.smartfishtank.species;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 어종 도감 — marine_species 테이블과 매핑되는 Entity.
 * 컬럼 정의: resources/db/migration/V1__init.sql 276~295행
 * 상성 컬럼 추가: V20260804_250__species_compat_data.sql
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

    // ── 상성 정보 (V20260804_250) ─────────────────────────────────────
    // 원본 OATA 값이 없는 항목은 NULL 이다. 특히 territorial 은 true 인 것만
    // 채워져 있어 NULL 이 "영역성 없음" 이 아니라 "언급 없음" 을 뜻한다.

    @Enumerated(EnumType.STRING)
    private StockingOrder stockingOrder;

    @Enumerated(EnumType.STRING)
    private InvertebrateSafety invertebrateSafety;

    /**
     * 동종 합사 정책. OATA 원본 문자열을 그대로 담는다 — 값이 9종류이고 문구가 길어
     * enum 으로 굳히지 않았다(V20260804_250 주석). 해석은 쓰는 쪽에서 한다.
     */
    private String conspecificPolicy;

    /**
     * 어항당 최대 마리 수.
     *
     * <p>🔴 DB 는 {@code TINYINT UNSIGNED} 다. {@code Integer} 로 두면
     * {@code ddl-auto: validate} 가 <b>부팅에서 죽인다</b> — 기대 타입이 INTEGER 인데
     * 실제는 TINYINT 라서다. 값이 늘 1이라 공간을 아끼려 TINYINT 를 고른 것이
     * 매핑 마찰을 만들었다(V20260804_250). 마이그레이션은 이미 머지돼 체크섬 때문에
     * 못 고치므로 여기서 JDBC 타입을 명시해 맞춘다.
     */
    @JdbcTypeCode(SqlTypes.TINYINT)
    private Integer maxPerTank;

    /** true 인 종만 채워져 있다. NULL 은 "영역성 없음" 이 아니라 "언급 없음" 이다. */
    private Boolean territorial;

    /**
     * 특성 태그. 별도 테이블이지만 어종에 종속된 값 묶음이라 {@code @ElementCollection} 으로 둔다.
     *
     * <p>🔴 LAZY 다. 도감 목록 조회({@code SpeciesService})는 태그를 안 쓰므로
     * EAGER 로 두면 44종마다 쓸데없는 조인이 붙는다. 태그가 필요한 합사 판정은
     * {@code MarineSpeciesRepository.findAllWithTags} 로 한 번에 가져온다.
     */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "species_tag", joinColumns = @JoinColumn(name = "species_id"))
    @Column(name = "tag")
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private Set<SpeciesTag> tags = new LinkedHashSet<>();

    /** 태그 보유 여부. {@code tags} 가 null 인 경우(빌더 우회)도 안전하게 처리한다. */
    public boolean hasTag(SpeciesTag tag) {
        return tags != null && tags.contains(tag);
    }
}
