package com.smartfishtank.alert.repository;

import com.smartfishtank.alert.domain.Alert;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * {@code alert} 저장소.
 *
 * <p>지금은 저장만 한다. 조회는 {@code -189}(알림 목록·상세 API)의 몫이고,
 * 판정 엔진은 직전 등급을 <b>DB 가 아니라 Redis</b> 에서 읽는다 —
 * 5초마다 도는 경로에 DB 조회를 얹지 않기 위해서다.
 *
 * <p>{@code idx_alert_dedup (tank_id, alert_type, sensor_type)} 은 UNIQUE 가 아니라
 * 같은 조건의 행이 여럿 생길 수 있다. 사건 모델에서는 그게 정상이다 —
 * 전이마다 행이 하나씩 쌓이는 것이 의도된 동작이다.
 */
public interface AlertRepository extends JpaRepository<Alert, Long> {
}
