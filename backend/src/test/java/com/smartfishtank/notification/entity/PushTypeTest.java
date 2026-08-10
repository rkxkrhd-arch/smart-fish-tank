package com.smartfishtank.notification.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 내부 축({@link NotificationType} · {@link SensorType}) → FE 축({@link PushType}) 변환.
 *
 * <p>FE 는 이 값 하나로 아이콘·필터탭·상세진입을 정한다. 여기가 틀리면 앱이 <b>조용히</b>
 * 엉뚱한 화면으로 보내고, 그건 발송 로그만 봐서는 찾을 수 없다.
 */
class PushTypeTest {

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("센서가 붙어 있으면 사건 종류와 무관하게 센서명이 된다")
    @CsvSource({
            "TEMPERATURE, TEMPERATURE",
            "PH,          PH",
            "AMMONIA,     AMMONIA",
            "SALINITY,    SALINITY",
            "WATER_LEVEL, WATER_LEVEL",
            // FE 목록에 보충통 수위가 없다(사용자 결정). 원본은 payload 의 sensorType 에 남는다.
            "FRESHWATER_LEVEL, WATER_LEVEL"
    })
    void sensorWins(SensorType sensorType, PushType expected) {
        assertThat(PushType.of(NotificationType.SENSOR_ABNORMAL, sensorType)).isEqualTo(expected);
        // 회복이어도 같은 값이다 — 이상/회복 구분은 stage 가 표현한다.
        assertThat(PushType.of(NotificationType.SENSOR_RECOVERED, sensorType)).isEqualTo(expected);
        assertThat(PushType.of(NotificationType.SENSOR_FAULT, sensorType)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("센서가 없으면 사건 종류로 정한다 — 급여는 성패가 한 값으로 접힌다")
    @CsvSource({
            "FEEDING_DONE,   FEEDING",
            "FEEDING_FAILED, FEEDING",
            "DEVICE_OFFLINE, DEVICE_OFFLINE",
            "SENSOR_FAULT,   SENSOR_FAULT"
    })
    void withoutSensor(NotificationType type, PushType expected) {
        assertThat(PushType.of(type, null)).isEqualTo(expected);
    }

    @Test
    @DisplayName("🔴 센서 경보인데 센서를 모르면 null 이다 — 아무 값이나 고르면 FE 가 엉뚱한 화면으로 간다")
    void unknownSensorYieldsNull() {
        assertThat(PushType.of(NotificationType.SENSOR_ABNORMAL, null)).isNull();
        assertThat(PushType.of(NotificationType.SENSOR_RECOVERED, null)).isNull();
    }

    @ParameterizedTest
    @EnumSource(SensorType.class)
    @DisplayName("센서가 하나 늘어도 매핑이 비지 않는다")
    void everySensorMaps(SensorType sensorType) {
        // switch 에 default 를 두지 않았으므로 값이 늘면 컴파일이 깨진다.
        // 이 테스트는 그 뒤에도 "런타임에 null 이 새지 않는지" 를 지킨다.
        assertThat(PushType.of(NotificationType.SENSOR_ABNORMAL, sensorType)).isNotNull();
    }
}
