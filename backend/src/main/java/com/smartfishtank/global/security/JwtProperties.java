package com.smartfishtank.global.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT 설정값 바인딩 (prefix {@code jwt}). 값은 application.yml → .env 로 주입된다.
 */
@ConfigurationProperties(prefix = "jwt")
public record JwtProperties(
        String secret,
        long accessTokenValiditySeconds,
        long refreshTokenValiditySeconds
) {
}
