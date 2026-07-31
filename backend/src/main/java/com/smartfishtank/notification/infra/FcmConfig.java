package com.smartfishtank.notification.infra;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * FcmProperties 를 빈으로 활성화한다. (MqttConfig 와 동일한 패턴)
 *
 * <p>FirebaseApp 초기화는 여기가 아니라 {@link FcmSender#init()} 이 담당한다 —
 * MqttClientManager 가 @PostConstruct 에서 연결을 여는 것과 같은 구조.
 */
@Configuration
@EnableConfigurationProperties(FcmProperties.class)
public class FcmConfig {
}
