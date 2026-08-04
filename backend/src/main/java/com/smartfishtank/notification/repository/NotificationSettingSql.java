package com.smartfishtank.notification.repository;

/**
 * 사용자별 알림 설정을 SQL 로 판정하는 절. <b>두 곳이 글자 그대로 공유한다.</b>
 *
 * <pre>
 * PushTokenRepository.findFcmTokensByTankIdAndPushType   푸시 대상 (지속 알림)
 * AlertDeliveryRepository.fanOut                         알림함 배달 대상
 * </pre>
 *
 * <h2>🔴 왜 상수 하나여야 하는가</h2>
 *
 * 설정 판단이 두 곳에 각자 적히면 {@code CASE} 매핑이 두 벌이 되고, 한쪽만 고치는 순간
 * <b>"푸시는 갔는데 목록에는 없는"</b>(또는 그 반대) 알림이 생긴다. 예외도 로그도 나지 않고
 * 사용자가 "알림이 안 온다" 고 신고할 때까지 드러나지 않는다.
 * {@code AlertTypeResolver} 가 정방향·역방향을 같은 파일에 둔 것과 같은 이유다.
 *
 * <h2>별칭은 반드시 {@code s} 다</h2>
 *
 * 절이 {@code s.temperature} 처럼 별칭을 박아 쓴다. 이 상수를 붙이는 쿼리는
 * {@code user_notification_setting} 을 반드시 {@code s} 로 조인해야 한다
 * ({@code AlertTypeResolver.AlertTypeFilter} 가 {@code alert} 별칭을 {@code a} 로 못박은 것과 같다).
 *
 * <h2>파라미터가 이름({@code :pushType})인 이유</h2>
 *
 * JPA 네이티브 쿼리({@code @Query})는 이름 기반이고 {@link org.springframework.jdbc.core.JdbcTemplate}
 * 은 위치({@code ?}) 기반이라 같은 문자열을 나눠 쓸 수 없다. 그래서 배달 쪽이
 * {@code NamedParameterJdbcTemplate} 을 쓴다 — <b>절을 한 벌로 두려고 도구를 맞춘 것</b>이지
 * 그 반대가 아니다.
 *
 * <h2>🔴 fail-open 가드가 절 안에 들어 있다</h2>
 *
 * {@code s.user_id IS NULL} 을 밖으로 빼지 않는다. 빼면 한쪽 쿼리에서만 빠뜨릴 수 있고,
 * 그 순간 <b>정확히 반대로</b> 동작한다 — {@code LEFT JOIN} 이라 설정 행이 없는 사용자는
 * {@code s.*} 가 전부 {@code NULL} 이고 {@code NULL = TRUE} 는 참이 아니어서, 설정을 한 번도
 * 건드린 적 없는 사용자 전원이 알림을 잃는다.
 *
 * <p>실측(2026-08-04) — {@code user_notification_setting} 6행, 사용자 10명.
 * <b>4명이 fail-open 대상이다.</b>
 *
 * <h2>🔴 {@code userConfigurable() == false} 인 값을 넣지 마라</h2>
 *
 * {@code SENSOR_FAULT}·{@code DEVICE_OFFLINE} 은 {@code WHEN} 목록에 없어
 * {@code CASE} 가 {@code NULL} 로 떨어지고, 결과는 <b>아무에게도 안 감</b>이다.
 * 그 둘을 항상 보내기로 한 결정과 정반대다({@code PushType#userConfigurable()}).
 * 두 호출자 모두 그 분기를 자기 앞단에서 끝낸다.
 */
public final class NotificationSettingSql {

    /**
     * 이 사용자가 이 종류의 알림을 켜 두었는가.
     *
     * <p>{@code WHERE} 절 끝에 {@code AND} 로 이어 붙인다. 파라미터는 {@code :pushType} 하나이고
     * {@code PushType.name()} 을 넘긴다 — 컬럼 이름을 문자열로 조립하지 않으므로 주입 여지가 없다.
     *
     * <p>컬럼 이름은 {@code user_notification_setting}(V20260802_190)의 실제 컬럼이다.
     * {@code WATER_LEVEL} 이 {@code low_water_refill} 하나를 보는 것은 의도된 접기다 —
     * {@code PushType.WATER_LEVEL} 이 어항 수위와 보충통 잔량을 이미 한 값으로 접기 때문에
     * <b>센서 두 개가 토글 하나를 공유하는 것이 저절로 된다.</b>
     */
    public static final String ENABLED_FOR_PUSH_TYPE = """
            (s.user_id IS NULL
             OR CASE :pushType
                  WHEN 'WATER_LEVEL' THEN s.low_water_refill
                  WHEN 'TEMPERATURE' THEN s.temperature
                  WHEN 'SALINITY'    THEN s.salinity
                  WHEN 'PH'          THEN s.ph
                  WHEN 'AMMONIA'     THEN s.ammonia
                  WHEN 'FEEDING'     THEN s.feeding
                  WHEN 'BEHAVIOR'    THEN s.behavior
                END = TRUE)
            """;

    private NotificationSettingSql() {
    }
}
