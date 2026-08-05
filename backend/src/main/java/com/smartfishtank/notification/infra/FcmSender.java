package com.smartfishtank.notification.infra;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.*;
import jakarta.annotation.PostConstruct;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * FCM 발송 담당. 부팅 시 FirebaseApp 을 1회 초기화(@PostConstruct)한다.
 * {@code fcm.enabled=false} 면 초기화도 발송도 건너뛴다(키 없는 환경 보호).
 *
 * <p><b>만료 토큰은 이 클래스가 지우지 않는다.</b> 죽은 토큰 목록을 <i>반환</i>만 하고,
 * 실제 삭제는 호출자(-118 의 PushTokenRepository 를 쥔 서비스)가 한다.
 * 그래야 FcmSender 가 DB 를 몰라도 되고 단위 테스트에서 mock 하기 쉽다.
 */
@Slf4j
@Component
public class FcmSender {

    /** 한 번의 multicast 요청에 넣을 수 있는 최대 토큰 수 (FCM 제한). */
    private static final int MAX_TOKENS_PER_REQUEST = 500;

    /**
     * 알림이 들어갈 Android 채널 id. <b>모바일 앱과 맞춘 문자열이다.</b>
     *
     * <p>같은 값이 저장소 세 곳에 흩어져 있고, 상수를 공유할 방법이 없다.
     * <pre>
     * mobile/app.json                      expo-notifications 플러그인의 defaultChannel
     * mobile/lib/notification-handler.ts   setNotificationChannelAsync("default", …)
     * 여기                                  AndroidNotification.setChannelId
     * </pre>
     *
     * <p><b>바꾸려면 세 곳을 같이 바꿔야 한다.</b> 하나라도 어긋나면 앱이 만든 채널이 아니라
     * expo 폴백 채널로 떨어진다 — 그 결과는 {@link #ANDROID_CONFIG} 주석을 볼 것.
     */
    static final String ANDROID_CHANNEL_ID = "default";

    /**
     * 모든 발송이 공유하는 Android 설정.
     *
     * <p><b>이게 없으면 알림이 조용히 죽는다.</b> 메시지에 {@code android.notification.channel_id}
     * 가 없으면 알림은 expo 가 만들어 둔 {@code expo_notifications_fallback_notification_channel}
     * 로 떨어진다. 그 폴백 채널의 importance 가 마침 4(HIGH)라 배너도 뜨고 진동도 울려서
     * <b>지금은 우연히 동작한다.</b> 문제는 사용자에게 그 채널이 "Miscellaneous(기타)" 라는
     * 이름으로 보인다는 것이다. 가장 먼저 꺼지는 이름이고, 끄는 순간
     * <pre>
     * 앱의 알림 설정   전부 켜짐으로 보인다  ("어항 경보" 채널은 살아 있으니까)
     * 서버 로그        발송 성공으로 남는다  (FCM 은 정상 접수한다)
     * 사용자          경보만 안 온다
     * </pre>
     * 어디를 봐도 정상인데 경보가 전부 막힌다. 재현도 추적도 되지 않는다.
     * (FE 실측 근거 — S15P11E205-233, {@code adb shell dumpsys notification})
     *
     * <p><b>{@code Priority.HIGH} 인 이유</b> — 지정하지 않으면 {@code normal} 이고, 기기가 Doze
     * 상태면 배달이 미뤄진다. 수질 경보는 늦게 도착하면 의미가 없다.
     *
     * <p>채널명·진동 패턴은 앱이 채널을 만들 때 정한다. 서버는 <i>어느 채널로 보낼지</i>만 지정한다.
     *
     * <p>🔴 <b>상수로 둔 이유</b> — {@code send}·{@code sendAll} 두 경로가 같은 인스턴스를 쓰게
     * 강제한다. 한쪽에만 붙이면 그 경로의 알림만 폴백 채널로 가는데, 증상이 똑같이
     * "잘 오는 것처럼" 보여 발견되지 않는다.
     *
     * <p>가시성이 package-private 인 이유는 같은 패키지의 테스트가 <i>두 경로가 같은 인스턴스를
     * 쓰는지</i> 단언하기 때문이다. 테스트를 위해 public 으로 열지는 않는다.
     */
    static final AndroidConfig ANDROID_CONFIG = AndroidConfig.builder()
            .setPriority(AndroidConfig.Priority.HIGH)
            .setNotification(AndroidNotification.builder()
                    .setChannelId(ANDROID_CHANNEL_ID)
                    .build())
            .build();

    private final FcmProperties properties;

    /** init() 이 채운다. 초기화에 실패하면 null 로 남고, 그게 곧 "발송 불가" 신호다. */
    private FirebaseMessaging messaging;

    public FcmSender(FcmProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    public void init() {
        if (!properties.enabled()) {
            log.info("FCM disabled");
            return;
        }

        if (properties.credentialsPath().isBlank()) {
            log.error("[FCM] credentials-path 가 비어 있다 — 발송 비활성화");
            return;
        }

        // 외부 의존성 초기화 실패로 앱 전체를 죽이지 않는다(MqttClientManager 와 같은 원칙).
        // @PostConstruct 에서 예외가 밖으로 나가면 스프링 컨텍스트 시작 자체가 실패한다.
        try (InputStream in = new FileInputStream(properties.credentialsPath())) {
            GoogleCredentials credentials = GoogleCredentials.fromStream(in);
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(credentials)
                    .build();

            // initializeApp() 을 두 번 부르면 IllegalStateException([DEFAULT] already exists).
            // 테스트에서 컨텍스트가 여러 번 뜨면 바로 걸린다.
            FirebaseApp app = FirebaseApp.getApps().isEmpty()
                    ? FirebaseApp.initializeApp(options)
                    : FirebaseApp.getInstance();

            this.messaging = FirebaseMessaging.getInstance(app);
            log.info("[FCM] initialized");   // ⚠️ 키 내용(private_key 등)은 절대 로그에 남기지 않는다
        } catch (IOException e) {
            log.error("[FCM] 키 로드 실패 — 발송 비활성화: {}", properties.credentialsPath(), e);
        }
    }

    /**
     * 단건 발송.
     *
     * @return 토큰이 죽어서 삭제해야 하면 true (발송 성공이나 일시적 실패는 false)
     */
    public boolean send(String token, String title, String body, Map<String, String> data) {
        if (messaging == null) {
            log.debug("[FCM] 미초기화 — 발송 건너뜀");
            return false;
        }

        // ⚠️ setToken / addAllTokens 는 firebase-admin 9.10.0(2026-07-02)에서 deprecated 됐다.
        //    릴리스 노트: "Enable `fid` and deprecate `token` for Send API"
        //    구글이 발송 대상을 등록 토큰 → FID(Firebase Installation ID) 로 옮기는 중이다.
        //
        //    그래도 당분간 setToken 을 유지한다:
        //      1) deprecated 일 뿐 제거가 아니다. JSON "token" 키로 그대로 나가고 동작한다.
        //      2) FE 가 FID 를 못 준다. expo-notifications 의 getDevicePushTokenAsync() 가
        //         주는 건 등록 토큰이고, FID 는 Firebase Installations 를 따로 붙여야 나온다.
        //      3) DB 컬럼이 push_token.fcm_token 이다. 식별자 의미를 바꾸면 마이그레이션이
        //         필요한데 Flyway 는 이 브랜치가 건드리지 않기로 했다.
        //
        //    @SuppressWarnings 로 덮지 않는다. 경고가 보여야 나중에 잊지 않는다.
        Message message = Message.builder()
                .setToken(token)
                .setNotification(Notification.builder().setTitle(title).setBody(body).build())
                .putAllData(data)
                .setAndroidConfig(ANDROID_CONFIG)   // 채널 지정. 빼면 폴백 채널로 간다 — 상수 주석 참조
                .build();

        try {
            messaging.send(message);
            return false;
        } catch (FirebaseMessagingException e) {
            MessagingErrorCode code = e.getMessagingErrorCode();
            if (isDeadToken(code)) {
                log.info("[FCM] 죽은 토큰 — 삭제 대상 (code={})", code);
                return true;    // 호출자가 DB 에서 지운다
            }
            log.error("[FCM] 발송 실패 (code={})", code, e);
            return false;       // 살아 있는 토큰 — 건드리지 않는다
        }
    }

    /**
     * 다건 발송. 같은 내용을 여러 기기에 뿌린다.
     *
     * @return 성공·실패 건수와 만료 토큰 목록. 도달 여부까지 돌려주는 이유는
     *         {@link SendResult} 의 주석을 볼 것 — 호출자가 중복 억제를 확정할지
     *         판단하는 데 필요하다
     */
    public SendResult sendAll(List<String> tokens, String title, String body, Map<String, String> data) {
        if (messaging == null) {
            log.debug("[FCM] 미초기화 — 발송 건너뜀");
            // 실패가 아니라 '시도 안 함'이다. 둘을 섞으면 키 없는 환경에서 억제가 걸린다.
            return SendResult.skipped();
        }

        // 청크마다 내용이 같고 불변 객체라, 루프 밖에서 한 번만 만들어 공유한다.
        Notification notification = Notification.builder().setTitle(title).setBody(body).build();

        // 모든 청크의 결과가 여기 쌓여 호출자에게 전달된다 → 스코프는 메서드 전체.
        List<String> dead = new ArrayList<>();
        int success = 0;
        int failure = 0;

        for (int start = 0; start < tokens.size(); start += MAX_TOKENS_PER_REQUEST) {
            List<String> chunk = tokens.subList(start, Math.min(start + MAX_TOKENS_PER_REQUEST, tokens.size()));

            // 토큰 목록이 메시지 안에 박히므로 청크마다 새로 만든다.
            MulticastMessage msg = MulticastMessage.builder()
                    .addAllTokens(chunk)
                    .setNotification(notification)
                    .putAllData(data)
                    .setAndroidConfig(ANDROID_CONFIG)   // send 와 같은 인스턴스여야 한다 — 상수 주석 참조
                    .build();

            try {
                BatchResponse res = messaging.sendEachForMulticast(msg);

                // 개별 토큰의 성패는 예외가 아니라 응답에 담겨 온다 — 죽은 토큰은 여기서만 알 수 있다.
                // getResponses() 는 addAllTokens 에 넣은 것과 같은 순서다.
                // ⚠️ i 번째 응답의 주인은 chunk.get(i) 다. tokens.get(i) 로 쓰면 둘째 청크부터 어긋난다.
                List<SendResponse> responses = res.getResponses();
                for (int i = 0; i < responses.size(); i++) {
                    SendResponse r = responses.get(i);
                    if (r.isSuccessful()) {
                        success++;
                        continue;
                    }
                    failure++;
                    if (isDeadToken(r.getException().getMessagingErrorCode())) {
                        dead.add(chunk.get(i));
                    }
                }
            } catch (FirebaseMessagingException e) {
                // 청크 '전체'가 실패한 경우다(인증 오류·네트워크 단절 등).
                //
                // 던지지 않고 삼키는 이유: 호출자가 -119 의 경보 처리다.
                // FCM 이 잠깐 흔들린 것만으로 경보 처리 자체가 터지면 안 된다.
                // 알림은 경보에 딸린 기능이지 그 반대가 아니다.
                //
                // 삼킨 뒤 다음 청크로 넘어간다 — 한 청크가 죽어도 나머지 사람은 받아야 한다.
                //
                // 다만 '조용히' 삼키지는 않는다. 이 청크의 토큰 전부를 실패로 세어
                // 호출자가 도달 실패를 알 수 있게 한다. 세지 않으면 전부 실패한 발송이
                // 성공 0 · 실패 0 으로 보여 '보낼 대상이 없었다'와 구분되지 않는다.
                failure += chunk.size();
                log.error("[FCM] 청크 발송 실패 (size={})", chunk.size(), e);
            }
        }

        return new SendResult(success, failure, dead);
    }

    /**
     * 발송 실패가 '토큰이 죽은 것'인지 판정한다.
     *
     * <p>{@code UNREGISTERED} 하나만 삭제 대상으로 본다. 판정이 비대칭이기 때문이다 —
     * 죽은 토큰을 안 지우면 실패율이 조금 오를 뿐이지만, 살아 있는 토큰을 지우면
     * 그 사용자만 조용히 알림을 못 받고 재현도 되지 않는다.
     *
     * <p>특히 {@code INVALID_ARGUMENT} 는 넣지 않는다. 토큰이 잘못됐을 때도 나오지만
     * <b>payload 가 잘못돼도 똑같이 나온다.</b> 삭제 조건에 넣으면 우리 코드 버그 하나로
     * 전체 사용자의 토큰이 날아갈 수 있다.
     *
     * <p>{@code UNAVAILABLE}/{@code INTERNAL}/{@code QUOTA_EXCEEDED} 는 일시적 장애,
     * {@code SENDER_ID_MISMATCH} 는 설정 문제, {@code THIRD_PARTY_AUTH_ERROR} 는 APNs
     * 인증 문제라 모두 토큰을 살려둔다.
     *
     * @param code 실패 코드. 전송 계층 오류에서는 {@code null} 이 올 수 있어 {@code ==} 로 비교한다
     */
    private boolean isDeadToken(MessagingErrorCode code) {
        return code == MessagingErrorCode.UNREGISTERED;
    }
}
