package com.smartfishtank.cohabitation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/** 알려진 상성 충돌 조회. 시드는 마이그레이션이 넣으므로 읽기만 한다. */
public interface SpeciesConflictRepository extends JpaRepository<SpeciesConflict, Long> {

    /**
     * 후보 종이 관련된 충돌을 한 번에 가져온다.
     *
     * <p>🔴 저장 규칙이 {@code speciesAId < speciesBId} 라서 후보가 A 쪽일 수도 B 쪽일 수도
     * 있다. 한 방향만 조회하면 절반을 놓친다 — 그래서 OR 로 양쪽을 본다.
     *
     * @param speciesId  후보 종
     * @param others     어항에 있는 종들. 후보와 무관한 충돌까지 끌고 오지 않으려고 좁힌다
     */
    @Query("""
            select c from SpeciesConflict c
             where (c.speciesAId = :speciesId and c.speciesBId in :others)
                or (c.speciesBId = :speciesId and c.speciesAId in :others)
            """)
    List<SpeciesConflict> findAllInvolving(@Param("speciesId") Long speciesId,
                                          @Param("others") Collection<Long> others);
}
