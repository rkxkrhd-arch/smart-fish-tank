package com.smartfishtank.notification.service;

import com.smartfishtank.notification.dto.AlertNotification;
import com.smartfishtank.notification.entity.NotificationType;
import com.smartfishtank.notification.entity.SensorType;
import com.smartfishtank.notification.entity.Severity;
import com.smartfishtank.notification.infra.FcmSender;
import com.smartfishtank.notification.infra.SendResult;
import com.smartfishtank.notification.repository.PushTokenRepository;
import java.time.Instant;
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
    private static final Instant MEASURED_AT = Instant.parse("2026-07-30T01:47:50Z");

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

        when(deduplicator.shouldSend(any(), any(), any())).thenReturn(true);
    }

    // ---------- 억제 연동 ----------

    @Test
    void 억제_중이면_발송하지_않는다() {
        when(deduplicator.shouldSend(TANK_ID, NotificationType.DEVICE_OFFLINE, null)).thenReturn(false);

        notifier.notifyTankMembers(기기오프라인());

        // 플래핑 중이면 토큰 조회조차 하지 않는다 — 5초 주기 센서의 부하가 여기 실린다.
        verify(tokenRepository, never()).findFcmTokensByTankId(any());
        verify(sender, never()).sendAll(anyList(), anyString(), anyString(), any());
    }

    @Test
    void 억제_키에_센서가_함께_들어간다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(수온이상());

        // 수온과 pH 가 동시에 이상일 때 하나가 다른 하나를 막지 않으려면
        // 센서가 키에 들어가야 한다.
        verify(deduplicator).shouldSend(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.TEMPERATURE);
    }

    @Test
    void 도달했으면_억제_창을_확정한다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(수온이상());

        verify(deduplicator).markDelivered(TANK_ID, NotificationType.SENSOR_ABNORMAL, SensorType.TEMPERATURE);
    }

    @Test
    void 전부_실패하면_억제_창을_확정하지_않는다() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of("t1"));
        when(sender.sendAll(anyList(), anyString(), anyString(), any()))
                .thenReturn(new SendResult(0, 1, List.of()));

        notifier.notifyTankMembers(수온이상());

        // 상태 전이 알림은 1회뿐이라 이게 유일한 기회다. 여기서 창을 걸면
        // 발송 실패한 경보가 창이 끝날 때까지 영구히 사라진다.
        verify(deduplicator, never()).markDelivered(any(), any(), any());
    }

    @Test
    void 발송을_건너뛴_경우도_억제하지_않는다() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of("t1"));
        // fcm.enabled=false 인 개발 환경 — 시도조차 하지 않았다.
        when(sender.sendAll(anyList(), anyString(), anyString(), any()))
                .thenReturn(SendResult.skipped());

        notifier.notifyTankMembers(수온이상());

        verify(deduplicator, never()).markDelivered(any(), any(), any());
    }

    // ---------- 발송 흐름 ----------

    @Test
    void 대상_토큰이_없으면_발송하지_않는다() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of());

        notifier.notifyTankMembers(기기오프라인());

        verify(sender, never()).sendAll(anyList(), anyString(), anyString(), any());
    }

    @Test
    void 구성원_전원에게_보내고_만료_토큰을_정리한다() {
        List<String> tokens = List.of("t1", "t2", "t3");
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(tokens);
        when(sender.sendAll(eq(tokens), anyString(), anyString(), any()))
                .thenReturn(new SendResult(2, 1, List.of("t2")));

        notifier.notifyTankMembers(수온이상());

        verify(sender).sendAll(eq(tokens), eq("수온이 높습니다"), eq("29.3℃ · 권장 24.0~27.0℃"), any());
        // 발송 결과로 알아낸 만료 토큰이 정리로 이어져야 한다.
        verify(tokenService).removeDeadTokens(List.of("t2"));
    }

    @Test
    void 발송이_터져도_예외가_밖으로_나가지_않는다() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenThrow(new RuntimeException("DB 장애"));

        // 호출자는 경보를 저장하는 흐름이다. 알림 실패가 그 트랜잭션을 되돌리면 안 된다.
        assertThatCode(() -> notifier.notifyTankMembers(수온이상())).doesNotThrowAnyException();
    }

    // ---------- payload 계약 ----------

    @Test
    void 공통_필드는_notifier_가_보장한다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(수온이상());

        assertThat(발송된_payload())
                .containsEntry("type", "SENSOR_ABNORMAL")
                .containsEntry("tankId", "7")
                .containsEntry("alertId", "42")
                .containsEntry("severity", "WARNING")
                .containsEntry("sensorType", "TEMPERATURE")
                .containsEntry("measuredAt", "2026-07-30T01:47:50Z");
    }

    @Test
    void 센서별_선택_필드가_함께_실린다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(수온이상());

        // 판단 근거다. 값만 주면 사용자는 29.3℃가 왜 문제인지 알 수 없다.
        assertThat(발송된_payload())
                .containsEntry("value", "29.3")
                .containsEntry("unit", "C")
                .containsEntry("direction", "ABOVE")
                .containsEntry("thresholdMin", "24.0")
                .containsEntry("thresholdMax", "27.0");
    }

    @Test
    void extra_는_공통_필드를_덮어쓰지_못한다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(AlertNotification.builder()
                .tankId(TANK_ID)
                .type(NotificationType.SENSOR_ABNORMAL)
                .severity(Severity.WARNING)
                .title("제목").body("본문")
                // 호출자가 실수로(또는 악의로) 계약 필드를 넣어도 FE 분기가 흔들리면 안 된다.
                .extra(Map.of("type", "FEEDING_DONE", "tankId", "999"))
                .build());

        assertThat(발송된_payload())
                .containsEntry("type", "SENSOR_ABNORMAL")
                .containsEntry("tankId", "7");
    }

    @Test
    void 없는_필드는_키_자체를_생략한다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(기기오프라인());

        // FCM data 는 null 값을 직렬화하지 못한다. 키를 남기면 발송이 통째로 실패한다.
        assertThat(발송된_payload())
                .doesNotContainKey("alertId")
                .doesNotContainKey("sensorType")
                .doesNotContainKey("measuredAt")
                .containsEntry("type", "DEVICE_OFFLINE");
    }

    @Test
    void payload_값은_전부_문자열이다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(수온이상());

        assertThat(발송된_payload().values()).allSatisfy(v -> assertThat(v).isInstanceOf(String.class));
    }

    // ---------- 픽스처 ----------

    private void 기기가_있고_발송이_성공한다() {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(List.of("t1"));
        when(sender.sendAll(anyList(), anyString(), anyString(), any()))
                .thenReturn(new SendResult(1, 0, List.of()));
    }

    private Map<String, String> 발송된_payload() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendAll(anyList(), anyString(), anyString(), captor.capture());
        return captor.getValue();
    }

    private static AlertNotification 수온이상() {
        return AlertNotification.builder()
                .tankId(TANK_ID)
                .alertId(ALERT_ID)
                .type(NotificationType.SENSOR_ABNORMAL)
                .severity(Severity.WARNING)
                .sensorType(SensorType.TEMPERATURE)
                .measuredAt(MEASURED_AT)
                .title("수온이 높습니다")
                .body("29.3℃ · 권장 24.0~27.0℃")
                .extra(Map.of(
                        "value", "29.3",
                        "unit", "C",
                        "direction", "ABOVE",
                        "thresholdMin", "24.0",
                        "thresholdMax", "27.0"))
                .build();
    }

    /** 센서와 무관한 알림 — sensorType · measuredAt · alertId 가 모두 없다. */
    private static AlertNotification 기기오프라인() {
        return AlertNotification.builder()
                .tankId(TANK_ID)
                .type(NotificationType.DEVICE_OFFLINE)
                .severity(Severity.WARNING)
                .title("기기 연결이 끊겼습니다")
                .body("전원과 네트워크를 확인해 주세요")
                .build();
    }
}
