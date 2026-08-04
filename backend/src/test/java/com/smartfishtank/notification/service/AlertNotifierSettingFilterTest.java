package com.smartfishtank.notification.service;

import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.PushType;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.infra.FcmSender;
import com.smartfishtank.notification.infra.SendResult;
import com.smartfishtank.notification.repository.PushTokenRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code -190} 발송 필터 분기 — 어느 조회 경로로 가는가.
 *
 * <p>{@link AlertNotifierTest} 는 분기 <b>뒤</b>의 흐름을 본다. 여기는 분기 자체만 본다.
 *
 * <h2>🔴 "예외가 안 났다" 로는 아무것도 증명되지 않는다</h2>
 *
 * {@code AlertNotifier} 는 대상이 없으면 debug 로그만 남기고 <b>정상 종료</b>한다.
 * 그래서 "발송되지 않았다" 를 확인할 때 반드시 {@link FcmSender} 호출 여부로 검증한다.
 */
class AlertNotifierSettingFilterTest {

    private static final Long TANK_ID = 7L;

    private FcmSender sender;
    private PushTokenRepository tokenRepository;
    private AlertNotifier notifier;

    @BeforeEach
    void setUp() {
        sender = mock(FcmSender.class);
        tokenRepository = mock(PushTokenRepository.class);
        PushTokenService tokenService = mock(PushTokenService.class);
        NotificationDeduplicator deduplicator = mock(NotificationDeduplicator.class);
        notifier = new AlertNotifier(sender, tokenRepository, tokenService, deduplicator);

        when(deduplicator.shouldSend(any(), any(), any())).thenReturn(true);
        when(sender.sendAll(anyList(), anyString(), anyString(), any()))
                .thenReturn(new SendResult(1, 0, List.of()));
    }

    // =================================================================
    // 끌 수 있는 종류 — 설정을 건 쿼리로 간다
    // =================================================================

    @Test
    @DisplayName("수온 알림은 설정을 건 쿼리로 대상을 고른다")
    void temperatureUsesSettingAwareQuery() {
        설정을_건_쿼리가(List.of("t1"));

        notifier.notifyTankMembers(수온이상());

        verify(tokenRepository).findFcmTokensByTankIdAndPushType(TANK_ID, "TEMPERATURE");
        // 어항 전원을 뽑는 옛 경로로 새면 토글이 통째로 무의미해진다.
        verify(tokenRepository, never()).findFcmTokensByTankId(any());
    }

    /**
     * 이 테스트가 이 티켓의 요점이다.
     *
     * <p>토글은 표시 필터가 아니라 <b>발송 필터</b>다. FE 가 받아서 숨기는 방식은 의미가 없다 —
     * 그때는 이미 푸시 배너가 뜬 뒤다. 그래서 {@code FcmSender} 가 아예 안 불려야 한다.
     */
    @Test
    @DisplayName("전원이 껐으면 FCM 을 아예 부르지 않는다")
    void nobodyEnabledMeansNoSendAtAll() {
        설정을_건_쿼리가(List.of());     // 걸러져서 대상이 0명

        notifier.notifyTankMembers(수온이상());

        verify(sender, never()).sendAll(anyList(), anyString(), anyString(), any());
    }

    /**
     * 보충통 잔량은 어항 수위로 접히므로 {@code lowWaterRefill} 토글 하나를 공유한다.
     *
     * <p>접기는 {@link PushType#of} 가 이미 하고 있어서 <b>공짜로 따라온다.</b>
     * 이 테스트는 그 접기가 필터 경로에서도 유효한지를 고정한다 — payload 만 접히고
     * 필터는 원본 센서로 가면 보충통 알림이 아무 토글도 안 따르게 된다.
     */
    @Test
    @DisplayName("보충통 잔량도 어항 수위 토글을 따른다")
    void freshwaterLevelFollowsWaterLevelToggle() {
        설정을_건_쿼리가(List.of("t1"));

        notifier.notifyTankMembers(센서경보(SensorType.FRESHWATER_LEVEL));

        verify(tokenRepository).findFcmTokensByTankIdAndPushType(TANK_ID, "WATER_LEVEL");
    }

    @Test
    @DisplayName("급여는 완료·실패가 같은 토글을 따른다")
    void feedingDoneAndFailedShareOneToggle() {
        설정을_건_쿼리가(List.of("t1"));

        notifier.notifyTankMembers(급여(NotificationType.FEEDING_DONE));
        notifier.notifyTankMembers(급여(NotificationType.FEEDING_FAILED));

        verify(tokenRepository, org.mockito.Mockito.times(2))
                .findFcmTokensByTankIdAndPushType(TANK_ID, "FEEDING");
    }

    // =================================================================
    // 끌 수 없는 종류 — 설정과 무관하게 항상 보낸다
    // =================================================================

    /**
     * 기기 문제는 사용자가 끌 수 없다.
     *
     * <p>근거는 {@link PushType#userConfigurable()} 에 적었다. 요약하면 —
     * "수온 알림 끄기" 는 <i>온도계가 죽어도 알리지 마라</i> 가 아니고,
     * 안 보내는 쪽의 실패가 훨씬 무겁다(사용자가 침묵을 정상으로 읽는다).
     */
    @Test
    @DisplayName("기기 연결 끊김은 설정을 보지 않고 어항 전원에게 간다")
    void deviceOfflineIgnoresSettings() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of("t1"));

        notifier.notifyTankMembers(기기오프라인());

        verify(tokenRepository).findFcmTokensByTankId(TANK_ID);
        verify(tokenRepository, never()).findFcmTokensByTankIdAndPushType(any(), anyString());
        verify(sender).sendAll(anyList(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("센서 고장도 설정을 보지 않는다")
    void sensorFaultIgnoresSettings() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of("t1"));

        notifier.notifyTankMembers(AlertNotification.builder()
                .tankId(TANK_ID)
                .type(NotificationType.SENSOR_FAULT)
                .severity(Severity.WARNING)
                .title("센서 고장").body("값이 오지 않습니다")
                .build());

        verify(tokenRepository, never()).findFcmTokensByTankIdAndPushType(any(), anyString());
        verify(sender).sendAll(anyList(), anyString(), anyString(), any());
    }

    /**
     * 센서를 알 수 없는 센서 경보는 호출자 버그다. 그래도 <b>막지 않는다</b>(fail-open).
     *
     * <p>이미 잘못된 상태인데 알림까지 삼키면 증상이 "아무 일도 안 일어남" 하나로 줄어
     * 원인 추적이 더 어려워진다. 보내고 로그를 남기는 편이 낫다.
     */
    @Test
    @DisplayName("PushType 을 정할 수 없어도 삼키지 않고 보낸다")
    void unknownPushTypeStillSends() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of("t1"));

        notifier.notifyTankMembers(AlertNotification.builder()
                .tankId(TANK_ID)
                .type(NotificationType.SENSOR_ABNORMAL)   // sensorType 이 없다 = PushType.of → null
                .severity(Severity.WARNING)
                .title("제목").body("본문")
                .build());

        verify(sender).sendAll(anyList(), anyString(), anyString(), any());
    }

    // =================================================================
    // enum 이 분기의 유일한 근거다
    // =================================================================

    /**
     * 끌 수 없는 종류가 정확히 둘인지 고정한다.
     *
     * <p>여기를 늘리려면 {@code user_notification_setting} 컬럼과 FE 계약이 함께 움직여야 한다.
     * 컬럼 없이 {@code userConfigurable = true} 만 켜면 SQL 의 {@code CASE} 가
     * {@code NULL} 로 떨어져 <b>그 종류의 알림이 아무에게도 안 간다.</b>
     */
    @ParameterizedTest
    @EnumSource(PushType.class)
    @DisplayName("기기 문제 둘만 사용자가 끌 수 없다")
    void onlyDeviceProblemsAreNotConfigurable(PushType pushType) {
        boolean deviceProblem =
                pushType == PushType.SENSOR_FAULT || pushType == PushType.DEVICE_OFFLINE;

        assertThat(pushType.userConfigurable()).isEqualTo(!deviceProblem);
    }

    // ---------- 픽스처 ----------

    // =================================================================
    // 배달 행에서 대상을 뽑는 경로 (S15P11E205-253 · 결정 ③)
    // =================================================================

    @Test
    @DisplayName("🔴 배달된 알림은 설정 쿼리를 아예 보지 않는다 — 판단이 두 곳이면 어긋난다")
    void deliveredUsesDeliveryQueryOnly() {
        when(tokenRepository.findFcmTokensByAlertId(42L)).thenReturn(List.of("t1"));

        notifier.notifyDelivered(배달된_수온이상(42L), false);

        verify(tokenRepository).findFcmTokensByAlertId(42L);
        // 배달할 때 이미 설정을 봤다. 여기서 또 보면 CASE 매핑이 두 벌이 되고,
        // 그 사이가 벌어지는 순간 "푸시는 갔는데 목록에는 없는" 알림이 조용히 생긴다.
        verify(tokenRepository, never()).findFcmTokensByTankIdAndPushType(any(), anyString());
        verify(tokenRepository, never()).findFcmTokensByTankId(any());
        verify(sender).sendAll(eq(List.of("t1")), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("배달받은 사람이 없으면 FCM 을 아예 부르지 않는다")
    void noDeliveryMeansNoPush() {
        when(tokenRepository.findFcmTokensByAlertId(42L)).thenReturn(List.of());

        notifier.notifyDelivered(배달된_수온이상(42L), false);

        verify(sender, never()).sendAll(anyList(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("🔴 alertId 가 없으면 삼키지 않고 기존 경로로 보낸다 — fail-open")
    void missingAlertIdFallsBackToTankMembers() {
        설정을_건_쿼리가(List.of("t1"));

        // 호출자 버그다. 여기서 삼키면 증상이 "아무 일도 안 일어남" 하나로 줄어
        // 발송 로그만 보고는 원인을 찾을 수 없다.
        notifier.notifyDelivered(수온이상(), false);

        verify(tokenRepository, never()).findFcmTokensByAlertId(any());
        verify(sender).sendAll(eq(List.of("t1")), anyString(), anyString(), any());
    }

    // ---------------------------------------------------------------- 도우미

    private static AlertNotification 배달된_수온이상(long alertId) {
        return AlertNotification.builder()
                .tankId(TANK_ID)
                .alertId(alertId)
                .type(NotificationType.SENSOR_ABNORMAL)
                .severity(Severity.WARNING)
                .sensorType(SensorType.TEMPERATURE)
                .title("제목").body("본문")
                .build();
    }

    private void 설정을_건_쿼리가(List<String> tokens) {
        when(tokenRepository.findFcmTokensByTankIdAndPushType(eq(TANK_ID), anyString()))
                .thenReturn(tokens);
    }

    private static AlertNotification 수온이상() {
        return 센서경보(SensorType.TEMPERATURE);
    }

    private static AlertNotification 센서경보(SensorType sensorType) {
        return AlertNotification.builder()
                .tankId(TANK_ID)
                .type(NotificationType.SENSOR_ABNORMAL)
                .severity(Severity.WARNING)
                .sensorType(sensorType)
                .title("제목").body("본문")
                .build();
    }

    private static AlertNotification 급여(NotificationType type) {
        return AlertNotification.builder()
                .tankId(TANK_ID).type(type).severity(Severity.INFO)
                .title("제목").body("본문").build();
    }

    private static AlertNotification 기기오프라인() {
        return AlertNotification.builder()
                .tankId(TANK_ID)
                .type(NotificationType.DEVICE_OFFLINE)
                .severity(Severity.WARNING)
                .title("기기 연결이 끊겼습니다").body("전원과 네트워크를 확인해 주세요")
                .build();
    }
}
