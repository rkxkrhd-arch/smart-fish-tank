package com.smartfishtank.device;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 기기 감시 설정 등록.
 *
 * <p>앱에 {@code @ConfigurationPropertiesScan} 이 없어서({@code SmartFishTankApplication} 은
 * {@code @SpringBootApplication} 만 붙어 있다) {@link DeviceWatchdogProperties} 를 여기서
 * 명시적으로 올린다. {@code AlertConfig} · {@code FcmConfig} 와 같은 방식이다.
 */
@Configuration
@EnableConfigurationProperties(DeviceWatchdogProperties.class)
public class DeviceWatchdogConfig {
}
