package com.smartfishtank.livestock;

import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TankLivestockRepository extends JpaRepository<TankLivestock, Long> {

    /**
     * 특정 어항의 생물 목록.
     *
     * <p>@EntityGraph 로 species 를 JOIN 해서 함께 가져온다. 없으면 응답 변환 시
     * 행마다 어종을 다시 조회해 N+1 이 발생한다(50건 → 52쿼리).
     */
    @EntityGraph(attributePaths = "species")
    List<TankLivestock> findByTankId(Long tankId, Sort sort);

    /**
     * 어항 소속까지 확인해서 1건 조회.
     *
     * <p>livestockId 만으로 찾으면 /tanks/1/livestock/99 처럼
     * 다른 어항의 생물을 조작할 수 있다. 두 조건을 함께 걸어 막는다.
     *
     * <p>수정 응답에 어종 이름이 필요하므로 species 를 함께 가져온다.
     */
    @EntityGraph(attributePaths = "species")
    Optional<TankLivestock> findByLivestockIdAndTankId(Long livestockId, Long tankId);

    /**
     * 어항 주인의 user_id 조회 — 소유권 검사(BE-FR-020)용.
     *
     * <p>tank 는 다른 도메인 소유라 엔티티를 만들지 않고 네이티브 쿼리로 owner_id 만 읽는다.
     * tank 도메인이 구현되면 그쪽 Repository 를 주입받는 방식으로 교체할 것.
     */
    @Query(value = "SELECT owner_id FROM tank WHERE tank_id = :tankId", nativeQuery = true)
    Optional<Long> findTankOwnerId(@Param("tankId") Long tankId);
}
