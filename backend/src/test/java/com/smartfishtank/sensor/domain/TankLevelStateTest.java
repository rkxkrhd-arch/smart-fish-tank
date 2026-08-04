package com.smartfishtank.sensor.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 접점 두 개의 조합 판정.
 *
 * <p>운영 서버는 27시간째 무수신이고 수위가 {@code SENSOR_FAULT} 다. 입력이 없어도
 * 조합은 네 가지뿐이라 픽스처로 전수 검증할 수 있다.
 *
 * <p>파라미터 이름을 {@code lowerSubmerged}·{@code upperSubmerged} 로 쓴다.
 * payload 의 {@code tankNormal}·{@code tankAbnormal} 을 그대로 쓰면 "normal 이 참인데
 * 상태가 OVERFILL" 같은 읽기 어려운 문장이 나온다 — 이름이 위치가 아니라 해석을 담고 있어서다.
 */
class TankLevelStateTest {

    @ParameterizedTest(name = "아래={0} 위={1} → {2}")
    @DisplayName("접점 조합 네 가지를 전수 판정한다")
    @CsvSource({
            // 아래(tankNormal) · 위(tankAbnormal) · 기대 상태
            "true,  true,  OVERFILL",   // 위 접점까지 잠김 = 과수위
            "true,  false, NORMAL",     // 두 접점 사이 = 정상 구간
            "false, false, LOW",        // 아래도 노출 = 증발 진행
            "false, true,  FAULT",      // 위는 잠겼는데 아래가 노출 = 물리적으로 불가능
    })
    void classifiesAllFourCombinations(boolean lower, boolean upper, TankLevelState expected) {
        assertThat(TankLevelState.of(lower, upper)).isEqualTo(expected);
    }

    @Test
    @DisplayName("위만 잠긴 조합은 물리적으로 불가능해 센서 고장으로 본다")
    void upperSubmergedWhileLowerExposedIsImpossible() {
        // 물이 줄면 중력 때문에 위쪽이 먼저 노출된다. 아래가 마른 채로 위가 잠길 수는 없다.
        assertThat(TankLevelState.of(false, true)).isEqualTo(TankLevelState.FAULT);
    }

    @Test
    @DisplayName("고장 상태로는 염도를 산출하지 않는다")
    void faultIsNotUsableForSalinity() {
        assertThat(TankLevelState.FAULT.usableForSalinity()).isFalse();
    }

    @Test
    @DisplayName("고장이 아닌 세 상태로는 염도를 산출한다")
    void threeValidStatesAreUsable() {
        assertThat(TankLevelState.OVERFILL.usableForSalinity()).isTrue();
        assertThat(TankLevelState.NORMAL.usableForSalinity()).isTrue();
        assertThat(TankLevelState.LOW.usableForSalinity()).isTrue();
    }

    @Test
    @DisplayName("두 접점이 잠긴 상태는 고장이 아니라 과수위다")
    void bothSubmergedIsOverfillNotFault() {
        // 🔴 회귀 방지 — TelemetryMapper.tankWaterRow 는 이 조합을 SENSOR_FAULT 로 저장한다.
        //    HW 펌웨어(auto_control.py:344-356)는 이때 배수 펌프를 돌린다. 즉 정상 동작하는
        //    과수위 상태다. 염도 산출이 그 오류를 물려받지 않는다는 것을 여기서 못 박는다.
        assertThat(TankLevelState.of(true, true)).isEqualTo(TankLevelState.OVERFILL);
    }
}
