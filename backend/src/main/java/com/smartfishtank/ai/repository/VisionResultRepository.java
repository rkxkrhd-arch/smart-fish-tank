package com.smartfishtank.ai.repository;

import com.smartfishtank.ai.entity.VisionResult;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * {@code vision_result} 저장.
 *
 * <p>지금은 <b>저장만</b> 필요하다. 조회 메서드는 그래프 API 작업에서 추가한다 —
 * 5초 주기로 쌓이는 테이블이라 기간·정렬·상한 없는 조회를 미리 만들어 두면
 * 나중에 그대로 쓰여 성능 문제로 돌아온다.
 *
 * <p>⚠️ {@code save()} 는 {@code uq_vision (tank_id, detected_at)} 위반 시
 * {@code DataIntegrityViolationException} 을 던진다. QoS 1 재전송으로 <b>실제로 일어나는 일</b>이므로
 * 호출부({@code VisionService})가 반드시 잡아야 한다. 잡지 않으면 MQTT 콜백 밖으로 새어
 * Paho 가 연결을 끊는다.
 */
public interface VisionResultRepository extends JpaRepository<VisionResult, Long> {
}
