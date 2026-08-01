package com.smartfishtank.alert;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 판정 엔진 설정 등록.
 *
 * <p>앱에 {@code @ConfigurationPropertiesScan} 이 없어서({@code SmartFishTankApplication} 은
 * {@code @SpringBootApplication} 만 붙어 있다) {@link AlertProperties} 를 여기서 명시적으로
 * 올린다. {@code FcmConfig} 가 {@code FcmProperties} 를 올리는 방식과 같다.
 */
@Configuration
@EnableConfigurationProperties(AlertProperties.class)
public class AlertConfig {
}
