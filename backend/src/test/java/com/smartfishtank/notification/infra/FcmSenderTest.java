package com.smartfishtank.notification.infra;

import com.google.firebase.messaging.AndroidConfig;
import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.MulticastMessage;
import com.google.firebase.messaging.SendResponse;
import com.smartfishtank.notification.infra.FcmProperties;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * FcmSender 단위 테스트. 실제 Firebase 에 붙지 않고 FirebaseMessaging 을 mock 으로 대체한다.
 *
 * <p>{@code messaging} 은 init() 이 채우는 private 필드라, 테스트에서는 ReflectionTestUtils 로
 * 직접 꽂는다. init() 을 부르면 실제 서비스 계정 키가 필요해지기 때문이다.
 *
 * <p>⚠️ mock 픽스처는 반드시 {@code when(...)} 밖에서 미리 만든다. {@code when()} 이
 * 진행 중일 때 그 안에서 또 stubbing 하면 Mockito 가 UnfinishedStubbingException 을 던진다.
 */
class FcmSenderTest {

    private static final String TITLE = "수질 경보";
    private static final String BODY = "암모니아 수치가 위험 범위입니다";
    private static final Map<String, String> DATA =
            Map.of("type", "SENSOR_ABNORMAL", "tankId", "7");

    private FcmSender sender;
    private FirebaseMessaging messaging;

    @BeforeEach
    void setUp() {
        // credentialsPath 는 쓰이지 않는다 — init() 을 호출하지 않으므로.
        // dedup 도 null 이다 — 억제는 FcmSender 의 책임이 아니다(NotificationDeduplicator 가 한다).
        sender = new FcmSender(new FcmProperties("unused.json", true, null));
        messaging = mock(FirebaseMessaging.class);
    }

    /** init() 을 거치지 않고 발송 가능 상태로 만든다. */
    private void 초기화됨() {
        ReflectionTestUtils.setField(sender, "messaging", messaging);
    }

    // ---------- 미초기화 가드 ----------

    @Test
    void 미초기화면_단건_발송을_건너뛴다() {
        // messaging 을 꽂지 않는다 → init() 실패 또는 fcm.enabled=false 상태와 같다
        boolean shouldDelete = sender.send("token-1", TITLE, BODY, DATA);

        assertThat(shouldDelete).isFalse();   // 조용히 true 를 주면 호출자가 토큰을 지운다
        verifyNoInteractions(messaging);
    }

    @Test
    void 미초기화면_다건_발송을_건너뛴다() {
        SendResult result = sender.sendAll(List.of("token-1", "token-2"), TITLE, BODY, DATA);

        // 실패(failureCount>0)가 아니라 '시도 안 함'이어야 한다.
        // 실패로 세면 키 없는 개발 환경에서 억제 로그만 쌓인다.
        assertThat(result.deadTokens()).isEmpty();
        assertThat(result.successCount()).isZero();
        assertThat(result.failureCount()).isZero();
        assertThat(result.anyDelivered()).isFalse();
        verifyNoInteractions(messaging);
    }

    // ---------- 죽은 토큰 판정 ----------

    @Test
    void UNREGISTERED_는_삭제_대상으로_보고한다() throws Exception {
        초기화됨();
        FirebaseMessagingException 만료 = 예외(MessagingErrorCode.UNREGISTERED);
        when(messaging.send(any())).thenThrow(만료);

        assertThat(sender.send("dead-token", TITLE, BODY, DATA)).isTrue();
    }

    @Test
    void INVALID_ARGUMENT_는_토큰을_지우지_않는다() throws Exception {
        초기화됨();
        // payload 버그로도 나는 코드다. 삭제 조건에 넣으면 우리 실수로 전체 토큰이 날아간다.
        FirebaseMessagingException 잘못된인자 = 예외(MessagingErrorCode.INVALID_ARGUMENT);
        when(messaging.send(any())).thenThrow(잘못된인자);

        assertThat(sender.send("live-token", TITLE, BODY, DATA)).isFalse();
    }

    @Test
    void 일시적_장애는_토큰을_지우지_않는다() throws Exception {
        초기화됨();
        FirebaseMessagingException 일시장애 = 예외(MessagingErrorCode.UNAVAILABLE);
        when(messaging.send(any())).thenThrow(일시장애);

        assertThat(sender.send("live-token", TITLE, BODY, DATA)).isFalse();
    }

    @Test
    void 에러코드가_null_이어도_터지지_않는다() throws Exception {
        초기화됨();
        // 전송 계층 오류에서는 getMessagingErrorCode() 가 null 을 준다.
        // isDeadToken 이 equals 로 비교하면 여기서 NPE 가 난다.
        FirebaseMessagingException 코드없음 = 예외(null);
        when(messaging.send(any())).thenThrow(코드없음);

        assertThat(sender.send("live-token", TITLE, BODY, DATA)).isFalse();
    }

    @Test
    void 발송에_성공하면_삭제하지_않는다() throws Exception {
        초기화됨();
        when(messaging.send(any())).thenReturn("projects/smartfishtank-e205/messages/1");

        assertThat(sender.send("live-token", TITLE, BODY, DATA)).isFalse();
    }

    // ---------- 청크 분할 ----------

    @Test
    void 토큰이_500개를_넘으면_청크로_나눠_보낸다() throws Exception {
        초기화됨();
        BatchResponse 첫청크 = 전부성공(500);
        BatchResponse 둘째청크 = 전부성공(1);
        when(messaging.sendEachForMulticast(any())).thenReturn(첫청크, 둘째청크);

        sender.sendAll(토큰들(501), TITLE, BODY, DATA);

        // start++ 로 미끄러지면 501번 호출된다(= 같은 사람이 여러 번 알림을 받는다).
        verify(messaging, times(2)).sendEachForMulticast(any());
    }

    @Test
    void 정확히_500개면_한_번만_보낸다() throws Exception {
        초기화됨();
        BatchResponse 한청크 = 전부성공(500);
        when(messaging.sendEachForMulticast(any())).thenReturn(한청크);

        sender.sendAll(토큰들(500), TITLE, BODY, DATA);

        verify(messaging, times(1)).sendEachForMulticast(any());
    }

    @Test
    void 토큰이_없으면_발송하지_않는다() throws Exception {
        초기화됨();

        assertThat(sender.sendAll(List.of(), TITLE, BODY, DATA).deadTokens()).isEmpty();
        verify(messaging, never()).sendEachForMulticast(any());
    }

    // ---------- 응답 → 토큰 매핑 ----------

    @Test
    void 실패한_토큰만_골라_돌려준다() throws Exception {
        초기화됨();
        BatchResponse 결과 = 응답(성공(), 실패(MessagingErrorCode.UNREGISTERED), 성공());
        when(messaging.sendEachForMulticast(any())).thenReturn(결과);

        SendResult result = sender.sendAll(List.of("live-0", "dead-1", "live-2"), TITLE, BODY, DATA);

        assertThat(result.deadTokens()).containsExactly("dead-1");
        assertThat(result.successCount()).isEqualTo(2);
        assertThat(result.failureCount()).isEqualTo(1);
        assertThat(result.anyDelivered()).isTrue();
    }

    @Test
    void 두번째_청크의_실패도_올바른_토큰에_매핑된다() throws Exception {
        초기화됨();
        BatchResponse 첫청크 = 전부성공(500);
        BatchResponse 둘째청크 = 응답(실패(MessagingErrorCode.UNREGISTERED));
        when(messaging.sendEachForMulticast(any())).thenReturn(첫청크, 둘째청크);

        SendResult result = sender.sendAll(토큰들(501), TITLE, BODY, DATA);   // token-0 .. token-500

        // chunk.get(i) 가 아니라 tokens.get(i) 로 쓰면 여기서 "token-0" 이 나온다.
        assertThat(result.deadTokens()).containsExactly("token-500");
    }

    @Test
    void 청크에_섞인_일시적_실패는_삭제_대상이_아니다() throws Exception {
        초기화됨();
        BatchResponse 결과 = 응답(실패(MessagingErrorCode.UNAVAILABLE), 실패(MessagingErrorCode.UNREGISTERED));
        when(messaging.sendEachForMulticast(any())).thenReturn(결과);

        SendResult result = sender.sendAll(List.of("live-0", "dead-1"), TITLE, BODY, DATA);

        assertThat(result.deadTokens()).containsExactly("dead-1");
        assertThat(result.failureCount()).isEqualTo(2);   // 둘 다 실패, 삭제 대상은 하나
    }

    // ---------- 예외 전파 차단 ----------

    @Test
    void 청크_발송이_실패해도_예외를_던지지_않는다() throws Exception {
        초기화됨();
        // -119 의 경보 처리가 호출자다. 알림 실패가 경보 처리를 죽이면 안 된다.
        FirebaseMessagingException 장애 = 예외(MessagingErrorCode.UNAVAILABLE);
        when(messaging.sendEachForMulticast(any())).thenThrow(장애);

        assertThatCode(() -> sender.sendAll(List.of("token-1"), TITLE, BODY, DATA))
                .doesNotThrowAnyException();
    }

    @Test
    void 앞_청크가_실패해도_뒤_청크는_계속_보낸다() throws Exception {
        초기화됨();
        FirebaseMessagingException 장애 = 예외(MessagingErrorCode.UNAVAILABLE);
        BatchResponse 둘째청크 = 응답(실패(MessagingErrorCode.UNREGISTERED));
        when(messaging.sendEachForMulticast(any()))
                .thenThrow(장애)
                .thenReturn(둘째청크);

        SendResult result = sender.sendAll(토큰들(501), TITLE, BODY, DATA);

        verify(messaging, times(2)).sendEachForMulticast(any());
        assertThat(result.deadTokens()).containsExactly("token-500");   // 뒤 청크 결과가 살아남는다
        // 터진 청크의 토큰 500개가 실패로 세어져야 한다. 안 세면 전멸한 발송이
        // "성공 0 · 실패 0" 으로 보여 '대상이 없었다'와 구분되지 않는다.
        assertThat(result.failureCount()).isEqualTo(501);
        assertThat(result.anyDelivered()).isFalse();
    }

    // ---------- 도달 여부 집계 ----------

    @Test
    void 전원_성공이면_도달로_본다() throws Exception {
        초기화됨();
        BatchResponse 결과 = 응답(성공(), 성공());
        when(messaging.sendEachForMulticast(any())).thenReturn(결과);

        SendResult result = sender.sendAll(List.of("t1", "t2"), TITLE, BODY, DATA);

        assertThat(result.successCount()).isEqualTo(2);
        assertThat(result.failureCount()).isZero();
        assertThat(result.anyDelivered()).isTrue();
    }

    @Test
    void 한_명이라도_받으면_도달이다() throws Exception {
        초기화됨();
        // 구성원 한 명의 기기가 꺼져 있다고 재발송하면 이미 받은 사람에게 중복으로 간다.
        BatchResponse 결과 = 응답(성공(), 실패(MessagingErrorCode.UNAVAILABLE));
        when(messaging.sendEachForMulticast(any())).thenReturn(결과);

        SendResult result = sender.sendAll(List.of("t1", "t2"), TITLE, BODY, DATA);

        assertThat(result.anyDelivered()).isTrue();
        assertThat(result.deadTokens()).isEmpty();
    }

    @Test
    void 전부_실패하면_도달이_아니다() throws Exception {
        초기화됨();
        // 이 경우에만 억제 창을 확정하지 않아 다음 판정에서 재시도할 수 있다.
        BatchResponse 결과 = 응답(실패(MessagingErrorCode.UNAVAILABLE), 실패(MessagingErrorCode.INTERNAL));
        when(messaging.sendEachForMulticast(any())).thenReturn(결과);

        SendResult result = sender.sendAll(List.of("t1", "t2"), TITLE, BODY, DATA);

        assertThat(result.anyDelivered()).isFalse();
        assertThat(result.failureCount()).isEqualTo(2);
    }

    // ---------- Android 채널 지정 ----------

    @Test
    void 단건_발송에_Android_설정을_붙인다() throws Exception {
        초기화됨();
        when(messaging.send(any())).thenReturn("projects/smartfishtank-e205/messages/1");

        sender.send("live-token", TITLE, BODY, DATA);

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(messaging).send(captor.capture());
        assertThat(안드로이드설정(captor.getValue())).isSameAs(FcmSender.ANDROID_CONFIG);
    }

    @Test
    void 다건_발송도_같은_Android_설정을_붙인다() throws Exception {
        // 🔴 이게 이 티켓에서 가장 중요한 단언이다.
        //    한쪽 경로에만 붙이면 그 경로의 알림만 폴백 채널로 가는데,
        //    증상이 똑같이 "잘 오는 것처럼" 보여 발견되지 않는다.
        초기화됨();
        BatchResponse 결과 = 응답(성공());   // when() 밖에서 먼저 만든다 (클래스 주석 참조)
        when(messaging.sendEachForMulticast(any())).thenReturn(결과);

        sender.sendAll(List.of("live-token"), TITLE, BODY, DATA);

        ArgumentCaptor<MulticastMessage> captor = ArgumentCaptor.forClass(MulticastMessage.class);
        verify(messaging).sendEachForMulticast(captor.capture());
        // isSameAs — 두 경로가 '같은 값'이 아니라 '같은 인스턴스'를 쓰는지 본다.
        // 값 비교로 두면 나중에 한쪽에서 따로 만들어 써도 통과한다.
        assertThat(안드로이드설정(captor.getValue())).isSameAs(FcmSender.ANDROID_CONFIG);
    }

    @Test
    void 채널_id_는_앱과_맞춘_default_다() {
        // mobile/app.json 의 defaultChannel 과
        // mobile/lib/notification-handler.ts 의 setNotificationChannelAsync 인자와 같아야 한다.
        // 이 단언이 깨졌다면 세 곳 중 하나만 바꾼 것이다 — FE 쪽도 같이 바꿨는지 확인해야 한다.
        assertThat(FcmSender.ANDROID_CHANNEL_ID).isEqualTo("default");

        Object 알림설정 = 필드(FcmSender.ANDROID_CONFIG, "notification");
        assertThat(필드(알림설정, "channelId")).isEqualTo("default");
    }

    @Test
    void 우선순위는_HIGH_다() {
        // 지정하지 않으면 normal 이고, 기기가 Doze 면 배달이 미뤄진다.
        // 수질 경보는 늦게 도착하면 의미가 없다.
        assertThat(필드(FcmSender.ANDROID_CONFIG, "priority")).isEqualTo("high");
    }

    // ---------- 헬퍼 ----------

    /**
     * 메시지에 실린 {@link AndroidConfig} 를 꺼낸다.
     *
     * <p>firebase-admin 의 {@code Message.getAndroidConfig()} 는 package-private 이라
     * 이 패키지에서 부를 수 없다. 그래서 필드를 직접 읽는다 — <b>이름이 아니라 타입으로</b>
     * 찾으므로 라이브러리가 필드명을 바꿔도 견딘다. 깨져도 프로덕션이 아니라 이 테스트만 깨진다.
     */
    private static AndroidConfig 안드로이드설정(Object message) {
        for (Field f : message.getClass().getDeclaredFields()) {
            if (f.getType() == AndroidConfig.class) {
                return (AndroidConfig) 읽기(f, message);
            }
        }
        throw new AssertionError("AndroidConfig 필드가 없다: " + message.getClass());
    }

    /** 이름으로 필드를 읽는다. AndroidConfig 안에는 String 필드가 여러 개라 타입으로는 못 고른다. */
    private static Object 필드(Object target, String name) {
        try {
            return 읽기(target.getClass().getDeclaredField(name), target);
        } catch (NoSuchFieldException e) {
            throw new AssertionError(target.getClass() + " 에 " + name + " 필드가 없다", e);
        }
    }

    private static Object 읽기(Field f, Object target) {
        try {
            f.setAccessible(true);
            return f.get(target);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static List<String> 토큰들(int count) {
        List<String> tokens = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            tokens.add("token-" + i);
        }
        return tokens;
    }

    private static FirebaseMessagingException 예외(MessagingErrorCode code) {
        FirebaseMessagingException e = mock(FirebaseMessagingException.class);
        when(e.getMessagingErrorCode()).thenReturn(code);
        return e;
    }

    private static SendResponse 성공() {
        SendResponse r = mock(SendResponse.class);
        when(r.isSuccessful()).thenReturn(true);
        return r;
    }

    private static SendResponse 실패(MessagingErrorCode code) {
        FirebaseMessagingException e = 예외(code);   // when() 밖에서 먼저 만든다
        SendResponse r = mock(SendResponse.class);
        when(r.isSuccessful()).thenReturn(false);
        when(r.getException()).thenReturn(e);
        return r;
    }

    private static BatchResponse 응답(SendResponse... responses) {
        BatchResponse res = mock(BatchResponse.class);
        when(res.getResponses()).thenReturn(List.of(responses));
        return res;
    }

    /** 성공 응답 n 개. 읽기만 하므로 같은 mock 을 재사용해도 안전하다. */
    private static BatchResponse 전부성공(int count) {
        List<SendResponse> all = Collections.nCopies(count, 성공());
        BatchResponse res = mock(BatchResponse.class);
        when(res.getResponses()).thenReturn(all);
        return res;
    }
}
