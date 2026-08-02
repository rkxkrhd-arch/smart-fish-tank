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
    private static final Instant TRIGGERED_AT = Instant.parse("2026-07-30T01:47:50Z");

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
        토큰이(List.of("t1"));
        when(sender.sendAll(anyList(), anyString(), anyString(), any()))
                .thenReturn(new SendResult(0, 1, List.of()));

        notifier.notifyTankMembers(수온이상());

        // 상태 전이 알림은 1회뿐이라 이게 유일한 기회다. 여기서 창을 걸면
        // 발송 실패한 경보가 창이 끝날 때까지 영구히 사라진다.
        verify(deduplicator, never()).markDelivered(any(), any(), any());
    }

    @Test
    void 발송을_건너뛴_경우도_억제하지_않는다() {
        토큰이(List.of("t1"));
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
        토큰이(tokens);
        when(sender.sendAll(eq(tokens), anyString(), anyString(), any()))
                .thenReturn(new SendResult(2, 1, List.of("t2")));

        notifier.notifyTankMembers(수온이상());

        verify(sender).sendAll(eq(tokens), eq("수온이 높습니다"), eq("29.3℃ · 권장 24.0~27.0℃"), any());
        // 발송 결과로 알아낸 만료 토큰이 정리로 이어져야 한다.
        verify(tokenService).removeDeadTokens(List.of("t2"));
    }

    @Test
    void 발송이_터져도_예외가_밖으로_나가지_않는다() {
        when(tokenRepository.findFcmTokensByTankIdAndPushType(eq(TANK_ID), anyString()))
                .thenThrow(new RuntimeException("DB 장애"));

        // 호출자는 경보를 저장하는 흐름이다. 알림 실패가 그 트랜잭션을 되돌리면 안 된다.
        assertThatCode(() -> notifier.notifyTankMembers(수온이상())).doesNotThrowAnyException();
    }

    // ---------- payload 계약 ----------

    @Test
    void 공통_필드는_notifier_가_보장한다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(수온이상());

        assertThat(발송된_payload())
                // 🔴 type 은 FE 축(센서명)이다. NotificationType(SENSOR_ABNORMAL)이 아니다.
                .containsEntry("type", "TEMPERATURE")
                .containsEntry("tankId", "7")
                .containsEntry("alertId", "42")
                .containsEntry("severity", "WARNING")
                // type 과 겹치지만 남긴다 — FRESHWATER_LEVEL 이 접힌 뒤에도 원본을 알 수 있다.
                .containsEntry("sensorType", "TEMPERATURE");
    }

    @Test
    void 시각은_서버가_판정한_triggeredAt_하나다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(수온이상());

        // Pico 가 한국 시각을 재놓고 UTC 라벨을 붙여 보낸다 — 기기가 신고한 측정 시각은
        // +9시간 미래라 화면에 쓸 수 없다(2026-08-01 HW 확인 · 실측 clockSkewSeconds 32399).
        // 값 자체는 alert.measured_at 컬럼에 그대로 저장되므로 시계를 고치면 살아난다.
        // 키 이름이 triggeredAt 인 이유는 -189 목록 API 도 같은 이름으로 내려주기 때문이다.
        assertThat(발송된_payload())
                .containsEntry("triggeredAt", "2026-07-30T01:47:50Z")
                .doesNotContainKey("measuredAt");
    }

    @Test
    void triggeredAt_은_호출자가_빠뜨려도_채워진다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(기기오프라인());   // triggeredAt 을 안 넣은 알림

        // "가끔 없는 키" 가 되면 FE 가 그 없는 경우를 또 분기해야 한다.
        assertThat(발송된_payload()).containsKey("triggeredAt");
    }

    @Test
    void sensorType_이_있으면_사건_종류와_무관하게_센서명이_type_이_된다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(AlertNotification.builder()
                .tankId(TANK_ID)
                .type(NotificationType.SENSOR_RECOVERED)   // 회복이어도
                .severity(Severity.INFO)
                .sensorType(SensorType.AMMONIA)
                .title("제목").body("본문")
                .build());

        // 이상/회복 구분은 stage 가 말한다. type 축은 "어느 대상인가" 하나만 표현한다.
        assertThat(발송된_payload()).containsEntry("type", "AMMONIA");
    }

    @Test
    void 보충수_잔량은_어항_수위로_접힌다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(AlertNotification.builder()
                .tankId(TANK_ID)
                .type(NotificationType.SENSOR_ABNORMAL)
                .severity(Severity.WARNING)
                .sensorType(SensorType.FRESHWATER_LEVEL)
                .title("제목").body("본문")
                .build());

        // FE 목록에 보충통 수위가 없다(사용자 결정). 원본은 sensorType 에 남는다.
        assertThat(발송된_payload())
                .containsEntry("type", "WATER_LEVEL")
                .containsEntry("sensorType", "FRESHWATER_LEVEL");
    }

    @Test
    void 급여는_완료와_실패가_같은_type_으로_접힌다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(급여(NotificationType.FEEDING_DONE));
        assertThat(발송된_payload()).containsEntry("type", "FEEDING");
    }

    @Test
    void 센서를_알_수_없는_센서경보는_type_키를_비운다() {
        기기가_있고_발송이_성공한다();

        // 호출자 버그다. 아무 값이나 고르면 FE 가 엉뚱한 화면으로 보내고,
        // 그건 발송 로그만 봐서는 절대 찾을 수 없다. 차라리 키를 비운다.
        notifier.notifyTankMembers(AlertNotification.builder()
                .tankId(TANK_ID)
                .type(NotificationType.SENSOR_ABNORMAL)
                .severity(Severity.WARNING)
                .title("제목").body("본문")
                .build());

        assertThat(발송된_payload()).doesNotContainKey("type");
    }

    private static AlertNotification 급여(NotificationType type) {
        return AlertNotification.builder()
                .tankId(TANK_ID).type(type).severity(Severity.INFO)
                .title("제목").body("본문").build();
    }

    @Test
    void 센서별_선택_필드가_함께_실린다() {
        기기가_있고_발송이_성공한다();

        notifier.notifyTankMembers(수온이상());

        // 판단 근거다. 값만 주면 사용자는 29.3℃가 왜 문제인지 알 수 없다.
        //
        // unit 은 표시용 기호(℃)이고 direction 은 FE 계약값(UP/DOWN)이다.
        // 예전에는 각각 "C" 와 "ABOVE" 였다 — 저장용 기계값과 백엔드 내부 어휘였고,
        // FE 와 합의한 값이 아니라 우리가 테스트에 적어둔 값이었다.
        // 2026-08-01 FE 알림 요청서로 표시 계약이 확정되면서 둘 다 바뀌었다.
        assertThat(발송된_payload())
                .containsEntry("value", "29.3")
                .containsEntry("unit", "℃")
                .containsEntry("direction", "UP")
                .containsEntry("stage", "DANGER")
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
                .sensorType(SensorType.PH)
                .title("제목").body("본문")
                // 호출자가 실수로(또는 악의로) 계약 필드를 넣어도 FE 분기가 흔들리면 안 된다.
                .extra(Map.of("type", "FEEDING", "tankId", "999"))
                .build());

        assertThat(발송된_payload())
                .containsEntry("type", "PH")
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
                // 기기 연결 알림은 센서가 없으니 type 은 사건명 쪽에서 나온다. 이름이 같다.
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
        토큰이(List.of("t1"));
        when(sender.sendAll(anyList(), anyString(), anyString(), any()))
                .thenReturn(new SendResult(1, 0, List.of()));
    }

    /**
     * 두 조회 경로를 함께 스텁한다.
     *
     * <p>{@code -190} 이후 토큰 조회가 두 갈래다 — 사용자가 끌 수 있는 종류는 설정을 건 쿼리로,
     * 끌 수 없는 종류({@code SENSOR_FAULT}·{@code DEVICE_OFFLINE})는 기존 쿼리로 간다.
     * 이 아래 테스트들의 관심사는 그 분기가 아니라 <b>분기 뒤의 흐름</b>(억제 창 확정·만료 토큰
     * 정리·payload 계약)이라, 어느 쪽으로 가든 같은 토큰이 나오게 해서 분기를 무력화한다.
     *
     * <p>분기 자체는 {@link AlertNotifierSettingFilterTest} 가 따로 확인한다.
     */
    private void 토큰이(List<String> tokens) {
        when(tokenRepository.findFcmTokensByTankId(TANK_ID)).thenReturn(tokens);
        when(tokenRepository.findFcmTokensByTankIdAndPushType(eq(TANK_ID), anyString()))
                .thenReturn(tokens);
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
                .triggeredAt(TRIGGERED_AT)
                .title("수온이 높습니다")
                .body("29.3℃ · 권장 24.0~27.0℃")
                .extra(Map.of(
                        "value", "29.3",
                        "unit", "℃",
                        "direction", "UP",
                        "stage", "DANGER",
                        "thresholdMin", "24.0",
                        "thresholdMax", "27.0"))
                .build();
    }

    /** 센서와 무관한 알림 — sensorType · triggeredAt · alertId 가 모두 없다. */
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
