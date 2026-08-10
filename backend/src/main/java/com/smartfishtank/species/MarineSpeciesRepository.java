package com.smartfishtank.species;

import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/**
 * 어종 도감 조회 담당.
 *
 * <p>인터페이스만 선언하면 스프링이 부팅 시 구현체를 자동 생성한다.
 * JpaRepository&lt;엔티티, PK타입&gt; 를 상속하는 것만으로
 * findAll() / findById() / save() / count() 등을 그대로 쓸 수 있다.
 */
public interface MarineSpeciesRepository extends JpaRepository<MarineSpecies, Long> {

    /**
     * 일반명 부분일치 검색 (대소문자 무시).
     * 메서드 이름이 곧 쿼리다 → WHERE LOWER(common_name) LIKE LOWER('%keyword%')
     *
     * @param sort 정렬 기준. 파라미터로 받으면 ORDER BY 가 붙는다.
     */
    List<MarineSpecies> findByCommonNameContainingIgnoreCase(String keyword, Sort sort);

    /**
     * 태그까지 한 번에 읽는다 — 합사 판정용.
     *
     * <p>{@code tags} 가 LAZY 라서 그냥 {@code findAllById} 로 가져오면 종마다
     * 태그 쿼리가 한 번씩 더 나간다(N+1). 어항에 5종이 있으면 6번이다.
     *
     * <p>🔴 {@code DISTINCT} 가 필요하다. {@code left join fetch} 로 컬렉션을 당기면
     * 태그 개수만큼 같은 종이 중복돼 나온다.
     */
    @Query("select distinct s from MarineSpecies s left join fetch s.tags where s.speciesId in :ids")
    List<MarineSpecies> findAllWithTags(@Param("ids") Collection<Long> ids);
}