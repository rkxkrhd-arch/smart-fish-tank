package com.smartfishtank.alert.repository;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.notification.entity.SensorType;
import java.time.LocalDateTime;
import java.util.List;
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

    /**
     * 그래프 AI 요약이 <b>원인을 물어도 되는지</b> 판단할 근거 (S15P11E205-251).
     *
     * <h2>왜 이 조회가 필요한가</h2>
     *
     * 알림이 없는 구간에 원인을 물으면 모델은 <b>없는 이상을 만들어낸다</b>
     * ({@code GraphContext.AlertNote} javadoc). 그래서 지시문에 원인 항목을 넣을지 말지를
     * 이 결과의 <b>빈 여부</b>로 정한다. 실제 근거로도 그대로 쓰인다.
     *
     * <h2>🔴 {@code sensorType} 은 {@code notification.entity} 쪽이다</h2>
     *
     * {@code alert.sensor_type} 이 6값({@code SALINITY} 포함)이라 {@code sensor.entity} 쪽(5값)을
     * 쓰면 <b>컴파일은 통과하고 의미만 조용히 틀린다.</b> {@link Alert} 클래스 javadoc 참조.
     *
     * <h2>{@code Top5} 인 이유</h2>
     *
     * 프롬프트에 실을 분량이다. 수온이 임계 근처에서 떨릴 때 24시간에 수십 건이 쌓이는데,
     * 전부 실으면 <b>토큰의 대부분이 알림 목록</b>이 되고 200자 요약에는 앞의 몇 건만 반영된다.
     * 최신순으로 5건이면 "지금 무슨 일이 있었나" 를 설명하는 데 충분하다.
     *
     * <p>회복 알림({@code stage=NORMAL})도 걸러내지 않는다 — 그것이 있다는 것은 그 구간에
     * 실제로 이상이 있었다가 <b>돌아왔다</b>는 뜻이고, 요약에서 가장 중요한 정보다.
     *
     * @param from 포함 하한, {@code to} 포함 상한. 24시간 창이라 경계 한 건의 포함 여부는 의미가 없다.
     *             🔴 둘 다 <b>서버 시각(UTC)</b> 이다 — 기기 시계는 +9시간 어긋나 있어
     *             시간 판단에 쓰지 않는다
     */
    List<Alert> findTop5ByTankIdAndSensorTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
            Long tankId, SensorType sensorType, LocalDateTime from, LocalDateTime to);
}
