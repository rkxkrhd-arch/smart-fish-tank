package com.smartfishtank.notification.infra;

import com.google.firebase.messaging.BatchResponse;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.MessagingErrorCode;
import com.google.firebase.messaging.SendResponse;
import com.smartfishtank.notification.infra.FcmProperties;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
            Map.of("type", "WATER_QUALITY_CRITICAL", "tankId", "e205");

    private FcmSender sender;
    private FirebaseMessaging messaging;

    @BeforeEach
    void setUp() {
        // credentialsPath 는 쓰이지 않는다 — init() 을 호출하지 않으므로.
        sender = new FcmSender(new FcmProperties("unused.json", true, 10));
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
        List<String> dead = sender.sendAll(List.of("token-1", "token-2"), TITLE, BODY, DATA);

        assertThat(dead).isEmpty();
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

        assertThat(sender.sendAll(List.of(), TITLE, BODY, DATA)).isEmpty();
        verify(messaging, never()).sendEachForMulticast(any());
    }

    // ---------- 응답 → 토큰 매핑 ----------

    @Test
    void 실패한_토큰만_골라_돌려준다() throws Exception {
        초기화됨();
        BatchResponse 결과 = 응답(성공(), 실패(MessagingErrorCode.UNREGISTERED), 성공());
        when(messaging.sendEachForMulticast(any())).thenReturn(결과);

        List<String> dead = sender.sendAll(List.of("live-0", "dead-1", "live-2"), TITLE, BODY, DATA);

        assertThat(dead).containsExactly("dead-1");
    }

    @Test
    void 두번째_청크의_실패도_올바른_토큰에_매핑된다() throws Exception {
        초기화됨();
        BatchResponse 첫청크 = 전부성공(500);
        BatchResponse 둘째청크 = 응답(실패(MessagingErrorCode.UNREGISTERED));
        when(messaging.sendEachForMulticast(any())).thenReturn(첫청크, 둘째청크);

        List<String> dead = sender.sendAll(토큰들(501), TITLE, BODY, DATA);   // token-0 .. token-500

        // chunk.get(i) 가 아니라 tokens.get(i) 로 쓰면 여기서 "token-0" 이 나온다.
        assertThat(dead).containsExactly("token-500");
    }

    @Test
    void 청크에_섞인_일시적_실패는_삭제_대상이_아니다() throws Exception {
        초기화됨();
        BatchResponse 결과 = 응답(실패(MessagingErrorCode.UNAVAILABLE), 실패(MessagingErrorCode.UNREGISTERED));
        when(messaging.sendEachForMulticast(any())).thenReturn(결과);

        List<String> dead = sender.sendAll(List.of("live-0", "dead-1"), TITLE, BODY, DATA);

        assertThat(dead).containsExactly("dead-1");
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

        List<String> dead = sender.sendAll(토큰들(501), TITLE, BODY, DATA);

        verify(messaging, times(2)).sendEachForMulticast(any());
        assertThat(dead).containsExactly("token-500");   // 뒤 청크 결과가 살아남는다
    }

    // ---------- 헬퍼 ----------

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
