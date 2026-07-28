package com.smartfishtank.mqtt;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * MqttProperties 를 빈으로 활성화한다. (SecurityConfig 의 JwtProperties 등록 패턴과 동일)
 */
@Configuration
@EnableConfigurationProperties(MqttProperties.class)
public class MqttConfig {
}
