package com.smartfishtank.alert.service;

import com.smartfishtank.alert.domain.Alert;
import com.smartfishtank.alert.repository.AlertDeliveryRepository;
import com.smartfishtank.alert.repository.AlertRepository;
import com.smartfishtank.notification.entity.PushType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사건 하나를 기록하고 받을 사람들에게 배달한다. <b>{@code alert} 행을 만드는 유일한 자리다.</b>
 *
 * <h2>🔴 왜 저장과 배달이 한 메서드인가</h2>
 *
 * {@code alert} 행을 만드는 곳이 둘이기 때문이다.
 *
 * <pre>
 * AlertPipeline        수질 전이 알림
 * DeviceOfflineAlerts  기기 연결 끊김·복구
 * </pre>
 *
 * 두 곳에 저장+배달을 각각 적으면 한쪽에서 배달을 빠뜨릴 수 있고, 그러면
 * <b>그 종류의 알림만 아무에게도 안 보이는데 예외도 로그도 남지 않는다.</b>
 * 화면에서 "기기 알림이 안 온다" 로만 드러나고, 그때는 이미 발송 로그가 정상으로 보인다.
 * 그래서 호출자는 {@link #record} 만 부른다.
 *
 * <h2>🔴 트랜잭션이 여기 있는 이유 — 그리고 호출자에는 없는 이유</h2>
 *
 * 배달 삽입이 별도 트랜잭션이면 <b>alert 만 커밋되고 배달이 실패</b>할 수 있다.
 * 그 알림은 영영 아무에게도 안 보이는데 화면에도 로그에도 드러나지 않는다.
 * 그래서 저장과 배달이 함께 커밋돼야 한다.
 *
 * <p>그렇다고 {@code AlertPipeline}·{@code DeviceOfflineAlerts} 에 {@code @Transactional} 을
 * 붙이면 안 된다. 두 클래스가 각자 이유를 자기 javadoc 에 적어 두었다 —
 * 앞은 Paho 콜백 스레드({@code UnexpectedRollbackException} 이 콜백 밖으로 나가 MQTT 가 끊긴다),
 * 뒤는 {@code save()} 커밋이 발송 <b>뒤로</b> 밀려 푸시를 탭했을 때 상세가 404 가 되는 문제다.
 *
 * <p>경계를 <b>이 빈 안쪽</b>에 두면 둘 다 피한다. 트랜잭션이 이 메서드에서 열리고 닫히므로
 * 호출자는 예전처럼 "{@code save()} 가 자기 트랜잭션으로 도는" 상태 그대로이고, 범위만
 * 배달까지 한 칸 넓어진다. 여기서 예외를 삼키지 않는 것도 그래서 중요하다 —
 * 안에서 잡고 밖에서 커밋하는 조합이 {@code TelemetryService} 가 기록한 그 사고다.
 *
 * <h2>부작용의 순서는 호출자가 지킨다</h2>
 *
 * <pre>
 * ① 기록 + 배달   여기
 * ② 상태(Redis)   호출자
 * ③ 발송          호출자. <b>이 메서드가 끝난 뒤</b>여야 배달 행이 커밋돼 있다
 * </pre>
 *
 * 전이 알림의 푸시 대상은 {@code PushTokenRepository.findFcmTokensByAlertId} 로 뽑는데,
 * 그 조회가 이 트랜잭션 밖이라 <b>커밋 전에 부르면 0명</b>이 된다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlertRecorder {

    private final AlertRepository alertRepository;
    private final AlertDeliveryRepository deliveryRepository;

    /**
     * 알림을 저장하고 받을 사람들에게 배달한다.
     *
     * <h2>분기가 여기 한 곳인 이유</h2>
     *
     * 설정으로 끌 수 없는 종류({@code SENSOR_FAULT}·{@code DEVICE_OFFLINE})를 설정 조인에
     * 넣으면 {@code CASE} 가 {@code NULL} 로 떨어져 <b>아무에게도 배달되지 않는다.</b>
     * 조건을 호출자 둘에 복사하면 그 함정을 두 번 밟을 수 있어 여기서 한 번만 판단한다.
     * {@code AlertNotifier.findTargetTokens} 가 발송 쪽에서 같은 조건을 같은 방식으로 쓴다 —
     * <b>{@code PushType} enum 이 답을 들고 있어서</b> 예외 목록을 어디에도 적지 않는다.
     *
     * <h2>배달 0명을 로그로 남긴다</h2>
     *
     * 구성원 전원이 설정을 꺼 두면 {@code alert} 행은 생기는데 아무에게도 배달되지 않는다.
     * 정상 동작이지만 "알림이 안 온다" 신고 때 원인을 찾을 수 있어야 한다.
     * 지금 이 한 줄이 그 답이다.
     *
     * @param pushType {@code null} 이면 정할 수 없었다는 뜻이다(호출자 버그).
     *                 그때는 <b>전원에게 배달한다</b> — fail-open 이 알림을 삼키는 것보다 낫다
     * @return 저장된 행. {@code alertId} 가 채워져 있다
     */
    @Transactional
    public Alert record(Alert alert, PushType pushType) {
        Alert saved = alertRepository.save(alert);

        boolean configurable = pushType != null && pushType.userConfigurable();
        int delivered = configurable
                ? deliveryRepository.fanOut(saved.getAlertId(), saved.getTankId(), pushType)
                : deliveryRepository.fanOutToAllMembers(saved.getAlertId(), saved.getTankId());

        log.info("[alert] 배달 alertId={} pushType={} 설정적용={} 대상={}명",
                saved.getAlertId(), pushType, configurable, delivered);

        return saved;
    }
}
