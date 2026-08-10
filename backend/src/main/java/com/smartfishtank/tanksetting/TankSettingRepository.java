package com.smartfishtank.tanksetting;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * {@code tank_setting} 접근 — 자동제어 3개 축만 다룬다.
 *
 * <h2>왜 JPA 엔티티가 아니라 {@code JdbcTemplate} 인가</h2>
 *
 * <ol>
 *   <li><b>같은 테이블을 이미 {@code JdbcTemplate} 이 쓰고 있다</b> —
 *       {@code TankBaselineRepository.upsertBaselineFromSg}. 한 테이블에 두 가지 접근 방식이 생기면
 *       나중에 누가 어느 쪽 영속성 컨텍스트를 보는지 추적이 어려워진다.</li>
 *   <li>{@code spring.jpa.hibernate.ddl-auto=validate} 인데 <b>MySQL {@code BOOLEAN}
 *       ({@code TINYINT(1)}) 컬럼을 매핑한 엔티티 선례가 코드베이스에 0건이다.</b>
 *       Hibernate 의 validate 통과 여부가 미검증인데, 틀리면 애플리케이션 부팅 자체가 막힌다.
 *       여기서 그 위험을 살 이유가 없다.</li>
 *   <li>upsert 가 SQL 로는 한 문장인데 JPA 로는 조회 → 없으면 생성 → 저장이고,
 *       그 사이 <b>이 도메인이 소유하지 않은 나머지 컬럼</b>({@code baseline_salinity}·
 *       {@code feed_*} 등)을 엔티티에 매핑할지 계속 결정해야 한다.</li>
 * </ol>
 */
@Repository
@RequiredArgsConstructor
public class TankSettingRepository {

    private final JdbcTemplate jdbc;

    // 어항 접근 검사는 여기 없다 — TankAccessGuard(-189)를 쓴다. 이유는 TankSettingService 참조.
    // 여기에 SQL 을 복사해 두면 권한 기준이 바뀔 때 한쪽만 고쳐진다.

    /**
     * 자동제어 3개 축. <b>행이 없으면 {@link Optional#empty()}</b> 다.
     *
     * <p>{@code tank_setting} 행은 없을 수 있다 — 온보딩에서 염도를 넣은 어항에만 생긴다
     * ({@code TankBaselineRepository.upsertBaselineFromSg}). 그 처리는 호출자
     * ({@link TankSettingService})가 한다.
     *
     * <p>🔴 <b>pH·암모니아는 {@code auto_control_ph_ammonia} 한 컬럼이다</b>
     * ({@code S15P11E205-249} 가 합치고 {@code S15P11E205-252} 가 옛 컬럼 2개를 DROP 했다).
     * 축을 다시 쪼개지 마라 — 두 축이 에어펌프 하나를 공유해서
     * {@code airPump=false} 가 "둘 다 끄기" 인지 "하나만 끄기" 인지 정할 수 없었고,
     * 그래서 {@code PUT /tanks/{id}/devices} 요청 자체를 만들 수 없었다
     * ({@code DeviceControlUpdateRequest} javadoc).
     */
    public Optional<AutoControlSettings> findAutoControl(Long tankId) {
        return jdbc.query("""
                                SELECT auto_control_temperature,
                                       auto_control_ph_ammonia,
                                       auto_control_water_level
                                  FROM tank_setting
                                 WHERE tank_id = ?
                                """,
                        (rs, rowNum) -> new AutoControlSettings(
                                rs.getBoolean("auto_control_temperature"),
                                rs.getBoolean("auto_control_ph_ammonia"),
                                rs.getBoolean("auto_control_water_level")),
                        tankId)
                .stream()
                .findFirst();
    }

    /**
     * 자동제어 3개 축을 저장한다. 행이 없으면 만든다.
     *
     * <p>PK 가 {@code tank_id} 하나뿐인 어항당 1행 테이블이라
     * {@code INSERT ... ON DUPLICATE KEY UPDATE} 한 문장으로 끝난다.
     * 조회 후 분기하면 두 요청이 동시에 들어올 때 둘 다 INSERT 를 시도해 하나가 깨진다.
     *
     * <p>이 문장은 <b>이 도메인의 자동제어 컬럼 세 개와 감사 컬럼만</b> 건드린다.
     * {@code baseline_salinity} 와 급여 세 컬럼({@code feed_time}·{@code feed_amount_g}·
     * {@code auto_control_feed})은 그대로 둔다 — 새 행을 만들 때는 그쪽이 각자의 기본값으로
     * 남고, 기존 행이면 손대지 않는다.
     *
     * <p>🔴 <b>{@code auto_control_feed} 를 여기에 끌어오지 마라.</b> 접두사가 같아서
     * 한 record 로 합치고 싶어지는데, {@link AutoControlSettings} 는 {@code control/config}
     * MQTT payload 의 원본이고 펌웨어는 그 메시지에서 <b>정확히 네 키</b>를 요구한다
     * ({@link ControlConfigMessage} javadoc). 급여가 끼면 메시지 전체가 거부된다.
     * 급여 예약은 {@code config/feeder/schedules} 로 따로 나간다.
     *
     * <h4>옛 컬럼 2개는 {@code V20260805_252} 에서 DROP 했다 (S15P11E205-252, 2단계)</h4>
     *
     * <p>{@code S15P11E205-249} 가 {@code auto_control_ph}·{@code auto_control_ammonia} 를
     * {@code auto_control_ph_ammonia} 하나로 합친 뒤, <b>배포 롤백 대비로</b> 옛 컬럼에도
     * 같은 값을 함께 써 왔다. 새 앱이 통합 컬럼만 쓰고 옛 컬럼을 방치하면 배포 실패로
     * 옛 앱이 되살아났을 때 옛 컬럼의 낡은 값으로 자동제어가 되돌아가기 때문이었다.
     *
     * <p>-249 가 배포되어 안정화됐고(EC2 {@code flyway_schema_history} 실측 {@code success=1},
     * 2026-08-04) 되돌릴 옛 앱이 없어져서 컬럼과 함께 그 두 줄을 지웠다.
     * <b>되살리지 마라</b> — 컬럼이 이제 존재하지 않아 {@code ERROR 1054} 가 된다.
     *
     * <p>{@code updated_by} 는 {@code V20260805_249} 에서 DROP 했다. 설정 변경 주체 기록이
     * 사라졌고 {@code audit_log} 도 미사용이라 대체 경로가 없다 — 사용자 결정이다.
     */
    public void upsertAutoControl(Long tankId, AutoControlSettings settings, LocalDateTime now) {
        jdbc.update("""
                        INSERT INTO tank_setting (tank_id,
                                                  auto_control_temperature,
                                                  auto_control_ph_ammonia,
                                                  auto_control_water_level,
                                                  updated_at)
                        VALUES (?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            auto_control_temperature = VALUES(auto_control_temperature),
                            auto_control_ph_ammonia  = VALUES(auto_control_ph_ammonia),
                            auto_control_water_level = VALUES(auto_control_water_level),
                            updated_at               = VALUES(updated_at)
                        """,
                tankId,
                settings.temperature(),
                settings.phAmmonia(),
                settings.waterLevel(),
                Timestamp.valueOf(now));
    }
}
