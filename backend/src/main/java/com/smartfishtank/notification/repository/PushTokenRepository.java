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

    /**
     * 어항 구성원 중 <b>이 종류의 알림을 켜 둔 사람</b>의 토큰만. {@code -190} 의 본체다.
     *
     * <h4>토글은 표시 필터가 아니라 발송 필터다</h4>
     *
     * FE 가 받아서 숨기는 방식은 의미가 없다 — 그때는 이미 푸시 배너가 뜬 뒤다.
     * 그래서 거르는 자리가 <b>발송 직전인 여기</b>여야 한다.
     *
     * <h4>🔴 {@code s.user_id IS NULL} 가드를 빼지 마라</h4>
     *
     * {@code LEFT JOIN} 이라 설정 행이 없는 사용자는 {@code s.*} 가 전부 {@code NULL} 이 되고,
     * {@code NULL = TRUE} 는 참이 아니다. 가드를 빼면 <b>정확히 반대로</b> 동작한다 —
     * 행이 없는 사용자 전원이 알림을 잃는다. 온보딩 전에 가입한 사용자가 여기 해당한다.
     *
     * <p>그리고 이건 <b>성공 로그가 정상으로 보인다.</b> 발송 건수만 줄어들 뿐 예외도 경고도
     * 나지 않아서, 증상이 "왜인지 알림이 안 온다" 하나뿐이라 찾기가 매우 어렵다.
     *
     * <p>없으면 보내는 쪽(fail-open)을 고른 이유는 알림을 <b>못 받는 쪽이 더 나쁘기</b> 때문이다.
     * 조회 API 도 같은 원칙으로 행이 없으면 전부 {@code true} 를 내려준다 —
     * 화면에 보이는 값과 실제 발송 동작이 어긋나지 않게 한다.
     *
     * <h4>컬럼을 문자열로 조립하지 않는다</h4>
     *
     * {@link com.smartfishtank.notification.entity.PushType} 이름을 파라미터로 받아
     * {@code CASE} 로 고른다. 허용 목록이 SQL 자체에 박혀서 주입 여지가 없다.
     *
     * <h4>🔴 절은 {@link NotificationSettingSql} 한 벌이다</h4>
     *
     * {@code CASE} 를 여기 직접 적지 않는다. 알림함 배달({@code AlertDeliveryRepository.fanOut})이
     * 같은 판단을 하는데 두 벌이 되면 한쪽만 고치는 순간 <b>"푸시는 갔는데 목록에는 없는"</b>
     * 알림이 조용히 생긴다(S15P11E205-253).
     *
     * <p><b>조인 한 번으로 끝낸다.</b> 토큰을 가져온 뒤 사용자마다 설정을 조회하면 N+1 인데,
     * 여기는 5초 주기로 판정이 도는 경로다. {@code push_token(idx_token_user)} ·
     * {@code tank_member(idx_member_user)} 가 이미 있고 {@code user_notification_setting} 은
     * PK 가 {@code user_id} 라 이 조인은 PK 룩업이다. 추가 인덱스가 필요 없다.
     *
     * @param pushType {@code PushType.name()}. <b>{@code userConfigurable() == true} 인 값만
     *                 넘긴다</b> — {@code SENSOR_FAULT}·{@code DEVICE_OFFLINE} 을 넘기면
     *                 {@code CASE} 가 {@code NULL} 로 떨어져 아무에게도 안 가고, 그건 이 둘을
     *                 항상 보내기로 한 결정과 정반대다. 호출자({@code AlertNotifier})가 분기한다
     */
    @Query(value = """
            SELECT pt.fcm_token
              FROM push_token pt
              JOIN tank_member tm ON tm.user_id = pt.user_id
              LEFT JOIN user_notification_setting s ON s.user_id = pt.user_id
             WHERE tm.tank_id = :tankId
               AND \s""" + NotificationSettingSql.ENABLED_FOR_PUSH_TYPE, nativeQuery = true)
    List<String> findFcmTokensByTankIdAndPushType(@Param("tankId") Long tankId,
                                                  @Param("pushType") String pushType);

    /**
     * <b>이 알림을 실제로 배달받은 사람</b>의 토큰. {@code -253} 이 추가했다.
     *
     * <h4>🔴 왜 설정을 여기서 다시 보지 않는가</h4>
     *
     * 배달 시점에 이미 봤기 때문이다({@code AlertDeliveryRepository.fanOut}).
     * <b>배달된 사람 = 푸시 받는 사람</b>이라 정의상 어긋날 수 없다.
     *
     * <p>설정 판단이 두 곳(배달 + 발송)이 되면 {@code CASE} 매핑이 두 벌이 되고,
     * 그 사이가 벌어지는 순간 <b>"푸시는 갔는데 목록에는 없는"</b> 알림이 생긴다.
     * 그건 예외도 로그도 없이 사용자 신고로만 드러난다.
     *
     * <p>{@code tank_member} 조인도 필요 없다 — 배달 행이 있다는 것 자체가
     * 그 시점에 구성원이었다는 뜻이다. <b>가입 전 알림이 새 구성원에게 가지 않는 것</b>도
     * 이 쿼리에서 저절로 따라온다.
     *
     * <h4>이 경로를 쓸 수 없는 알림</h4>
     *
     * <pre>
     * 지속 알림   alert 행이 없다(AlertPipeline.continuedAlert). 배달 행도 없다
     * 급여 알림   alert 행을 만들지 않는다(FeederInboundService)
     * </pre>
     *
     * 그 둘은 {@link #findFcmTokensByTankIdAndPushType} 를 계속 쓴다. 완전히 하나로는
     * 모이지 않지만, 어긋날 수 있는 면적이 <b>행을 만들지 않는 알림</b>으로만 줄어든다.
     *
     * <p>인덱스는 {@code alert_delivery(idx_delivery_alert)} 를 탄다 — PK 가
     * {@code (user_id, alert_id)} 라 {@code alert_id} 단독 조건은 프리픽스가 아니어서,
     * 그 보조 인덱스가 없으면 풀스캔이 된다(V20260806_253 에 같은 근거를 적어 두었다).
     *
     * @param alertId 방금 만든 {@code alert} 행의 id. 배달이 <b>커밋된 뒤</b>에 부른다
     */
    @Query(value = """
            SELECT pt.fcm_token
              FROM alert_delivery d
              JOIN push_token pt ON pt.user_id = d.user_id
             WHERE d.alert_id = :alertId
            """, nativeQuery = true)
    List<String> findFcmTokensByAlertId(@Param("alertId") Long alertId);
}
