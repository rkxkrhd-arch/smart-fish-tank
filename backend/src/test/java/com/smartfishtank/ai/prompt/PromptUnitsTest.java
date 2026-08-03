package com.smartfishtank.ai.prompt;

import com.smartfishtank.notification.entity.SensorType;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 프롬프트 표기 규칙.
 *
 * <p>여기서 틀리면 <b>예외가 나지 않고 결과만 조용히 나빠진다.</b> 모델은 단위 이름으로 값의
 * 축을 판단하므로, 틀린 단위를 줘도 그럴듯한 문장이 나온다 — 화면만 봐서는 알 수 없다.
 */
class PromptUnitsTest {

    @Test
    @DisplayName("🔴 염분은 ppt 로 적는다 — SensorType 의 표시 기호 psu 를 덮어쓴다")
    void salinityIsPpt() {
        // 저장·계산의 정본이 ppt 다(SalinityUnits). psu 를 그대로 쓰면 모델이 다른 축으로
        // 읽고도 수치가 비슷해 티가 나지 않는다. 2026-08-03 관제탑 확정.
        assertThat(SensorType.SALINITY.unitSymbol()).isEqualTo("psu");   // 원본은 그대로 두고
        assertThat(PromptUnits.unitOf(SensorType.SALINITY)).isEqualTo("ppt");   // 프롬프트에서만 덮는다
    }

    @Test
    @DisplayName("나머지 센서는 표시 기호를 그대로 쓴다")
    void otherSensorsKeepTheirSymbol() {
        assertThat(PromptUnits.unitOf(SensorType.TEMPERATURE)).isEqualTo("℃");
        assertThat(PromptUnits.unitOf(SensorType.WATER_LEVEL)).isEqualTo("%");
    }

    @Test
    @DisplayName("단위가 없는 값은 빈 문자열이다 — null 이면 문장이 \"8.1null\" 이 된다")
    void unitlessSensorsGiveEmptyString() {
        assertThat(PromptUnits.unitOf(SensorType.PH)).isEmpty();
        assertThat(PromptUnits.unitOf(SensorType.AMMONIA)).isEmpty();
        assertThat(PromptUnits.unitOf(null)).isEmpty();
    }

    @Test
    @DisplayName("센서 이름은 SensorType 이 정한다 — 여기서 다시 짓지 않는다")
    void labelComesFromSensorType() {
        assertThat(PromptUnits.labelOf(SensorType.TEMPERATURE))
                .isEqualTo(SensorType.TEMPERATURE.label());
        assertThat(PromptUnits.labelOf(null)).isEmpty();
    }

    @Test
    @DisplayName("자리수를 센서마다 고정한다 — 26.5000 을 그대로 주면 없는 정밀도를 지어낸다")
    void fixesScalePerSensor() {
        BigDecimal raw = new BigDecimal("26.5000");

        assertThat(PromptUnits.number(raw, SensorType.TEMPERATURE)).isEqualTo("26.5");
        assertThat(PromptUnits.number(raw, SensorType.WATER_LEVEL)).isEqualTo("27");   // scale 0
        assertThat(PromptUnits.number(null, SensorType.TEMPERATURE)).isNull();
    }

    @Test
    @DisplayName("값이 없으면 \"알 수 없음\" 이다 — 빈칸으로 두면 모델이 상상해서 채운다")
    void missingValueIsSpelledOut() {
        assertThat(PromptUnits.withUnit(null, "℃")).isEqualTo("알 수 없음");
        assertThat(PromptUnits.withUnit("  ", "℃")).isEqualTo("알 수 없음");
        assertThat(PromptUnits.withUnit("26.5", "℃")).isEqualTo("26.5 ℃");
        assertThat(PromptUnits.withUnit("8.1", "")).isEqualTo("8.1");
    }
}
