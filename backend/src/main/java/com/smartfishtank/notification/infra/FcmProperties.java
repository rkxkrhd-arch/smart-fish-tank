package com.smartfishtank.notification.infra;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * FCM 설정값 바인딩 (prefix {@code fcm}). 값은 application.yml → .env 로 주입된다.
 *
 * <p>{@code credentialsPath} 는 서비스 계정 키 JSON 의 <b>경로</b>다. 키 파일 자체는
 * 레포 밖(예: {@code ~/.secrets/})에 두고 절대 커밋하지 않는다.
 */
@ConfigurationProperties(prefix = "fcm")
public record FcmProperties(
        String credentialsPath,
        boolean enabled,   // 키 없는 환경(팀원·CI)에서 발송을 끄는 게이트
        Dedup dedup
) {

    /**
     * 중복 억제 창. {@link com.smartfishtank.notification.entity.DedupProfile} 마다 하나다.
     *
     * <p><b>예전에는 단일 값이었다.</b> 그러면 어느 값을 골라도 한쪽이 망가진다 —
     * 10분이면 기기 알림이 하루 130건이 되고, 60분이면 암모니아 {@code TOXIC} 경보가
     * 한 시간에 한 번밖에 못 나간다. 근거가 되는 실측은 {@code DedupProfile} 주석에 있다.
     *
     * <p>분 값을 enum 이 아니라 여기 둔 이유는 운영 중 조정 대상이기 때문이다.
     * enum 에 박으면 값을 바꿀 때마다 재배포해야 한다.
     */
    public record Dedup(
            int sensorWindowMinutes,        // 수질·환경 센서 경보
            int connectivityWindowMinutes,  // 기기·센서 연결 문제 (플래핑이 심하다)
            int eventWindowMinutes          // 급여 등 단발 사건
    ) {
    }
}
