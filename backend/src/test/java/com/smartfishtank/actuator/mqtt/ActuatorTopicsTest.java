package com.smartfishtank.actuator.mqtt;

import com.smartfishtank.control.entity.ActuatorType;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 토픽 오타 검출용 — <b>이 테스트가 사실상 유일한 방어선이다.</b>
 *
 * <p>브로커는 계약에 없는 토픽도 구독을 허가한 뒤 전달 시점에 조용히 거른다. 즉 문자열이 틀려도
 * 컴파일·실행·브로커 어디에서도 신호가 없고, 증상은 "구독 로그는 찍히는데 메시지가 안 옴" 하나뿐이다.
 *
 * <p>기대값은 반드시 <b>완전한 리터럴</b>로 쓴다. 프로덕션 코드와 같은 재료로 조립해 비교하면
 * 버그를 그대로 복사할 뿐이라 아무것도 잡지 못한다.
 */
class ActuatorTopicsTest {

    @Test
    @DisplayName("장치 상태 토픽 문자열 고정 — 완전 리터럴 대조")
    void 토픽_문자열_고정() {
        // 하나가 틀려도 나머지를 마저 보고해야 한다. 일반 assertThat 은 첫 실패에서 멈춘다.
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(ActuatorTopics.resolve("smartfishtank/e205/device/cooler"))
                    .as("쿨러 → 냉각팬")
                    .isEqualTo(ActuatorType.COOLING_FAN);

            softly.assertThat(ActuatorTopics.resolve("smartfishtank/e205/device/air"))
                    .as("에어펌프")
                    .isEqualTo(ActuatorType.AIR_PUMP);

            // 🔴 하이픈이다. HW 내부 키는 waterPump(카멜)이고 토픽만 하이픈이라 특히 틀리기 쉽다.
            softly.assertThat(ActuatorTopics.resolve("smartfishtank/e205/device/water-pump"))
                    .as("물펌프 — water_pump·waterPump 아님")
                    .isEqualTo(ActuatorType.WATER_PUMP);
        });
    }

    @Test
    @DisplayName("하이픈을 언더스코어·카멜로 잘못 쓴 토픽은 해석되지 않는다")
    void 잘못된_물펌프_표기는_해석되지_않는다() {
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(ActuatorTopics.resolve("smartfishtank/e205/device/water_pump")).isNull();
            softly.assertThat(ActuatorTopics.resolve("smartfishtank/e205/device/waterPump")).isNull();
            softly.assertThat(ActuatorTopics.resolve("smartfishtank/e205/device/water")).isNull();
        });
    }

    @Test
    @DisplayName("구독 목록은 3개이고 모두 네임스페이스 접두어를 갖는다 — 슬래시 누락 방어")
    void 구독_목록_형태() {
        // BASE + "device/..." 처럼 슬래시를 빠뜨리면 문법적으로 유효한 다른 토픽이 만들어져
        // 어디서도 안 걸린다. 접두어 검사가 그 구멍을 막는다.
        assertThat(ActuatorTopics.deviceStateTopics())
                .hasSize(3)
                .doesNotHaveDuplicates()
                .allSatisfy(topic -> assertThat(topic)
                        .startsWith("smartfishtank/e205/device/")
                        // 와일드카드는 ACL 전용 표현이다. 구독은 언제나 구체 토픽으로 한다.
                        .doesNotContain("#", "+")
                        .doesNotContain("//")
                        .isEqualTo(topic.trim()));
    }

    @Test
    @DisplayName("isDeviceState 는 계약에 있는 토픽에만 참이다")
    void 장치_상태_토픽_판별() {
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(ActuatorTopics.isDeviceState("smartfishtank/e205/device/cooler")).isTrue();

            // 배선의 else-if 사슬에서 앞자리를 차지하는 토픽들이다. 여기서 참이 되면 남의 메시지를 삼킨다.
            softly.assertThat(ActuatorTopics.isDeviceState("smartfishtank/e205/telemetry")).isFalse();
            softly.assertThat(ActuatorTopics.isDeviceState("smartfishtank/e205/status/feeder")).isFalse();
            softly.assertThat(ActuatorTopics.isDeviceState("smartfishtank/e205/commands/device/cooler")).isFalse();
            softly.assertThat(ActuatorTopics.isDeviceState(null)).isFalse();
        });
    }
}
