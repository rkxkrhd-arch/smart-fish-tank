package com.smartfishtank.control.repository;

import com.smartfishtank.control.entity.FeedingSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FeedingScheduleRepository extends JpaRepository<FeedingSchedule, Long> {

    /** 목록 조회. 시각 순으로 준다 — 화면과 발행 목록의 순서가 같아야 사람이 대조할 수 있다. */
    List<FeedingSchedule> findByTankIdOrderByFeedTimeAsc(Long tankId);

    /** 급여기에 내려보낼 목록. 꺼둔 예약은 담지 않는다. */
    List<FeedingSchedule> findByTankIdAndActiveTrueOrderByFeedTimeAsc(Long tankId);

    /**
     * 어항 소속까지 확인해서 1건.
     *
     * <p>scheduleId 만으로 찾으면 {@code /tanks/1/feeding-schedules/99} 처럼
     * 다른 어항의 예약을 조작할 수 있다({@code TankLivestockRepository:26-27} 과 같은 방어).
     */
    Optional<FeedingSchedule> findByScheduleIdAndTankId(Long scheduleId, Long tankId);

    /**
     * 어항 주인의 user_id — 소유권 검사용.
     *
     * <p>{@code tank} 는 다른 도메인 소유라 엔티티를 만들지 않고 네이티브로 컬럼만 읽는다.
     * {@code TankLivestockRepository.java:34-41} 이 허용한 방식 그대로다.
     */
    @Query(value = "SELECT owner_id FROM tank WHERE tank_id = :tankId", nativeQuery = true)
    Optional<Long> findTankOwnerId(@Param("tankId") Long tankId);
}
