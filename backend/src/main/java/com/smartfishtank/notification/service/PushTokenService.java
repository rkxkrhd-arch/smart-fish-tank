package com.smartfishtank.notification.service;

import com.smartfishtank.notification.entity.Platform;
import com.smartfishtank.notification.entity.PushToken;
import com.smartfishtank.notification.repository.PushTokenRepository;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 푸시 토큰 등록·해제.
 */
@Slf4j
@Service
public class PushTokenService {

    private final PushTokenRepository repository;

    public PushTokenService(PushTokenRepository repository) {
        this.repository = repository;
    }

    /**
     * 토큰 등록. 이미 있는 토큰이면 주인을 갱신한다(upsert).
     *
     * <p>{@code uq_fcm_token} 때문에 그냥 insert 하면 두 번째 등록이 제약 위반으로 실패한다.
     * 그런데 재등록은 예외 상황이 아니라 <b>정상</b>이다 — 앱을 다시 깔거나 로그인만 다시 해도
     * 같은 토큰이 또 올라온다.
     */
    @Transactional
    public void register(Long userId, String fcmToken, Platform platform) {
        repository.findByFcmToken(fcmToken).ifPresentOrElse(
                existing -> existing.reassign(userId, platform),
                () -> repository.save(PushToken.of(userId, fcmToken, platform))
        );
    }

    /**
     * 토큰 해제(로그아웃 등). 없는 토큰이어도 조용히 넘어간다 — 삭제는 멱등이어야 한다.
     */
    @Transactional
    public void unregister(Long userId, String fcmToken) {
        long deleted = repository.deleteByFcmTokenAndUserId(fcmToken, userId);
        if (deleted == 0) {
            log.debug("[FCM] 해제할 토큰이 없다 (userId={})", userId);
        }
    }

    /**
     * 만료로 판명된 토큰을 정리한다. {@link com.smartfishtank.notification.infra.FcmSender FcmSender} 가 돌려준 목록을 그대로 넘기면 된다.
     */
    @Transactional
    public void removeDeadTokens(List<String> fcmTokens) {
        if (fcmTokens.isEmpty()) {
            return;
        }
        long deleted = repository.deleteByFcmTokenIn(fcmTokens);
        log.info("[FCM] 만료 토큰 정리: {}건", deleted);
    }
}
