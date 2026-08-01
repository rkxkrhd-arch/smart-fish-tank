package com.smartfishtank.tank;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TankRepository extends JpaRepository<Tank, Long> {

    /**
     * 어항 여러 개를 한 번에 조회 — 내 어항 목록에 쓴다.
     *
     * <p>흐름은 두 단계다.
     * 1) TankMemberRepository.findByUserId 로 내가 속한 tankId 목록을 얻고
     * 2) 그 id 들로 이 메서드를 호출한다.
     *
     * <p>JpaRepository 가 주는 findAllById 로도 되지만 정렬이 보장되지 않는다.
     * 목록 순서가 호출할 때마다 달라지면 화면이 흔들리므로 최신순으로 고정한다.
     */
    List<Tank> findByTankIdInOrderByCreatedAtDesc(Collection<Long> tankIds);
}
