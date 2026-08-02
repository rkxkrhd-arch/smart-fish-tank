package com.smartfishtank.tanksetting;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * {@code tank_setting} 접근 — 자동제어 4개 컬럼만 다룬다.
 *
 * <h2>왜 JPA 엔티티가 아니라 {@code JdbcTemplate} 인가</h2>
 *
 * <ol>
 *   <li><b>같은 테이블을 이미 {@code JdbcTemplate} 이 쓰고 있다</b> —
 *       {@code OnboardingRepository.insertTankSetting}. 한 테이블에 두 가지 접근 방식이 생기면
 *       나중에 누가 어느 쪽 영속성 컨텍스트를 보는지 추적이 어려워진다.</li>
 *   <li>{@code spring.jpa.hibernate.ddl-auto=validate} 인데 <b>MySQL {@code BOOLEAN}
 *       ({@code TINYINT(1)}) 컬럼을 매핑한 엔티티 선례가 코드베이스에 0건이다.</b>
 *       Hibernate 의 validate 통과 여부가 미검증인데, 틀리면 애플리케이션 부팅 자체가 막힌다.
 *       여기서 그 위험을 살 이유가 없다.</li>
 *   <li>upsert 가 SQL 로는 한 문장인데 JPA 로는 조회 → 없으면 생성 → 저장이고,
 *       그 사이 <b>이 도메인이 소유하지 않은 나머지 컬럼</b>({@code baseline_salinity},
 *       {@code alert_config} 등)을 엔티티에 매핑할지 계속 결정해야 한다.</li>
 * </ol>
 */
@Repository
@RequiredArgsConstructor
public class TankSettingRepository {

    private final JdbcTemplate jdbc;

    // 어항 접근 검사는 여기 없다 — TankAccessGuard(-189)를 쓴다. 이유는 TankSettingService 참조.
    // 여기에 SQL 을 복사해 두면 권한 기준이 바뀔 때 한쪽만 고쳐진다.

    /**
     * 자동제어 4개 값. <b>행이 없으면 {@link Optional#empty()}</b> 다.
     *
     * <p>{@code tank_setting} 행은 없을 수 있다 — 온보딩에서 염도를 넣은 어항에만 생긴다
     * ({@code OnboardingRepository.insertTankSetting}). 그 처리는 호출자
     * ({@link TankSettingService})가 한다.
     */
    public Optional<AutoControlSettings> findAutoControl(Long tankId) {
        return jdbc.query("""
                                SELECT auto_control_temperature,
                                       auto_control_ph,
                                       auto_control_ammonia,
                                       auto_control_water_level
                                  FROM tank_setting
                                 WHERE tank_id = ?
                                """,
                        (rs, rowNum) -> new AutoControlSettings(
                                rs.getBoolean("auto_control_temperature"),
                                rs.getBoolean("auto_control_ph"),
                                rs.getBoolean("auto_control_ammonia"),
                                rs.getBoolean("auto_control_water_level")),
                        tankId)
                .stream()
                .findFirst();
    }

    /**
     * 자동제어 4개 값을 저장한다. 행이 없으면 만든다.
     *
     * <p>PK 가 {@code tank_id} 하나뿐인 어항당 1행 테이블이라
     * {@code INSERT ... ON DUPLICATE KEY UPDATE} 한 문장으로 끝난다.
     * 조회 후 분기하면 두 요청이 동시에 들어올 때 둘 다 INSERT 를 시도해 하나가 깨진다.
     *
     * <p>이 문장은 <b>자동제어 컬럼과 감사 컬럼만</b> 건드린다.
     * {@code baseline_salinity} 같은 다른 도메인의 값은 그대로 둔다 —
     * 새 행을 만들 때는 그쪽이 NULL 로 남고, 기존 행이면 손대지 않는다.
     */
    public void upsertAutoControl(Long tankId, AutoControlSettings settings,
                                  Long updatedBy, LocalDateTime now) {
        jdbc.update("""
                        INSERT INTO tank_setting (tank_id,
                                                  auto_control_temperature,
                                                  auto_control_ph,
                                                  auto_control_ammonia,
                                                  auto_control_water_level,
                                                  updated_by,
                                                  updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            auto_control_temperature = VALUES(auto_control_temperature),
                            auto_control_ph          = VALUES(auto_control_ph),
                            auto_control_ammonia     = VALUES(auto_control_ammonia),
                            auto_control_water_level = VALUES(auto_control_water_level),
                            updated_by               = VALUES(updated_by),
                            updated_at               = VALUES(updated_at)
                        """,
                tankId,
                settings.temperature(),
                settings.ph(),
                settings.ammonia(),
                settings.waterLevel(),
                updatedBy,
                Timestamp.valueOf(now));
    }
}
