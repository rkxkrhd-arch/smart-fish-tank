package com.smartfishtank.cohabitation;

import jakarta.persistence.Column;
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

import java.time.LocalDateTime;

/**
 * 알려진 상성 충돌 — {@code species_conflict} (V20260804_250).
 *
 * <h2>🔴 방향이 없는 쌍이다</h2>
 *
 * "A 가 B 를 싫어한다" 가 아니라 "A 와 B 는 같이 못 둔다" 다. 그래서 마이그레이션이
 * {@code LEAST/GREATEST} 로 <b>항상 작은 번호를 speciesAId 에</b> 넣어 저장하고,
 * {@code UNIQUE (species_a_id, species_b_id)} 가 (A,B)/(B,A) 중복을 막는다.
 *
 * <p>조회하는 쪽도 같은 규칙을 지켜야 한다 — 두 번호를 정렬해서 찾지 않으면
 * 절반을 놓친다. {@link SpeciesConflictRepository#findAllInvolving} 가 그 일을 한다.
 *
 * <h2>🔴 이 표에 없다고 안전한 것이 아니다</h2>
 *
 * OATA 가 명시한 7건을 나눈 종·상속 대표종에 복제해 13행이다. 전체 조합이
 * 946쌍이므로 <b>대부분의 조합은 여기 없다.</b> 판정 문구를 "충돌 없음" 이 아니라
 * "알려진 충돌 목록에 없음" 으로 써야 사용자가 오해하지 않는다.
 *
 * <p>읽기 전용이다 — 시드는 마이그레이션이 넣고 앱은 조회만 한다. 그래서 setter 가 없고,
 * 빌더도 <b>패키지 범위</b>다. 같은 패키지의 단위 테스트가 판정 규칙을 검증할 때만 쓴다.
 * 운영 코드가 이 행을 만드는 일은 없어야 한다.
 */
@Entity
@Table(name = "species_conflict")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder(access = AccessLevel.PACKAGE)
public class SpeciesConflict {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long conflictId;

    /**
     * 항상 speciesBId 보다 작다. 마이그레이션이 LEAST 로 보장한다.
     *
     * <p>🔴 {@code @Column} 을 반드시 붙인다. 기본 이름 변환은 대문자가 연달아 나오면
     * (여기서는 {@code AId}) 밑줄을 넣지 않아 {@code speciesaid} 가 된다.
     * {@code ddl-auto: validate} 가 "missing column [speciesaid]" 로 부팅을 막는다.
     */
    @Column(name = "species_a_id")
    private Long speciesAId;

    @Column(name = "species_b_id")
    private Long speciesBId;

    @Enumerated(EnumType.STRING)
    private ConflictSeverity severity;

    /** OATA 원문 근거. 판정 문구에 그대로 실어 사용자에게 보여준다. */
    private String reason;

    /** 값의 출처. 현재는 전부 'OATA'. 다른 출처가 섞일 때 구분용이다. */
    private String source;

    private LocalDateTime createdAt;

    /** 이 충돌이 가리키는 상대 종. 한쪽 번호를 주면 다른 쪽을 돌려준다. */
    public Long counterpartOf(Long speciesId) {
        return speciesAId.equals(speciesId) ? speciesBId : speciesAId;
    }
}
