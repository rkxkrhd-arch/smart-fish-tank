package com.smartfishtank.notification.repository;

import com.smartfishtank.notification.entity.UserNotificationSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserNotificationSettingRepository
        extends JpaRepository<UserNotificationSetting, Long> {

    /**
     * 사용자가 존재하는가.
     *
     * <p><b>왜 이 리포지토리에 있나</b> — {@code user} 는 JPA 엔티티가 없다
     * (로그인 도메인 {@code S15P11E205-184} 의 범위이고 이 브랜치가 만들 것이 아니다).
     * 조회 API 가 없는 사용자에게 404 를 주려면 확인이 필요한데, 그 하나 때문에
     * 엔티티를 새로 만들면 {@code ddl-auto: validate} 아래에서 다른 브랜치와 충돌한다.
     * 컬럼 하나도 안 읽고 존재만 보므로 네이티브 SQL 이면 충분하다.
     * ({@code PushTokenRepository} 가 {@code tank_member} 를 같은 이유로 네이티브로 조인한다)
     *
     * <p>확인을 생략하면 없는 사용자에게 <b>전부 켜진 기본값이 200 으로 나간다</b> —
     * 앱이 지워진 계정을 살아 있다고 오해한다.
     *
     * <p>⚠️ <b>{@code boolean} 을 반환 타입으로 쓰지 마라.</b> MySQL 의 {@code EXISTS} 와
     * {@code COUNT} 는 둘 다 {@code BIGINT} 를 돌려줘서 매핑이
     * {@code ClassCastException: Long cannot be cast to Boolean} 으로 죽는다.
     * 네이티브 쿼리라 스프링이 타입을 바꿔주지 않는다 — 실제로 겪고 고쳤다.
     * 판정은 자바에서 한다.
     *
     * <p>{@code user_id} 가 PK 라 {@code COUNT} 여도 인덱스 룩업 한 번이다.
     */
    @Query(value = "SELECT COUNT(*) FROM `user` WHERE user_id = :userId", nativeQuery = true)
    long countUserById(@Param("userId") Long userId);
}
