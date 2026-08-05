package com.smartfishtank.sensor.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * 염도 추정의 기준값을 읽는다. {@code tank_setting.baseline_salinity} 한 컬럼만 본다.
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
 * ({@code OnboardingRepository.insertTankSetting} 이 {@code SalinityUnits.toPpt} 를 통과시킨다).
 * 여기서 다시 환산하지 않는다 — 두 곳에서 환산하면 한쪽을 고칠 때 다른 쪽이 남는다.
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
}
