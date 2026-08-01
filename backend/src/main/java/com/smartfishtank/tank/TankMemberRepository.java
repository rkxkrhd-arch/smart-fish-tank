package com.smartfishtank.tank;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TankMemberRepository extends JpaRepository<TankMember, Long> {

    /**
     * 내가 속한 어항의 구성원 행 목록 — 여기서 tankId 를 뽑아 어항을 조회한다.
     *
     * <p>tank.owner_id 가 아니라 tank_member 를 기준으로 삼는다. 소유권이 두 곳에
     * 중복돼 있지만(통합은 발표 후로 미룸) 조회·권한 검사는 tank_member 로 통일하기로 했다.
     * 알림 수신자를 찾는 PushTokenRepository 도 tank_member 만 조인하므로 기준을 맞춘다.
     */
    List<TankMember> findByUserId(Long userId);

    /**
     * 이 사용자가 그 어항의 구성원인가 — 단건 조회·수정·삭제의 권한 검사에 쓴다.
     *
     * <p>tankId 만으로 처리하면 /tanks/99 처럼 남의 어항을 조작할 수 있다.
     * uq_member(tank_id, user_id) UNIQUE 인덱스를 그대로 타므로 조회 비용이 거의 없다.
     */
    boolean existsByTankIdAndUserId(Long tankId, Long userId);

    /**
     * 어항의 구성원 행 전체 삭제 — 어항을 지우기 직전에 부른다.
     *
     * <p>tank_member.tank_id 에 FK 가 걸려 있어 이 행들이 남아 있으면 tank 를 지울 수 없다.
     * 구성원 관계는 어항 자체의 정보라 어항과 운명을 같이한다(사육 생물·센서 기록과 다르다).
     *
     * @return 지운 행 수
     */
    long deleteByTankId(Long tankId);
}
