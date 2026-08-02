package com.smartfishtank.alert.service;

import com.smartfishtank.alert.repository.TankAccessRepository;
import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 어항 접근 권한 검사. 통과하지 못하면 던진다.
 *
 * <h2>왜 예외인가 — 빈 결과로 돌려주면 안 된다</h2>
 *
 * 권한 없는 사용자에게 빈 목록이나 {@code 0} 을 주면 FE 는 그것을 <b>"알림 없음"</b> 으로
 * 표시하고 아무도 이상을 눈치채지 못한다. 조용한 실패는 없는 것보다 나쁘다 —
 * 사용자는 알림이 안 온다고 믿게 되고, 그 믿음은 물고기가 죽은 뒤에야 깨진다.
 *
 * <h2>404 와 403 을 가른다</h2>
 *
 * <pre>
 * 어항이 없다        TANK_NOT_FOUND (404)   앱이 저장한 어항 번호가 낡았다 → 다시 받아야 한다
 * 있는데 남의 것     TANK_FORBIDDEN (403)   번호는 맞다 → 재발급해도 소용없다
 * </pre>
 *
 * 둘을 합치면 앱이 어느 쪽인지 몰라 무한 재시도에 빠진다.
 */
@Component
@RequiredArgsConstructor
public class TankAccessGuard {

    private final TankAccessRepository repository;

    /** @throws BusinessException 어항이 없으면 404, 구성원이 아니면 403 */
    public void verifyMember(long tankId, long userId) {
        if (!repository.tankExists(tankId)) {
            throw new BusinessException(ErrorCode.TANK_NOT_FOUND);
        }
        if (!repository.isMember(tankId, userId)) {
            throw new BusinessException(ErrorCode.TANK_FORBIDDEN);
        }
    }
}
