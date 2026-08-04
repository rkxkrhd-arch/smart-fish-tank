package com.smartfishtank.notification.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 사용자별 알림 켜기·끄기. 스키마는 Flyway({@code V20260802_190})가 소유하고 여기서는 매핑만 한다.
 *
 * <p><b>어항 단위가 아니라 사용자 단위다.</b> "알림이 시끄러워서 껐다" 는 개인 취향이지
 * 어항의 속성이 아니다. 그래서 {@code tank_setting} 을 건드리지 않는다.
 *
 * <h2>이 토글은 표시 필터가 아니라 발송 필터다</h2>
 *
 * FE 요청서가 두 번 강조한 지점이다. 사용자가 수온 알림을 껐으면 <b>발송 전에</b> 걸러야 한다.
 * FE 가 받아서 숨기는 방식은 의미가 없다 — 그때는 이미 푸시 배너가 뜬 뒤다.
 * 실제로 거르는 곳은 {@code PushTokenRepository.findFcmTokensByTankIdAndPushType} 이다.
 *
 * <h2>컬럼 7개 · 행 하나</h2>
 *
 * {@code (user_id, push_type, enabled)} 형태의 key-value 방식을 쓰지 않았다.
 *
 * <pre>
 * API 계약이 고정된 불리언 7개다        한 행 ↔ 한 DTO 로 1:1 대응. 접고 펴는 로직이 없다
 * PUT 이 단일 UPSERT 로 끝난다           7행이면 부분 실패 여지가 생긴다
 * 제품이 정한 목록이지 사용자 데이터가 아니다   확장성을 미리 살 이유가 없다
 * </pre>
 *
 * <p>{@code user_id} 를 {@code @ManyToOne User} 가 아니라 raw FK 컬럼으로 둔 이유는
 * {@link PushToken} 과 같다 — User 엔티티는 {@code S15P11E205-184} 의 범위이고
 * 이 브랜치가 만들 것이 아니다.
 */
@Entity
@Table(name = "user_notification_setting")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserNotificationSetting {

    /** 사용자당 한 행뿐이라 PK 가 곧 FK 다. 생성 전략이 없다 — 값을 받아서 쓴다. */
    @Id
    @Column(name = "user_id")
    private Long userId;

    /**
     * 저수위 자동 보충 알림.
     *
     * <p>이 한 칸이 센서 <b>두 개</b>를 덮는다 — {@code WATER_LEVEL}(어항 수위)과
     * {@code FRESHWATER_LEVEL}(보충통 잔량). {@link PushType#of} 가 이미 둘을
     * {@code WATER_LEVEL} 로 접고 있어서, 필터를 {@link PushType} 축에 걸면 저절로 따라온다.
     */
    @Column(name = "low_water_refill", nullable = false)
    private boolean lowWaterRefill;

    @Column(name = "temperature", nullable = false)
    private boolean temperature;

    @Column(name = "salinity", nullable = false)
    private boolean salinity;

    @Column(name = "ph", nullable = false)
    private boolean ph;

    @Column(name = "ammonia", nullable = false)
    private boolean ammonia;

    /** 급여 알림. {@code FEEDING_DONE}·{@code FEEDING_FAILED} 가 모두 이 한 칸을 따른다. */
    @Column(name = "feeding", nullable = false)
    private boolean feeding;

    /**
     * AI 이상 행동 알림.
     *
     * <p><b>지금 이 값으로 발송되는 알림이 없다.</b> 판정 주체가 AI vision({@code -194})인데
     * 활동량이 계속 0 이라 판정 자체가 성립하지 않는다. 자리를 만들어 두면 그쪽이
     * 살아나는 날 배선 없이 그대로 동작한다.
     */
    @Column(name = "behavior", nullable = false)
    private boolean behavior;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    private UserNotificationSetting(Long userId) {
        this.userId = userId;
    }

    /**
     * 전부 켜진 기본행. 온보딩이 사용자를 만들 때 같은 트랜잭션에서 부른다.
     *
     * <p>기본값을 {@code true} 로 두는 것은 <b>발송 필터의 fail-open 원칙과 같은 방향</b>이다 —
     * 알림을 못 받는 것보다 원치 않는 알림을 받는 편이 낫다.
     */
    public static UserNotificationSetting allEnabled(Long userId) {
        UserNotificationSetting setting = new UserNotificationSetting(userId);
        setting.lowWaterRefill = true;
        setting.temperature = true;
        setting.salinity = true;
        setting.ph = true;
        setting.ammonia = true;
        setting.feeding = true;
        setting.behavior = true;
        return setting;
    }

    /**
     * 전체 교체. PUT 의 의미 그대로다.
     *
     * <p>부분 갱신을 두지 않는 이유 — FE 가 6개만 보냈을 때 나머지 하나가 조용히
     * {@code false} 로 덮이는 사고를 막는다. 값이 하나라도 빠지면 요청 단계에서 400 이 나간다.
     */
    public void replace(boolean lowWaterRefill, boolean temperature, boolean salinity,
                        boolean ph, boolean ammonia, boolean feeding, boolean behavior) {
        this.lowWaterRefill = lowWaterRefill;
        this.temperature = temperature;
        this.salinity = salinity;
        this.ph = ph;
        this.ammonia = ammonia;
        this.feeding = feeding;
        this.behavior = behavior;
    }

    // created_at / updated_at 은 NOT NULL 인데 DB 기본값이 없다 → 애플리케이션이 채운다.
    // PushToken 과 같은 관용구다.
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
