package com.smartfishtank.sensor.repository;

import com.smartfishtank.sensor.domain.SalinityGrades;
import com.smartfishtank.sensor.domain.SalinityUnits;
import com.smartfishtank.sensor.dto.SalinityBaseline;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 염도 추정의 기준값을 읽고 쓴다. {@code tank_setting} 의 {@code baseline_salinity} ·
 * {@code baseline_at} 두 컬럼만 본다.
 *
 * <h2>왜 {@code TankSettingRepository} 에 넣지 않았나</h2>
 *
 * <p>그 클래스가 스스로 밝혀 둔 소유 범위 밖이다 — {@code upsertAutoControl} 의 주석이
 * <b>"{@code baseline_salinity} 같은 다른 도메인의 값은 그대로 둔다"</b> 고 적고 있다.
 * 같은 테이블을 두 도메인이 각자의 컬럼만 보고 쓰는 구조이고, 읽기도 그 경계를 따른다.
 *
 * <h2>🔴 단위는 ppt 다</h2>
 *
 * <p>사용자는 온보딩에서 비중(SG)으로 입력하지만 <b>저장은 ppt 로 한다</b>
 * ({@link #upsertBaselineFromSg} 이 {@link SalinityUnits#toPpt} 를 통과시킨다).
 * 읽을 때 다시 환산하지 않는다 — 두 곳에서 환산하면 한쪽을 고칠 때 다른 쪽이 남는다.
 *
 * <p>{@code V20260804_248} 이전 데이터는 SG 로 들어가 있었다. 그 마이그레이션이 한 번
 * 환산해 두었으므로 이 메서드는 <b>항상 ppt 를 돌려준다</b>고 가정해도 된다.
 */
@Repository
@RequiredArgsConstructor
public class TankBaselineRepository {

    private final JdbcTemplate jdbc;

    /**
     * 기준 염도(ppt). <b>행이 없거나 컬럼이 {@code NULL} 이면 {@link Optional#empty()}</b> 다.
     *
     * <p>두 경우를 구분하지 않는 이유 — 호출자가 할 일이 같다. 어느 쪽이든 염도를 산출할 수
     * 없으므로 <b>SALINITY 행을 만들지 않는다.</b> 0 이나 기본값으로 채우면 그 값이
     * 판정을 타고 알림까지 나간다.
     *
     * <p>{@code tank_setting} 행 자체가 없을 수 있다 — 온보딩에서 염도를 넣은 어항에만 생긴다.
     */
    public Optional<BigDecimal> findBaselineSalinityPpt(long tankId) {
        return jdbc.query("""
                                SELECT baseline_salinity
                                  FROM tank_setting
                                 WHERE tank_id = ?
                                   AND baseline_salinity IS NOT NULL
                                """,
                        (rs, rowNum) -> rs.getBigDecimal("baseline_salinity"),
                        tankId)
                .stream()
                .findFirst();
    }

    /**
     * 기준 염도와 그 값이 정해진 시각. 조회 API 가 쓴다.
     *
     * <p>{@link #findBaselineSalinityPpt} 와 달리 {@code baseline_salinity IS NOT NULL} 로 걸러내지
     * 않는다 — 화면은 <b>"아직 설정되지 않았다"</b> 를 표시해야 하고, 그건 행이 없는 것과 다르다.
     * 판정 경로는 값이 없으면 할 일이 없어서 걸러도 되지만 여기서는 정보가 줄어든다.
     */
    public Optional<SalinityBaseline> findBaseline(long tankId) {
        return jdbc.query("""
                                SELECT baseline_salinity, baseline_at
                                  FROM tank_setting
                                 WHERE tank_id = ?
                                """,
                        (rs, rowNum) -> new SalinityBaseline(
                                rs.getBigDecimal("baseline_salinity"),
                                rs.getTimestamp("baseline_at") == null
                                        ? null : rs.getTimestamp("baseline_at").toLocalDateTime()),
                        tankId)
                .stream()
                .findFirst();
    }

    /**
     * 사용자가 비중계로 읽은 <b>SG</b> 를 받아 <b>ppt</b> 로 저장한다. 행이 없으면 만든다.
     *
     * <h2>🔴 SG → ppt 변환은 이 메서드 하나뿐이다</h2>
     *
     * <p>온보딩({@code OnboardingService})과 염도 수정 API 가 <b>둘 다 이것을 부른다.</b>
     * 두 곳에서 각자 {@link SalinityUnits#toPpt} 를 부르면 한쪽을 고칠 때 다른 쪽이 남고,
     * 그 증상이 <b>무증상</b>이다 — SG 가 그대로 저장되면 {@code ThresholdBand.classify} 가
     * 영원히 {@code CRITICAL} 을 돌려주는데 예외도 로그도 나지 않는다
     * ({@code V20260804_248} 주석의 근거 ②).
     *
     * <p>왜 SG 로 저장하지 않는가 ({@code S15P11E205-248} 의 근거 — 되돌리지 마라)
     * <pre>
     * ① 판정 구간이 marine_species.salinity_min/max(26.60~33.20 ppt)에서 온다.
     *    단위가 갈리면 비교 자체가 성립하지 않는다
     * ② SG(1.023)를 그 구간에 재면 ThresholdBand.classify 가 영원히
     *    CRITICAL + BELOW 를 돌려준다 — 예외도 로그도 없다. 무증상 결함이다
     * ③ SalinityCalculator.estimatePpt 가 ppt 를 받는다. 읽을 때마다 환산하면
     *    호출자가 늘어날 때 하나는 반드시 빼먹는다
     * ④ 증발 보존식 S1 = S0 × h0/h1 은 ppt 에서만 선형이다. SG 는 1+k·ppt 라
     *    비율을 곱하면 1.023 × 14/12 = 1.1935 같은 불가능한 값이 나온다
     * </pre>
     *
     * <p>SG 로 되돌리는 것은 <b>표시 경계에서만</b> 한다
     * ({@code SalinityBaselineResponse} 가 {@link SalinityUnits#toSg} 를 쓴다).
     *
     * <p>{@code V20260804_248} 이 이전 데이터를 한 번 환산했다. 이 메서드와 그 마이그레이션이
     * 같은 앵커({@link SalinityUnits} 의 네 상수)를 쓴다.
     *
     * <h2>어느 어항에 쓰는가 — 센서 어항이어야 한다</h2>
     *
     * <p>{@code TelemetryService} 가 {@code DEMO_TANK_ID}(=1) 의 기준값만 읽는다.
     * 사용자마다 만들어지는 개인 어항({@code myTankId})에 쓰면 <b>저장은 성공하지만
     * 아무도 읽지 않는다</b> — 실제로 그 사고가 있었고 {@code V20260804_248} 이
     * tank 1 에 상수를 박아 임시로 메웠다. 호출자가 센서 어항 번호를 넘길 책임을 진다.
     *
     * <h2>{@code baseline_at} 을 함께 갱신한다</h2>
     *
     * <p>과거에 저장된 {@code SALINITY} 행들은 <b>옛 기준값</b>으로 계산된 것이고
     * 다시 계산하지 않는다(그 시점의 사실이다). {@code baseline_at} 이 "언제부터 새 기준인지" 를
     * 말해 주므로 두 구간을 구분할 수 있다.
     *
     * <p>다른 도메인의 컬럼({@code auto_control_*} · {@code feed_*})은 건드리지 않는다 —
     * 새 행이면 각자의 기본값으로 남고 기존 행이면 그대로 둔다.
     *
     * @param sg 비중. {@code null} 이면 안 된다 — 호출자가 미리 걸러낸다
     */
    public void upsertBaselineFromSg(long tankId, BigDecimal sg, LocalDateTime now) {
        BigDecimal ppt = SalinityUnits.toPpt(sg);
        Timestamp at = Timestamp.valueOf(now);

        // 🔴 파생 3값을 같은 UPDATE 로 쓴다 (S15P11E205-271).
        //
        //    기준값과 파생값을 다른 문장으로 나누면 그 사이에 telemetry 가 끼어들 수 있고,
        //    그때 새 기준값 + 옛 3값 조합으로 SALINITY 행이 하나 만들어진다. 한 문장이면 그 틈이 없다.
        //
        //    산출되지 않으면 세 컬럼을 NULL 로 되돌린다 — 옛 값을 남겨두면 바뀐 기준값과
        //    어긋난 파생값이 조용히 살아남는다. 그 상태의 증상은 "염도만 이상함" 하나뿐이다.
        SalinityGrades grades = SalinityGrades.of(ppt).orElse(null);

        jdbc.update("""
                        INSERT INTO tank_setting (tank_id, baseline_salinity, baseline_at,
                                                  salinity_normal, salinity_caution, salinity_danger,
                                                  updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            baseline_salinity = VALUES(baseline_salinity),
                            baseline_at       = VALUES(baseline_at),
                            salinity_normal   = VALUES(salinity_normal),
                            salinity_caution  = VALUES(salinity_caution),
                            salinity_danger   = VALUES(salinity_danger),
                            updated_at        = VALUES(updated_at)
                        """,
                tankId, ppt, at,
                grades == null ? null : grades.normal(),
                grades == null ? null : grades.caution(),
                grades == null ? null : grades.danger(),
                at);
    }

    /**
     * 수위 등급별 염도 3값. <b>telemetry 가 5초마다 이걸 읽는다</b>({@code S15P11E205-271}).
     *
     * <p>{@link #findBaselineSalinityPpt} 를 대신한다 — 기준값을 읽어 매번 곱셈하던 자리에
     * 이미 곱해 둔 값을 읽는다. 결과는 같고 계산이 일어나는 지점이 달라진다.
     *
     * <h2>🔴 여기서 다시 계산하지 않는다</h2>
     *
     * <p>컬럼이 비어 있으면 {@link Optional#empty()} 를 돌려주고 호출자가 SALINITY 행을
     * 건너뛴다. 읽는 김에 계산해 채우면 <b>저장된 값과 계산된 값 두 경로가 생기고</b>,
     * {@code WaterLevelGeometry} 의 높이 상수가 바뀐 뒤 어느 쪽이 화면에 나가는지가
     * 호출 순서로 정해진다. 그건 재현되지 않는 종류의 어긋남이다.
     *
     * <p>컬럼이 비는 경우는 둘이다 — 기준 염도를 넣은 적이 없는 어항이거나,
     * {@code V20260808_271} 백필이 돌기 전에 만들어진 행이다. 둘 다 기준 염도를 한 번
     * 저장하면 {@link #upsertBaselineFromSg} 가 채운다.
     */
    public Optional<SalinityGrades> findSalinityGrades(long tankId) {
        return jdbc.query("""
                                SELECT salinity_normal, salinity_caution, salinity_danger
                                  FROM tank_setting
                                 WHERE tank_id = ?
                                """,
                        (rs, rowNum) -> SalinityGrades.ofStored(
                                rs.getBigDecimal("salinity_normal"),
                                rs.getBigDecimal("salinity_caution"),
                                rs.getBigDecimal("salinity_danger")),
                        tankId)
                .stream()
                .findFirst()
                .orElseGet(Optional::empty);
    }
}
