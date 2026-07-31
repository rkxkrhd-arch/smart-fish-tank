package com.smartfishtank.notification.dto;

import com.smartfishtank.notification.entity.Platform;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 푸시 토큰 등록 요청.
 *
 * <p>FE 는 expo-notifications 의 {@code getDevicePushTokenAsync()} 가 준 값을
 * 그대로 {@code token} 에 담아 보낸다(네이티브 FCM 등록 토큰).
 */
public record PushTokenRegisterRequest(

        @NotBlank(message = "token 은 필수입니다")
        @Size(max = 255, message = "token 은 255자를 넘을 수 없습니다")
        String token,

        @NotNull(message = "platform 은 필수입니다")
        Platform platform
) {
}
