package com.smartfishtank.alert.repository;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.domain.AlertType;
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
     * <h2>🔴 건수로 자르지 않는다 — 시간 창이 유일한 경계다</h2>
     *
     * 처음에는 최신 5건만 가져왔다. 그 상한이 위험한 이유는 <b>버려지는 쪽이 하필
     * "언제 나빠지기 시작했나"</b> 라는 것이다. 흐름을 설명하려면 그게 가장 필요한 정보다.
     *
     * <p>⚠️ <b>실제 하루 전이 건수는 아직 모른다.</b> 2026-08-04 기준 {@code alert} 86행이
     * 전부 팀의 알림 파이프라인 테스트분이고(관제탑 확인), 브로커가 2026-08-03 22:07 KST 부터
     * 내려가 그 뒤로 새 값이 없다. 그래서 <b>이 테이블의 현재 내용을 볼륨 근거로 쓰지 않는다.</b>
     *
     * <p>대신 판정 모델이 말해주는 <b>상한 없음</b>이 설계 근거다. {@code alert} 한 행은
     * 등급이 바뀐 사건 하나이고({@link Alert} javadoc), 판정은 5초마다 돈다. 값이 임계 경계
     * 위에서 떨면 교차마다 행이 하나씩 쌓인다 — 흰동가리 수온 상한이 26.0 이고 여유폭이
     * ±1.0 이라({@code AlertProperties}) 실제 수온이 26.0 근처를 오가는 상황은 특별하지 않다.
     * 즉 <b>하루 3건일 수도, 50건일 수도 있고 어느 쪽인지 모른다.</b>
     *
     * <p>그래서 전이는 전부 가져오고 <b>프롬프트에 넣을 때 집계로 접는다</b>
     * ({@code GraphContext.AlertFlow}). 이 구조는 <b>양쪽 극단에서 다 맞는다</b> —
     * 3건이면 그 3건을 그대로 보여주고, 50건이면 "50회 중 위험 20회" 로 접는다.
     * 접는 책임이 조회가 아니라 조립에 있어야 정확한 횟수를 말할 수 있다.
     *
     * <h2>{@code Top200} 은 안전망이다</h2>
     *
     * 정상 동작에서 닿을 값이 아니다. 이 상한이 있는 이유는 센서가 임계 위에서 초 단위로
     * 요동칠 때 한 요청이 수천 행을 읽는 것을 막기 위해서다.
     * <b>최신순으로 자르는 것이 의도다</b> — 잘려야 한다면 "지금 상태" 를 남기는 편이 낫다.
     * 상한에 닿으면 호출부가 로그를 남기고 프롬프트에도 "이상" 으로 표시한다(조용히 자르지 않는다).
     *
     * <p>회복 알림({@code stage=NORMAL})도 걸러내지 않는다 — 그것이 있다는 것은 그 구간에
     * 실제로 이상이 있었다가 <b>돌아왔다</b>는 뜻이고, 흐름에서 가장 중요한 정보다.
     *
     * @param from 포함 하한, {@code to} 포함 상한. 24시간 창이라 경계 한 건의 포함 여부는 의미가 없다.
     *             🔴 둘 다 <b>서버 시각(UTC)</b> 이다 — 기기 시계는 +9시간 어긋나 있어
     *             시간 판단에 쓰지 않는다
     */
    List<Alert> findTop200ByTankIdAndSensorTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
            Long tankId, SensorType sensorType, LocalDateTime from, LocalDateTime to);

    /**
     * 최근 24시간 <b>급여 기록</b> (S15P11E205-274).
     *
     * <h2>🔴 급여 이력의 정본이 이 테이블이다 — {@code actuator_event} 를 보지 마라</h2>
     *
     * {@code actuator_event} 는 스키마에 남아 있지만 <b>아무도 쓰지 않는다.</b>
     * 2026-08-04 "급여 이력이 필요 없다" 결정으로 기록 경로가 제거됐다
     * ({@code FeederInboundService} javadoc). 거기서 찾으면 영원히 0행이고,
     * 그러면 프롬프트에 급여 절이 <b>영영 나가지 않는데 아무도 눈치채지 못한다</b> —
     * 절이 없는 것은 "급여가 없었다" 와 화면에서 구별되지 않는다.
     *
     * <p>2026-08-05({@code -271})부터 급여 결과가 {@code alert} 에 남는다.
     * {@code FeederInboundService.notifyFeedResult} 가 {@code Alert.feeding} 을 만든다.
     *
     * <pre>
     * 수동 급여   남는다 (푸시만 안 보낸다 — 화면이 결과를 직접 보여준다)
     * 예약 급여   남는다 (푸시까지 보낸다)
     * 성공/실패   stage 로 갈린다. NORMAL = 완료 · CAUTION = 실패
     * </pre>
     *
     * <p>⚠️ <b>-271 배포 이전의 급여는 기록이 없다.</b> 그때는 푸시로 나가고 사라졌다.
     * 그 구간을 조회하면 "급여 0건" 이 나오는데 실제로는 급여가 있었을 수 있다 —
     * 그래서 조립부는 <b>기록이 있을 때만</b> 절을 만들고, 없을 때 "급여하지 않았다" 고
     * 적지 않는다.
     *
     * <h2>{@code sensorType} 조건을 쓸 수 없다</h2>
     *
     * 급여 알림은 센서에서 나온 것이 아니라 {@code sensor_type} 이 {@code NULL} 이다
     * ({@code Alert.feeding} 이 {@code null} 을 넣는다). 그래서 위의 조회에 걸리지 않고
     * {@code alert_type} 으로 따로 찾아야 한다.
     *
     * <h2>{@code Top50} 인 이유</h2>
     *
     * 급여는 사람이 누르거나 예약이 돌 때만 생긴다 — 하루 수십 건이 될 수 없는 사건이라
     * 전이 알림과 달리 상한이 넉넉하다. 이 상한에 닿는다면 그 자체가 이상 신호다
     * (기기가 결과를 반복 발행하는 상황).
     *
     * @param alertType {@code AlertType.FEEDING}. 파라미터로 받는 것은 파생 쿼리의 형식일 뿐
     *                  호출부가 다른 값을 넣을 자리가 아니다
     * @param from      포함 하한, {@code to} 포함 상한. 둘 다 <b>서버 시각(UTC)</b> 이다 —
     *                  {@code triggeredAt} 이 백엔드 수신 시각이고 기기 시계를 쓰지 않는다
     *                  ({@code FeederInboundService.notifyFeedResult} 가 그 이유를 적어 뒀다)
     */
    List<Alert> findTop50ByTankIdAndAlertTypeAndTriggeredAtBetweenOrderByTriggeredAtDesc(
            Long tankId, AlertType alertType, LocalDateTime from, LocalDateTime to);
}
