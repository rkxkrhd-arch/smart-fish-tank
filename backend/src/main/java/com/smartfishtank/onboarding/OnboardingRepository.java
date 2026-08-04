package com.smartfishtank.onboarding;

import com.smartfishtank.sensor.domain.SalinityUnits;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 온보딩이 건드리는 네 테이블에 대한 접근. <b>JPA 엔티티를 쓰지 않는다.</b>
 *
 * <h2>왜 엔티티가 아니라 네이티브 SQL 인가</h2>
 *
 * {@code user} · {@code tank} · {@code tank_member} 엔티티는 <b>S15P11E205-184 의 범위</b>다.
 * 같은 엔티티를 두 브랜치가 각자 만들면 단순한 머지 충돌로 끝나지 않는다 —
 * {@code spring.jpa.hibernate.ddl-auto: validate} 라서 매핑이 한 칸만 어긋나도
 * <b>머지된 순간 아무도 앱을 못 띄운다.</b> 두 브랜치가 동시에 막힌다.
 *
 * <p>그래서 층으로 나눴다. 이 브랜치는 HTTP 층과 SQL 까지만 하고,
 * 엔티티와 소유권 검사는 -184 가 그대로 가져간다. -184 가 들어오면
 * 이 클래스를 엔티티 기반으로 갈아끼우면 된다.
 *
 * <p>네이티브 SQL 선례는 {@code sensor/repository/SensorReadingRepository} 에 많다.
 */
@Repository
@RequiredArgsConstructor
public class OnboardingRepository {

    private final JdbcTemplate jdbc;

    /**
     * 익명 사용자 한 명을 만든다.
     *
     * <p>{@code email} · {@code password_hash} · {@code nickname} 이 전부 NOT NULL 이라
     * 값을 채워야 한다. 이 관용구는 새로 만든 것이 아니라
     * {@code V2__freshwater_level_and_demo_seed.sql} 이 이미 쓰고 있는
     * "로그인 불가 자리표시자" 를 그대로 확장한 것이다.
     *
     * <p>{@code email} 에 UUID 를 넣는 이유는 {@code uq_user_email} 때문이다.
     * {@code .local} 은 예약 도메인이라 나중에 -192 가 넣을 실제 이메일과 절대 겹치지 않는다.
     */
    public Long insertUser(String email, String nickname, LocalDateTime now) {
        String sql = """
                INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                VALUES (?, 'N/A', ?, 'ACTIVE', ?, ?)
                """;
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, email);
            ps.setString(2, nickname);
            ps.setTimestamp(3, Timestamp.valueOf(now));
            ps.setTimestamp(4, Timestamp.valueOf(now));
            return ps;
        }, keys);
        return requireKey(keys, "user");
    }

    /**
     * 사용자가 온보딩에서 입력한 어항을 만든다.
     *
     * <p>{@code name} 만 NOT NULL 이고 {@code tank_size} · {@code setup_date} 는 비워도 된다.
     * 온보딩이 받지 않는 값이라 채우지 않는다.
     */
    public Long insertTank(Long ownerId, String name, Integer volumeLiter, LocalDateTime now) {
        String sql = """
                INSERT INTO tank (owner_id, name, volume_liter, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?)
                """;
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, ownerId);
            ps.setString(2, name);
            if (volumeLiter == null) {
                ps.setNull(3, Types.INTEGER);
            } else {
                ps.setInt(3, volumeLiter);
            }
            ps.setTimestamp(4, Timestamp.valueOf(now));
            ps.setTimestamp(5, Timestamp.valueOf(now));
            return ps;
        }, keys);
        return requireKey(keys, "tank");
    }

    /**
     * 어항 구성원으로 등록한다. 이미 있으면 아무것도 하지 않는다.
     *
     * <p>{@code ON DUPLICATE KEY UPDATE} 로 중복만 삼킨다.
     * {@code INSERT IGNORE} 를 쓰지 않는 이유는 그것이 <b>외래키 위반까지 조용히 삼키기</b> 때문이다.
     * 없는 어항에 구성원을 넣는 실수가 성공한 것처럼 보이면 안 된다.
     */
    public void insertTankMember(Long tankId, Long userId, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO tank_member (tank_id, user_id, created_at)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE tank_id = tank_id
                """, tankId, userId, Timestamp.valueOf(now));
    }

    /**
     * 온보딩에서 받은 초기 염도를 어항 설정에 남긴다.
     *
     * <p>{@code baseline_salinity} 는 원래 <b>염분 추정의 기준값</b>으로 만들어 둔 컬럼이다.
     * 염분 센서가 없어서 수위 변화로 증발량을 계산해 추정할 계획인데,
     * 그 계산의 출발점이 "처음에 얼마였나" 다. 사용자가 온보딩에서 넣는 값이 정확히 그것이다.
     *
     * <p>{@code tank_setting} 의 PK 는 {@code tank_id} 하나다. 어항당 한 행뿐이라
     * 온보딩이 그 행을 만든다.
     *
     * <h2>🔴 입력은 SG, 저장은 ppt 다 (S15P11E205-248)</h2>
     *
     * <p>{@code OnboardingCreateRequest.salinity} 는 사용자가 비중계로 읽은 <b>SG</b>(1.023)이고,
     * 이 컬럼에는 <b>ppt</b>(30.56)로 넣는다. 환산은 <b>여기 한 곳에서만</b> 한다.
     *
     * <p>왜 SG 로 저장하지 않는가 —
     * <pre>
     * ① 판정 구간이 marine_species.salinity_min/max(26.60~33.20 ppt)에서 온다.  단위가 갈리면 비교가 성립하지 않는다
     * ② 판정 구간이 marine_species(26.60~33.20 ppt)에서 온다.  SG 를 재면
     *    ThresholdBand.classify 가 영원히 CRITICAL + BELOW 를 돌려준다 — 예외도 로그도 없다
     * ③ SalinityCalculator.estimatePpt 가 ppt 를 받는다.  읽을 때마다 환산하면
     *    호출자가 늘어날 때 하나는 반드시 빼먹는다
     * ④ 증발 보존식 S1 = S0 × h0/h1 은 ppt 에서만 선형이다.  SG 는 1+k·ppt 라
     *    비율을 곱하면 1.023 × 14/12 = 1.1935 같은 불가능한 값이 나온다
     * </pre>
     *
     * <p>SG 로 되돌리는 것은 <b>FE 표시 경계에서만</b> 한다({@code SalinityUnits.toSg}).
     * 현재 이 컬럼을 읽어 응답에 싣는 코드는 없다.
     *
     * <p>{@code V20260804_248} 이 이전 데이터를 한 번 환산했다. 이 메서드와 그 마이그레이션이
     * 같은 앵커({@code SalinityUnits} 의 네 상수)를 쓴다.
     */
    public void insertTankSetting(Long tankId, BigDecimal salinity, LocalDateTime now) {
        // null 은 그대로 통과시킨다 — salinity 는 선택 입력이라(OnboardingCreateRequest) 안 올 수 있다.
        BigDecimal baselinePpt = salinity == null ? null : SalinityUnits.toPpt(salinity);

        jdbc.update("""
                INSERT INTO tank_setting (tank_id, baseline_salinity, baseline_at, updated_at)
                VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    baseline_salinity = VALUES(baseline_salinity),
                    baseline_at       = VALUES(baseline_at),
                    updated_at        = VALUES(updated_at)
                """, tankId, baselinePpt, Timestamp.valueOf(now), Timestamp.valueOf(now));
    }

    public void insertLivestock(Long tankId, Long speciesId, int quantity, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO tank_livestock (tank_id, species_id, quantity, added_at, created_at)
                VALUES (?, ?, ?, ?, ?)
                """, tankId, speciesId, quantity, Timestamp.valueOf(now), Timestamp.valueOf(now));
    }

    /** 요청한 어종 중 실제로 도감에 있는 것의 개수. 전건 검증용이다. */
    public int countExistingSpecies(List<Long> speciesIds) {
        if (speciesIds.isEmpty()) {
            return 0;
        }
        String placeholders = String.join(",", speciesIds.stream().map(id -> "?").toList());
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM marine_species WHERE species_id IN (" + placeholders + ")",
                Integer.class, speciesIds.toArray());
        return count == null ? 0 : count;
    }

    /**
     * 하드웨어가 달린 어항을 찾는다.
     *
     * <p>{@code device.tank_id} 가 "센서가 붙은 어항" 의 정의 그 자체다.
     * {@code Device} JPA 엔티티는 만들지 않는다 —
     * {@code DeviceHeartbeatRepository} 가 명시적으로 금지하고 있다(기기 인증 도메인 소유).
     */
    public Optional<Long> findSensorTankId() {
        List<Long> found = jdbc.queryForList("""
                SELECT tank_id FROM device
                 WHERE status = 'ACTIVE'
                 ORDER BY device_id
                 LIMIT 1
                """, Long.class);
        return found.stream().findFirst();
    }

    /** 이 사용자가 소유한 어항. 온보딩에서 만든 그 어항이다. */
    public Optional<Long> findMyTankId(Long userId) {
        List<Long> found = jdbc.queryForList("""
                SELECT tank_id FROM tank
                 WHERE owner_id = ?
                 ORDER BY tank_id
                 LIMIT 1
                """, Long.class, userId);
        return found.stream().findFirst();
    }

    public boolean existsUser(Long userId) {
        Integer one = jdbc.query(
                "SELECT 1 FROM `user` WHERE user_id = ? LIMIT 1",
                rs -> rs.next() ? 1 : null, userId);
        return one != null;
    }

    private Long requireKey(KeyHolder keys, String table) {
        Number key = keys.getKey();
        if (key == null) {
            throw new IllegalStateException(table + " INSERT 후 생성 키를 받지 못했다");
        }
        return key.longValue();
    }
}
