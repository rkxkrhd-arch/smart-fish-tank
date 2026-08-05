package com.smartfishtank.mqtt;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 토픽 오타 검출용 — <b>이 테스트가 유일한 방어선이다.</b>
 *
 * <p>실측(mosquitto 2.1.2) 결과 브로커는 계약에 없는 토픽도 구독을 허가(SUBACK 0)한 뒤
 * 전달 시점에 조용히 거르고, 발행은 그냥 버린다. 즉 토픽 문자열이 틀려도
 * <b>컴파일·실행·브로커 어디에서도 신호가 없다.</b> 증상은 "로그는 정상인데 메시지가 안 옴" 하나뿐이다.
 *
 * <p>기대값은 반드시 <b>완전한 리터럴</b>로 쓴다. {@code BASE + "/telemetry"} 처럼 같은 재료로
 * 검증하면 프로덕션 코드의 버그를 그대로 복사할 뿐이라 아무것도 잡지 못한다.
 */
class MqttTopicsTest {

    private static final String NAMESPACE = "smartfishtank/e205/";

    /**
     * 계약 v2.0 실사용 토픽 수.
     *
     * <p>13 → 15 (2026-07-30, {@code S15P11E205-142}·{@code -143}): Jetson 의 {@code ai}·{@code heartbeat}
     * 를 추가했다. BE 가 <b>발행</b>하지 않는다는 이유로 빠져 있었지만 <b>구독은 한다</b> —
     * 구독 토픽도 오타가 나면 똑같이 조용히 실패하므로 고정 대상이다.
     *
     * <p>15 → 14 (2026-08-05, {@code S15P11E205-257}): {@code status/feeder} 를 제거했다.
     * 펌웨어가 더 이상 발행하지 않는데 브로커에 남은 옛 retained 메시지 때문에
     * 급여기 상태가 {@code UNKNOWN} 으로 굳었다({@code MqttTopics} 주석 참조).
     */
    private static final int CONTRACT_TOPIC_COUNT = 14;

    @Test
    @DisplayName("토픽 계약 문자열 고정 — 완전 리터럴 대조")
    void 토픽_계약_문자열_고정() {
        // 하나가 틀려도 나머지를 마저 보고해야 한다.
        // 일반 assertThat 은 첫 실패에서 멈춰, 여러 개가 동시에 깨졌을 때 한 번에 한 개씩만 보인다.
        SoftAssertions.assertSoftly(softly -> {

            // ── Pico → BE (BE 는 구독) ──
            softly.assertThat(MqttTopics.telemetry())
                    .as("센서값 QoS0")
                    .isEqualTo("smartfishtank/e205/telemetry");

            softly.assertThat(MqttTopics.state())
                    .as("출력·기능·자동제어 상태 retain")
                    .isEqualTo("smartfishtank/e205/state");

            softly.assertThat(MqttTopics.statusConnection())
                    .as("Pico 생존 여부(LWT) retain")
                    .isEqualTo("smartfishtank/e205/status/connection");

            // status/feeder 는 없다 — S15P11E205-257 에서 제거했다(MqttTopics 주석 참조).
            // 여기에 다시 추가하려거든 그 주석부터 읽을 것.

            softly.assertThat(MqttTopics.ack())
                    .as("일반 명령·설정 처리 결과")
                    .isEqualTo("smartfishtank/e205/ack");

            softly.assertThat(MqttTopics.commandResult())
                    .as("급여 명령 최종 결과")
                    .isEqualTo("smartfishtank/e205/commands/result");

            // ── Jetson(AI) → BE (BE 는 구독) ──
            softly.assertThat(MqttTopics.ai())
                    .as("비전 분석 결과 5초 주기")
                    .isEqualTo("smartfishtank/e205/ai");

            softly.assertThat(MqttTopics.heartbeat())
                    .as("Jetson 생존 신호 30초 주기 — retain 아님")
                    .isEqualTo("smartfishtank/e205/heartbeat");

            // ── BE → Pico (BE 는 발행) ──
            softly.assertThat(MqttTopics.feederCommand())
                    .as("수동 급여 — retain 금지(유령 급여 방지)")
                    .isEqualTo("smartfishtank/e205/commands/feeder");

            softly.assertThat(MqttTopics.commandAirDevice())
                    .as("에어펌프 수동 제어")
                    .isEqualTo("smartfishtank/e205/commands/device/air");

            softly.assertThat(MqttTopics.commandWaterDevice())
                    .as("물펌프 수동 제어")
                    .isEqualTo("smartfishtank/e205/commands/device/water");

            softly.assertThat(MqttTopics.commandCoolerDevice())
                    .as("쿨러 수동 제어")
                    .isEqualTo("smartfishtank/e205/commands/device/cooler");

            softly.assertThat(MqttTopics.commandEmergencyStop())
                    .as("긴급정지 — 하이픈 표기 주의")
                    .isEqualTo("smartfishtank/e205/commands/emergency-stop");

            softly.assertThat(MqttTopics.feederSchedules())
                    .as("급여 예약 전체 목록 retain")
                    .isEqualTo("smartfishtank/e205/config/feeder/schedules");

            softly.assertThat(MqttTopics.controlConfig())
                    .as("어종별 임계값 retain")
                    .isEqualTo("smartfishtank/e205/control/config");
        });
    }

    /**
     * 위 리터럴 대조가 못 잡는 것을 잡는다 — <b>나중에 추가될 토픽.</b>
     *
     * <p>{@code BASE + "telemetry"}(슬래시 누락) 같은 실수는 문법적으로 유효한 토픽을 만들어내므로
     * 어디서도 안 걸린다. 리터럴 대조는 "내가 검증을 추가한 토픽"만 지켜주지,
     * 누가 새로 붙이고 검증을 빼먹은 토픽은 못 지킨다. 이 테스트가 그 구멍을 막는다.
     */
    @Test
    @DisplayName("모든 토픽은 네임스페이스 접두어로 시작한다 — 슬래시 누락 방어")
    void 모든_토픽은_네임스페이스_접두어를_갖는다() throws Exception {
        List<String> topics = new ArrayList<>();

        for (Method m : MqttTopics.class.getDeclaredMethods()) {
            // 커버리지 도구가 끼워 넣는 합성 메서드($jacocoInit 등)를 제외한다.
            if (m.isSynthetic()) continue;
            if (!Modifier.isPublic(m.getModifiers()) || !Modifier.isStatic(m.getModifiers())) continue;
            if (m.getReturnType() != String.class || m.getParameterCount() != 0) continue;

            String topic = (String) m.invoke(null);
            topics.add(topic);

            assertThat(topic)
                    .as("%s() 가 만든 토픽", m.getName())
                    .startsWith(NAMESPACE)
                    // MQTT 와일드카드는 ACL 전용 표현이다. 발행·구독은 언제나 구체 토픽으로 한다.
                    .doesNotContain("#", "+")
                    // 슬래시가 겹치면 빈 레벨이 생겨 다른 토픽이 된다.
                    .doesNotContain("//")
                    .isEqualTo(topic.trim());
        }

        // 토픽을 추가하면 이 숫자가 어긋나 테스트가 깨진다.
        // 리터럴 대조(위 테스트)도 같이 추가하라는 신호다.
        assertThat(topics)
                .as("계약 v2.0 실사용 토픽 수")
                .hasSize(CONTRACT_TOPIC_COUNT)
                .doesNotHaveDuplicates();
    }

    /**
     * 계약 v2.0 에서 사용하지 않기로 한 토픽이 코드에 새어 들어오는 것을 막는다.
     *
     * <p>ACL 에 없으므로 조용히 실패한다. 그런데 코드에 있으면 누군가 쓴다.
     */
    @Test
    @DisplayName("제외하기로 한 토픽이 코드에 없다")
    void 제외된_토픽은_존재하지_않는다() throws Exception {
        List<String> excluded = List.of("snapshot", "alerts/active", "event", "config/calibration");

        for (Method m : MqttTopics.class.getDeclaredMethods()) {
            if (m.isSynthetic()) continue;
            if (!Modifier.isPublic(m.getModifiers()) || !Modifier.isStatic(m.getModifiers())) continue;
            if (m.getReturnType() != String.class || m.getParameterCount() != 0) continue;

            String topic = (String) m.invoke(null);
            assertThat(excluded)
                    .as("%s() → %s : 계약 v2.0 에서 제외된 토픽이다", m.getName(), topic)
                    .noneMatch(gone -> topic.endsWith("/" + gone));
        }
    }
}
