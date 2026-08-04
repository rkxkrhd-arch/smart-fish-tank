package com.smartfishtank.cohabitation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 합사 판정에 필요한 어항 값 하나 — <b>용량</b>. JPA 엔티티를 쓰지 않는다.
 *
 * <h2>왜 엔티티가 아니라 네이티브 SQL 인가</h2>
 *
 * {@code tank} 엔티티는 <b>S15P11E205-184 의 범위</b>다. 같은 엔티티를 두 브랜치가 각자
 * 만들면 단순한 머지 충돌로 끝나지 않는다 — {@code ddl-auto: validate} 라서 매핑이 한 칸만
 * 어긋나도 머지된 순간 아무도 앱을 못 띄운다.
 *
 * <p>그래서 {@code onboarding} · {@code alert} · {@code control} · {@code livestock} ·
 * {@code tanksetting} 이 이미 쓰고 있는 방식을 따른다 — <b>HTTP 층과 SQL 까지만 하고
 * 엔티티는 -184 가 가져간다.</b> -184 가 들어오면 이 클래스를 {@code TankRepository} 로
 * 갈아끼우고 지우면 된다.
 *
 * <p>어항 존재 여부와 구성원 확인은 {@code alert.repository.TankAccessRepository} 가
 * 이미 하고 있어 그것을 쓴다. 여기서 다시 만들지 않는다 — 권한 규칙이 두 곳에 있으면
 * 한쪽만 고쳐질 때가 온다.
 */
@Repository
@RequiredArgsConstructor
public class CohabitationTankRepository {

    private final JdbcTemplate jdbc;

    /**
     * 어항 용량(L). 등록되지 않았으면 {@code null} 을 돌려준다.
     *
     * <p>🔴 {@code null} 과 {@code 0} 은 다르다. 용량을 모르는 것이지 0리터가 아니다.
     * {@link CohabitationJudge} 가 {@code null} 이면 크기 검사를 건너뛰고 그 사실을
     * 사용자에게 알린다. 0 으로 바꿔 넘기면 "0리터 어항" 이 되어 모든 종이 용량 부족으로
     * 걸린다.
     *
     * <p>어항이 없는 경우도 {@code null} 이다 — 존재 확인은 호출하는 쪽에서
     * {@code TankAccessRepository.tankExists} 로 먼저 한다.
     */
    public Integer findVolumeLiter(long tankId) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT volume_liter FROM tank WHERE tank_id = ?", Integer.class, tankId);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
