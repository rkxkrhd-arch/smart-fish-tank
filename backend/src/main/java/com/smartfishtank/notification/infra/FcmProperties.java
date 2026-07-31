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
        boolean enabled,          // 키 없는 환경(팀원·CI)에서 발송을 끄는 게이트
        int dedupWindowMinutes    // 같은 어항·같은 종류 알림을 억제할 시간 (플래핑 방지)
) {
}
