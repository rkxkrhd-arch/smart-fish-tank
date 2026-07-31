package com.smartfishtank.notification.service;

import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.infra.FcmSender;
import com.smartfishtank.notification.repository.PushTokenRepository;
import com.smartfishtank.notification.service.PushTokenService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AlertNotifier 단위 테스트. Alert 도메인(Epic -19)이 없어도 검증 가능하도록
 * 원시 값만 받는 설계라, 여기서 발송 흐름 전체를 확인할 수 있다.
 */
class AlertNotifierTest {

    private static final Long TANK_ID = 7L;
    private static final Long ALERT_ID = 42L;

    private FcmSender sender;
    private PushTokenRepository tokenRepository;
    private PushTokenService tokenService;
    private NotificationDeduplicator deduplicator;
    private AlertNotifier notifier;

    @BeforeEach
    void setUp() {
        sender = mock(FcmSender.class);
        tokenRepository = mock(PushTokenRepository.class);
        tokenService = mock(PushTokenService.class);
        deduplicator = mock(NotificationDeduplicator.class);
        notifier = new AlertNotifier(sender, tokenRepository, tokenService, deduplicator);

        when(deduplicator.shouldSend(any(), any())).thenReturn(true);
    }

    @Test
    void 억제_중이면_발송하지_않는다() {
        when(deduplicator.shouldSend(TANK_ID, NotificationType.DEVICE_OFFLINE)).thenReturn(false);

        notifier.notifyTankMembers(TANK_ID, ALERT_ID, NotificationType.DEVICE_OFFLINE, "제목", "본문");

        // 플래핑 중이면 토큰 조회조차 하지 않는다.
        verify(tokenRepository, never()).findFcmTokensByTankId(any());
        verify(sender, never()).sendAll(anyList(), anyString(), anyString(), any());
    }

    @Test
    void 대상_토큰이_없으면_발송하지_않는다() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of());

        notifier.notifyTankMembers(TANK_ID, ALERT_ID, NotificationType.FEEDING_DONE, "제목", "본문");

        verify(sender, never()).sendAll(anyList(), anyString(), anyString(), any());
    }

    @Test
    void 구성원_전원에게_보내고_만료_토큰을_정리한다() {
        List<String> tokens = List.of("t1", "t2", "t3");
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(tokens);
        when(sender.sendAll(eq(tokens), anyString(), anyString(), any())).thenReturn(List.of("t2"));

        notifier.notifyTankMembers(TANK_ID, ALERT_ID, NotificationType.WATER_QUALITY_CRITICAL, "수질 위험", "암모니아");

        verify(sender).sendAll(eq(tokens), eq("수질 위험"), eq("암모니아"), any());
        // 발송 결과로 알아낸 만료 토큰이 정리로 이어져야 한다.
        verify(tokenService).removeDeadTokens(List.of("t2"));
    }

    @Test
    void payload_는_FE_계약대로_문자열로만_담는다() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of("t1"));
        when(sender.sendAll(anyList(), anyString(), anyString(), any())).thenReturn(List.of());

        notifier.notifyTankMembers(TANK_ID, ALERT_ID, NotificationType.FEEDING_FAILED, "급여 실패", "사료 걸림");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendAll(anyList(), anyString(), anyString(), captor.capture());

        assertThat(captor.getValue())
                .containsEntry("type", "FEEDING_FAILED")
                .containsEntry("tankId", "7")
                .containsEntry("alertId", "42");
    }

    @Test
    void alertId_가_없으면_payload_에서_생략한다() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of("t1"));
        when(sender.sendAll(anyList(), anyString(), anyString(), any())).thenReturn(List.of());

        notifier.notifyTankMembers(TANK_ID, null, NotificationType.DEVICE_OFFLINE, "제목", "본문");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendAll(anyList(), anyString(), anyString(), captor.capture());

        // null 을 그대로 넣으면 FCM 직렬화에서 걸린다.
        assertThat(captor.getValue()).doesNotContainKey("alertId");
    }

    @Test
    void 발송이_터져도_예외가_밖으로_나가지_않는다() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenThrow(new RuntimeException("DB 장애"));

        // 호출자는 경보를 저장하는 흐름이다. 알림 실패가 그 트랜잭션을 되돌리면 안 된다.
        assertThatCode(() -> notifier.notifyTankMembers(
                TANK_ID, ALERT_ID, NotificationType.WATER_QUALITY_WARNING, "제목", "본문"))
                .doesNotThrowAnyException();
    }
}
