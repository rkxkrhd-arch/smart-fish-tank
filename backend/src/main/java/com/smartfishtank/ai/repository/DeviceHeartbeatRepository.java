package com.smartfishtank.ai.repository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * {@code device.last_seen_at} 갱신 — <b>네이티브 SQL 전용</b>.
 *
 * <p><b>🚫 {@code Device} 엔티티를 만들지 마라.</b> {@code device} 는 디바이스 인증
 * ({@code /api/v1/ingest/**}) 담당의 도메인이다. 여기서 엔티티를 만들면 나중에 같은 테이블에
 * 두 개의 엔티티가 생기거나 머지 충돌이 난다. 우리가 필요한 건 컬럼 하나의 갱신뿐이라
 * 네이티브 {@code UPDATE} 로 충분하다.
 *
 * <p>Spring Data JPA 인터페이스를 쓰지 않고 손으로 쓴 클래스인 이유도 같다 —
 * {@code JpaRepository<T, ID>} 는 엔티티 타입을 요구한다.
 */
@Repository
@RequiredArgsConstructor
public class DeviceHeartbeatRepository {

    private final EntityManager entityManager;

    /**
     * heartbeat 시각으로 {@code last_seen_at} 을 <b>앞으로만</b> 옮긴다.
     *
     * <p>{@code last_seen_at < :sentAt} 조건이 핵심이다. MQTT QoS 1 은 at-least-once 라
     * 재전송으로 <b>옛 heartbeat 가 나중에 도착할 수 있다.</b> 조건이 없으면 그때 last_seen_at 이
     * 과거로 되돌아가 살아 있는 장비가 순간적으로 "끊긴 것" 으로 보인다.
     * 단조 증가만 허용하면 순서가 뒤집혀도 결과가 같다(멱등).
     *
     * <p>⚠️ {@code @Transactional} 은 <b>필수</b>다. JPA 는 트랜잭션 없이 {@code executeUpdate()} 를
     * 허용하지 않아 {@code TransactionRequiredException} 이 난다. 그 예외는
     * MQTT 콜백까지 올라간다.
     *
     * <p>⚠️ 반대로 호출부({@code HeartbeatService})에는 {@code @Transactional} 을 붙이면 안 된다.
     * 바깥 트랜잭션이 생기면 rollback-only 전파 함정이 되살아난다({@code VisionService} 주석 참고).
     *
     * @param deviceType DB {@code ENUM('RPI5','JETSON')} 값. 파라미터 바인딩이라 SQL 주입 위험은 없고,
     *                   ENUM 에 없는 값이 오면 오류가 아니라 <b>0행 매칭</b>으로 끝난다
     * @return 갱신된 행 수. {@code 0} 이면 <b>행이 없거나</b> 이미 더 최신이다 — 둘은 다른 상황이라
     *         호출부가 {@link #exists(long, String)} 로 구분한다
     */
    @Transactional
    public int updateLastSeenAt(long tankId, String deviceType, LocalDateTime sentAt) {
        return entityManager.createNativeQuery("""
                        UPDATE device
                           SET last_seen_at = :sentAt
                         WHERE tank_id = :tankId
                           AND device_type = :deviceType
                           AND (last_seen_at IS NULL OR last_seen_at < :sentAt)
                        """)
                .setParameter("sentAt", sentAt)
                .setParameter("tankId", tankId)
                .setParameter("deviceType", deviceType)
                .executeUpdate();
    }

    /**
     * 그 장비 행이 애초에 존재하는지.
     *
     * <p>{@link #updateLastSeenAt} 이 0 을 돌려줬을 때만 부른다. "행이 없다"(V20260730_1 시드 누락 ·
     * deviceType 오타 = 고쳐야 할 설정 문제)와 "이미 더 최신이다"(재전송 = 정상)를 구분하지 못하면,
     * 30초마다 같은 로그가 나오는데 그게 문제인지 아닌지 알 수 없다.
     *
     * <p>정상 경로에서는 실행되지 않으므로 콜백 스레드에 부담이 없다.
     */
    public boolean exists(long tankId, String deviceType) {
        Number count = (Number) entityManager.createNativeQuery("""
                        SELECT COUNT(*) FROM device
                         WHERE tank_id = :tankId AND device_type = :deviceType
                        """)
                .setParameter("tankId", tankId)
                .setParameter("deviceType", deviceType)
                .getSingleResult();
        return count.longValue() > 0;
    }
}
