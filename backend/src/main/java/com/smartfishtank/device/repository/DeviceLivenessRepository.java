package com.smartfishtank.device.repository;

import com.smartfishtank.device.domain.WatchTarget;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * 기기 생존 근거 두 가지를 읽는다 — <b>네이티브 SQL 전용, 읽기 전용.</b>
 *
 * <h2>왜 기존 리포지토리에 메서드를 더하지 않았나</h2>
 *
 * {@code SensorReadingRepository} 와 {@code AlertRepository} 는 다른 티켓이 동시에 작업 중인
 * 파일이다. 그리고 {@code DeviceHeartbeatRepository} 가 이미 같은 판단의 선례다 —
 * <i>"남의 도메인 테이블에 엔티티를 만들지 마라. 컬럼 하나만 필요하면 네이티브로 충분하다"</i>.
 * 여기도 필요한 것은 컬럼 두 개의 값뿐이라 엔티티도 Spring Data 인터페이스도 필요 없다.
 *
 * <h2>🔴 SQL 에 시간 함수를 쓰지 않는다</h2>
 *
 * {@code NOW()} · {@code INTERVAL} · {@code UNIX_TIMESTAMP} 금지다. JDBC URL 이
 * {@code serverTimezone=Asia/Seoul} 이라 드라이버가 {@code LocalDateTime} 을 인스턴트로 보고
 * 변환한다 — 실측으로 코드가 UTC 10:54:50 으로 계산한 값이 DB 에 19:54:50 으로 저장된다.
 * 저장·조회는 같은 경로라 왕복이 일치하지만 <b>MySQL 서버의 {@code NOW()} 는 UTC 라 9시간
 * 어긋난다.</b> 그래서 이 클래스는 시각을 <b>돌려주기만</b> 하고, 나이 계산은 전부 Java 에서 한다
 * ({@code SensorReadingRepository} 상단 규칙과 동일).
 *
 * <h2>🔴 {@code measured_at} 을 조건으로 쓰지 않는다</h2>
 *
 * Pico 가 한국 시각을 재놓고 UTC 라벨을 붙여 보내 약 +9시간 미래다(실측
 * {@code clockSkewSeconds 32398}). 기존 조회들은 {@code measured_at >= :prunedFrom} 으로
 * 파티션 프루닝을 하지만, 그 트릭은 <b>답이 기기 시계 오차에 의존하게 만든다</b> —
 * 생존 판정에서는 절대 기대면 안 되는 값이다. 대신 인덱스로 해결한다(아래).
 */
@Repository
@RequiredArgsConstructor
public class DeviceLivenessRepository {

    private final EntityManager entityManager;

    /**
     * 이 어항이 마지막으로 센서값을 <b>받은</b> 서버 시각. Pico 생존의 근거다.
     *
     * <p>{@code received_at} 은 {@code TelemetryService} 가 {@code LocalDateTime.now(ZoneOffset.UTC)}
     * 로 찍는 <b>서버 시각</b>이라 기기 시계와 무관하다. 그래서 {@code now - received_at} 이
     * 실제 나이가 된다 — {@code measured_at} 으로는 나이가 음수라 영원히 신선하다고 나온다.
     *
     * <p>⚠️ <b>{@code idx_reading_received (tank_id, received_at)} 인덱스를 전제한다.</b>
     * 인덱스가 있으면 파티션마다 인덱스 꼬리 한 번씩, 총 네 번의 seek 으로 끝난다.
     * 없으면 {@code tank_id} 로 걸러진 전 구간을 훑으며 행마다 {@code received_at} 을 읽어야 하고,
     * 그게 <b>분당 한 번</b> 돈다. 결과는 같고 비용만 다르다 —
     * 인덱스 마이그레이션이 늦어져도 기능은 정확하게 동작한다.
     *
     * @return 값을 한 번도 받은 적이 없으면 {@code Optional.empty()}.
     *         <b>이 어항에 Pico 가 있다고 설정돼 있다면 그건 곧 오프라인이다</b> —
     *         "원래 없다" 와 헷갈리지 않게 대상 선정에서 이미 걸러 뒀다({@link WatchTarget})
     */
    public Optional<LocalDateTime> findLastSensorReceivedAt(long tankId) {
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT received_at
                          FROM sensor_reading
                         WHERE tank_id = :tankId
                         ORDER BY received_at DESC
                         LIMIT 1
                        """)
                .setParameter("tankId", tankId)
                .getResultList();

        // getSingleResult() 를 쓰지 않는다 — 행이 없을 때 NoResultException 을 던지는데,
        // "값을 받은 적 없음" 은 예외 상황이 아니라 판정에 쓰는 정상적인 답이다.
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(toLocalDateTime(rows.get(0)));
    }

    /**
     * heartbeat 를 <b>한 번이라도 받은</b> Jetson 들의 마지막 생존 시각.
     *
     * <p>세 조건이 모두 "감시할 자격" 을 만든다.
     * <ul>
     *   <li>{@code device_type='JETSON'} — heartbeat 를 발행하는 유일한 기기다</li>
     *   <li>{@code status='ACTIVE'} — 폐기된 기기가 죽었다고 알릴 이유가 없다</li>
     *   <li>{@code last_seen_at IS NOT NULL} — <b>가장 중요하다.</b> {@code V20260730_1} 이
     *       시드한 행은 heartbeat 를 한 번도 못 받았어도 존재한다. 그 행까지 감시하면
     *       브로커가 꺼진 환경에서 곧바로 오탐이 난다</li>
     * </ul>
     *
     * <p>{@code idx_device_tank} 가 있고 행 수가 어항 수 규모라 비용을 따질 필요가 없다.
     */
    public List<WatchTarget> findJetsonTargets() {
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT tank_id, last_seen_at
                          FROM device
                         WHERE device_type = 'JETSON'
                           AND status = 'ACTIVE'
                           AND last_seen_at IS NOT NULL
                        """)
                .getResultList();

        List<WatchTarget> targets = new ArrayList<>(rows.size());
        for (Object row : rows) {
            Object[] columns = (Object[]) row;
            targets.add(new WatchTarget(
                    ((Number) columns[0]).longValue(),
                    false,                              // Pico 여부는 설정이 정한다. 여기서는 모른다
                    toLocalDateTime(columns[1])));
        }
        return targets;
    }

    /**
     * {@code DATETIME(3)} 컬럼을 {@link LocalDateTime} 으로.
     *
     * <p>JDBC 드라이버·Hibernate 버전에 따라 {@link Timestamp} 로도 {@link LocalDateTime} 으로도
     * 온다. 한쪽만 가정하고 캐스팅하면 <b>드라이버를 올린 날 런타임에 터진다</b> —
     * 컴파일러는 {@code Object} 캐스팅을 잡아주지 않는다. 둘 다 받는다.
     */
    private LocalDateTime toLocalDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        throw new IllegalStateException(
                "예상하지 못한 시각 타입이다: " + value.getClass().getName());
    }
}
