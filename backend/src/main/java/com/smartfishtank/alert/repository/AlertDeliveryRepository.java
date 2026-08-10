package com.smartfishtank.alert.repository;

import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.repository.NotificationSettingSql;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@code alert} 행 하나를 받을 사람들에게 뿌린다(fan-out). {@code -253} 의 쓰기 절반.
 *
 * <h2>왜 {@code NamedParameterJdbcTemplate} 인가</h2>
 *
 * 설정 판정 절({@link NotificationSettingSql#ENABLED_FOR_PUSH_TYPE})을
 * {@code PushTokenRepository} 와 <b>글자 그대로</b> 공유하기 위해서다. 그쪽은 JPA 네이티브
 * 쿼리라 파라미터가 이름({@code :pushType})이고, 위치({@code ?}) 기반인
 * {@link org.springframework.jdbc.core.JdbcTemplate} 으로는 같은 문자열을 쓸 수 없다.
 * <b>절을 한 벌로 두려고 도구를 맞춘 것</b>이지 그 반대가 아니다.
 *
 * <p>엔티티를 만들지 않는 이유는 {@code AlertQueryRepository} 와 같다 —
 * 복합 PK 에 {@code tank_member}·{@code user_notification_setting} 도 엔티티가 없어
 * 어차피 전부 네이티브가 된다.
 *
 * <h2>🔴 호출자는 {@code AlertRecorder} 하나여야 한다</h2>
 *
 * {@code alert} 행을 만드는 곳이 둘이라({@code AlertPipeline}·{@code DeviceOfflineAlerts})
 * 여기를 직접 부르게 하면 한쪽에서 빠뜨릴 수 있다. 그러면 <b>그 종류의 알림만
 * 아무에게도 안 보이는데 예외도 로그도 남지 않는다.</b> 저장과 배달은 한 메서드로 묶여 있다.
 */
@Repository
@RequiredArgsConstructor
public class AlertDeliveryRepository {

    private final NamedParameterJdbcTemplate jdbc;

    /**
     * <b>이 종류의 알림을 켜 둔</b> 구성원에게만 배달한다.
     *
     * <p>{@code INSERT IGNORE} 를 쓰지 않는다. {@code alertId} 는 방금 만든 행의 id 라
     * PK {@code (user_id, alert_id)} 가 중복될 수 없고, {@code IGNORE} 는 FK 위반까지
     * 경고로 낮춰 <b>구성원이 사라진 상태를 조용히 삼킨다.</b> 남길 실패는 그대로 남긴다.
     *
     * <p>{@code read_at}·{@code hidden_at} 은 컬럼 목록에서 뺀다 — 기본값이 {@code NULL}
     * 이고 그것이 "안 읽음 · 안 숨김" 이다.
     *
     * @param pushType <b>{@code userConfigurable() == true} 인 값만 받는다.</b>
     *                 {@code SENSOR_FAULT}·{@code DEVICE_OFFLINE} 을 넘기면 {@code CASE} 가
     *                 {@code NULL} 로 떨어져 <b>아무에게도 배달되지 않는다</b> —
     *                 항상 보내기로 한 결정과 정반대라 던져서 크게 실패시킨다
     * @return 실제로 배달한 사람 수. 전원이 이 종류를 껐으면 0 이다(정상 경로)
     */
    public int fanOut(long alertId, long tankId, PushType pushType) {
        if (pushType == null || !pushType.userConfigurable()) {
            // 조용히 0명 배달로 끝나면 "알림이 안 온다" 신고 때 원인을 찾을 수 없다.
            throw new IllegalArgumentException(
                    "설정으로 끌 수 없는 종류는 fanOutToAllMembers 를 써야 한다: " + pushType);
        }

        String sql = """
                INSERT INTO alert_delivery (user_id, alert_id)
                SELECT tm.user_id, :alertId
                  FROM tank_member tm
                  LEFT JOIN user_notification_setting s ON s.user_id = tm.user_id
                 WHERE tm.tank_id = :tankId
                   AND \s""" + NotificationSettingSql.ENABLED_FOR_PUSH_TYPE;

        return jdbc.update(sql, Map.of(
                "alertId", alertId,
                "tankId", tankId,
                "pushType", pushType.name()));
    }

    /**
     * 구성원 <b>전원</b>에게 배달한다. 설정을 보지 않는다.
     *
     * <p>{@code SENSOR_FAULT}·{@code DEVICE_OFFLINE} 용이다. 근거는
     * {@link PushType#userConfigurable()} 에 있다 — 요약하면 "수온 알림 끄기" 는
     * <i>수온이 높다고 알리지 마라</i> 이지 <i>온도계가 죽어도 알리지 마라</i> 가 아니다.
     *
     * <p>{@code PushType} 을 정할 수 없는 경우(호출자 버그)도 여기로 온다.
     * <b>fail-open</b> 이다 — 이미 잘못된 상태에서 알림까지 삼키면 증상이
     * "아무 일도 안 일어남" 하나로 줄어 원인 추적이 더 어려워진다.
     * {@code AlertNotifier.findTargetTokens} 가 같은 판단을 한다.
     *
     * @return 배달한 사람 수 = 그 어항의 구성원 수
     */
    public int fanOutToAllMembers(long alertId, long tankId) {
        return jdbc.update("""
                INSERT INTO alert_delivery (user_id, alert_id)
                SELECT tm.user_id, :alertId
                  FROM tank_member tm
                 WHERE tm.tank_id = :tankId
                """, Map.of("alertId", alertId, "tankId", tankId));
    }
}
