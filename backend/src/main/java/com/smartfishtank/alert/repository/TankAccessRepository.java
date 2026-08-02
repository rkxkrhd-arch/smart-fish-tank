package com.smartfishtank.alert.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 어항 접근 확인. <b>존재</b>와 <b>구성원 여부</b> 두 가지만 답한다.
 *
 * <p>{@code tank}·{@code tank_member} 는 엔티티가 없다(어항 도메인은 이 브랜치 소유가 아니다).
 * {@code PushTokenRepository} 가 같은 이유로 {@code tank_member} 를 네이티브로 조인한다.
 *
 * <p>알림 조회와 임계값 조회가 <b>같은 확인</b>을 하므로 한 곳에 둔다.
 * 두 서비스가 각자 SQL 을 들고 있으면 한쪽만 고쳐지는 날이 온다.
 */
@Repository
@RequiredArgsConstructor
public class TankAccessRepository {

    private final JdbcTemplate jdbc;

    /** 없는 어항(404)과 권한 없음(403)을 가르기 위해 필요하다. */
    public boolean tankExists(long tankId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM tank WHERE tank_id = ?)", Boolean.class, tankId));
    }

    /**
     * 어항 구성원인가.
     *
     * <p>🔴 {@code tank.owner_id} 가 아니라 {@code tank_member} 다.
     * 알림은 소유자가 아니라 <b>구성원 전체</b>에게 발송되므로
     * ({@code AlertNotifier.notifyTankMembers}) 소유자 기준으로 막으면
     * <b>알림을 받은 사람이 그 알림을 못 읽는다.</b>
     * {@code LivestockService.verifyTankOwner}({@code owner_id} 기준)를 재사용하면 안 되는 이유다.
     *
     * <p>{@code uq_member (tank_id, user_id)} 유니크 인덱스를 그대로 탄다.
     */
    public boolean isMember(long tankId, long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM tank_member WHERE tank_id = ? AND user_id = ?)",
                Boolean.class, tankId, userId));
    }
}
