package com.smartfishtank.notification.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 기기 푸시 토큰. 스키마는 Flyway({@code V1__init.sql})가 소유하고 여기서는 매핑만 한다.
 *
 * <p>{@code user_id} 를 {@code @ManyToOne User} 가 아니라 raw FK 컬럼으로 둔 이유:
 * User 엔티티가 아직 없고(로그인 도메인 미구현), 이 브랜치가 만들 것도 아니다.
 * 나중에 User 엔티티가 생기면 연관관계로 바꾸면 된다.
 */
@Entity
@Table(name = "push_token")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PushToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "token_id")
    private Long tokenId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** uq_fcm_token 으로 전역 유일하다 — 같은 토큰이 두 행에 존재할 수 없다. */
    @Column(name = "fcm_token", nullable = false, length = 255)
    private String fcmToken;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false)
    private Platform platform;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    private PushToken(Long userId, String fcmToken, Platform platform) {
        this.userId = userId;
        this.fcmToken = fcmToken;
        this.platform = platform;
    }

    public static PushToken of(Long userId, String fcmToken, Platform platform) {
        return new PushToken(userId, fcmToken, platform);
    }

    /**
     * 이미 등록된 토큰의 주인을 갱신한다.
     *
     * <p>같은 기기를 다른 계정으로 로그인하면 FCM 토큰은 그대로인데 사용자만 바뀐다.
     * 그때 user_id 를 안 바꾸면 <b>이전 사용자에게 알림이 계속 간다.</b>
     */
    public void reassign(Long userId, Platform platform) {
        this.userId = userId;
        this.platform = platform;
    }

    // created_at / updated_at 은 NOT NULL 인데 DB 기본값이 없다 → 애플리케이션이 채운다.
    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
