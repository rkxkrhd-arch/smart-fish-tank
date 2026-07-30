package com.smartfishtank.sensor;

import com.smartfishtank.sensor.entity.AmmoniaLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 암모니아 등급 파싱·서수 매핑.
 *
 * <p>TCS34725 는 색을 비교해 <b>등급만</b> 판정한다. 계약상 값은 4개다:
 * {@code SAFE}(&lt;0.02ppm) · {@code ALERT}(0.05) · {@code ALARM}(0.2) · {@code TOXIC}(0.5).
 *
 * <p>ppm 은 그 등급이 대응하는 <b>기준 농도</b>지 측정값이 아니다. 그래서 DB 의
 * {@code value} 에는 ppm 이 아니라 <b>서수</b>를 넣는다 — ppm 을 넣으면 없는 정밀도를
 * 지어내는 것이고 {@code sensor_reading_1m} 의 avg 가 물리적 의미를 잃는다.
 */
class AmmoniaLevelTest {

    @ParameterizedTest(name = "{0} → 서수 {1}")
    @CsvSource({
            "SAFE,  0",
            "ALERT, 1",
            "ALARM, 2",
            "TOXIC, 3"
    })
    @DisplayName("등급마다 서수가 고정되어 있다")
    void 등급별_서수(String raw, int expected) {
        assertThat(AmmoniaLevel.parse(raw))
                .isPresent()
                .get()
                .extracting(AmmoniaLevel::level)
                .isEqualTo(expected);
    }

    @Test
    @DisplayName("서수는 위험도 순서다 — 정렬·비교에 쓸 수 있어야 한다")
    void 서수는_위험도_오름차순() {
        assertThat(AmmoniaLevel.SAFE.level())
                .isLessThan(AmmoniaLevel.ALERT.level());
        assertThat(AmmoniaLevel.ALERT.level())
                .isLessThan(AmmoniaLevel.ALARM.level());
        assertThat(AmmoniaLevel.ALARM.level())
                .isLessThan(AmmoniaLevel.TOXIC.level());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CAUTION", "safe", "", "  ", "UNKNOWN", "0"})
    @DisplayName("모르는 값은 예외가 아니라 빈 Optional 이다")
    void 미지값은_예외를_던지지_않는다(String raw) {
        // HW 가 값을 하나 추가했다는 이유로 telemetry 메시지 전체가 유실되면 안 된다.
        // 암모니아 한 종류만 건너뛰고 나머지 센서는 저장되어야 한다.
        assertThat(AmmoniaLevel.parse(raw)).isEmpty();
    }

    @Test
    @DisplayName("null 도 예외 없이 빈 Optional 이다")
    void null_은_빈_Optional() {
        // 센서 고장 시 필드가 null 로 온다(HW 확답). 파서까지 도달할 수 있다.
        assertThat(AmmoniaLevel.parse(null)).isEmpty();
    }

    @Test
    @DisplayName("TOXIC 만 CRITICAL 이다 — 암모니아는 급성 독성이라 어종과 무관하다")
    void 심각도_매핑() {
        // 수온·pH 는 어종 기준(marine_species)으로 판정하지만 암모니아 독성은 어종 불문이다.
        assertThat(AmmoniaLevel.TOXIC.isCritical()).isTrue();
        assertThat(AmmoniaLevel.ALARM.isCritical()).isFalse();
        assertThat(AmmoniaLevel.ALERT.isCritical()).isFalse();
        assertThat(AmmoniaLevel.SAFE.isCritical()).isFalse();
    }

    @Test
    @DisplayName("계약에 정의된 등급은 정확히 4개다")
    void 등급은_4개(){
        // 값이 늘면 이 테스트가 깨진다 → 서수 매핑과 경보 규칙도 같이 손보라는 신호다.
        assertThat(AmmoniaLevel.values()).hasSize(4);
    }

    @Test
    @DisplayName("status 컬럼에 넣을 문자열은 등급명 그대로다")
    void status_문자열(){
        // sensor_reading.status 는 VARCHAR(20). 등급명이 그대로 들어간다.
        Optional<AmmoniaLevel> parsed = AmmoniaLevel.parse("ALARM");
        assertThat(parsed).isPresent();
        assertThat(parsed.get().name()).isEqualTo("ALARM");
    }
}
