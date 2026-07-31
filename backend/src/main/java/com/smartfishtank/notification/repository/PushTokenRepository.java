package com.smartfishtank.notification.repository;

import com.smartfishtank.notification.entity.PushToken;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PushTokenRepository extends JpaRepository<PushToken, Long> {

    Optional<PushToken> findByFcmToken(String fcmToken);

    /** 특정 사용자의 토큰만 지운다 — 남의 토큰을 지우지 못하게. */
    long deleteByFcmTokenAndUserId(String fcmToken, Long userId);

    /** 발송 대상 조회용 (-119 에서 tank_member 로 뽑은 user_id 목록을 넘긴다). */
    List<PushToken> findByUserIdIn(List<Long> userIds);

    /** 만료로 판명된 토큰 정리 — FcmSender 가 돌려준 목록을 그대로 넘긴다. */
    long deleteByFcmTokenIn(List<String> fcmTokens);

    /**
     * 특정 어항 구성원 전원의 토큰. 한 사람이 기기를 여러 대 쓸 수 있어 사용자 수보다 많을 수 있다.
     *
     * <p>tank_member 엔티티가 없어(어항 도메인은 이 브랜치 소유가 아니다) 네이티브 SQL 로 조인한다.
     * 엔티티를 새로 만들면 다른 브랜치와 충돌하고, 여기서 필요한 건 컬럼 하나뿐이다.
     */
    @Query(value = """
            SELECT pt.fcm_token
              FROM push_token pt
              JOIN tank_member tm ON tm.user_id = pt.user_id
             WHERE tm.tank_id = :tankId
            """, nativeQuery = true)
    List<String> findFcmTokensByTankId(@Param("tankId") Long tankId);
}
