package com.smartfishtank.actuator.mqtt;

import com.smartfishtank.control.entity.ActuatorType;

import java.util.List;
import java.util.Map;

/**
 * 하드웨어 자동제어 장치 상태 토픽.
 *
 * <h2>🔴 왜 {@code MqttTopics} 가 아니라 여기인가</h2>
 *
 * {@code com.smartfishtank.mqtt} 패키지는 S15P11E205-195(급여) 세션 소유다. 같은 파일을 동시에
 * 고치면 정면 충돌하므로, 이 티켓이 필요한 토픽은 <b>이 패키지 안에서 완결</b>한다.
 * -195 가 머지된 뒤 {@code MqttTopics} 로 옮기는 것은 통합 담당이 한 번에 처리한다
 * (그때 이 클래스는 사라지고 호출부 두 곳만 바뀐다).
 *
 * <h2>실측 근거 — 이 세 줄은 추측이 아니다</h2>
 *
 * <pre>
 * smartFishTank_HW/topics.py:5,8-10
 *   ROOT              = "smartfishtank/%s" % config.AQUARIUM_ID   # config.py:14 → "e205"
 *   DEVICE_COOLER     = ROOT + "/device/cooler"
 *   DEVICE_AIR        = ROOT + "/device/air"
 *   DEVICE_WATER_PUMP = ROOT + "/device/water-pump"
 *
 * smartFishTank_HW/auto_control_runtime.py:126-144
 *   payload = {"state": "ON" if enabled else "OFF"}
 *   publish_json(topic, payload, qos=1, retain=True)
 * </pre>
 *
 * <p><b>{@code water-pump} 는 하이픈이다.</b> HW 내부 키는 {@code waterPump}(카멜)이고 토픽만
 * 하이픈이라 특히 틀리기 쉽다. {@code water_pump}·{@code waterPump} 로 쓰면 아무 신호 없이 무반응이다.
 *
 * <h2>⚠️ 토픽이 틀려도 아무도 알려주지 않는다</h2>
 *
 * 브로커는 계약에 없는 토픽도 구독을 허가한 뒤 전달 시점에 조용히 거른다
 * (실측 기록: {@code MqttTopics} 클래스 주석). 컴파일도 실행도 브로커도 신호를 주지 않고,
 * 증상은 "구독 로그는 찍히는데 메시지가 안 옴" 하나뿐이다.
 * 방어선은 {@code ActuatorTopicsTest} 의 <b>완전 리터럴 고정</b>과 로컬 왕복 테스트뿐이다.
 */
public final class ActuatorTopics {

    /**
     * 토픽 → 장치 종류.
     *
     * <p>키를 {@code BASE + "/device/cooler"} 처럼 조립하지 않고 <b>완전한 리터럴</b>로 쓴다.
     * 조립하면 테스트가 같은 재료로 검증하게 되어 오타를 그대로 복사할 뿐이다.
     */
    private static final Map<String, ActuatorType> BY_TOPIC = Map.of(
            "smartfishtank/e205/device/cooler", ActuatorType.COOLING_FAN,
            "smartfishtank/e205/device/air", ActuatorType.AIR_PUMP,
            "smartfishtank/e205/device/water-pump", ActuatorType.WATER_PUMP);

    private ActuatorTopics() {
    }

    /**
     * 구독해야 할 토픽 전체. 배선 담당이 이 목록을 그대로 구독 목록에 넣으면 된다.
     *
     * <p>QoS 는 <b>1 로 구독</b>한다. 실제 전달 QoS 는 {@code min(발행, 구독)} 이라
     * 0 으로 구독하면 브로커가 조용히 깎는다. 구독 QoS 는 "받아들일 수 있는 최대치" 다.
     */
    public static List<String> deviceStateTopics() {
        return List.copyOf(BY_TOPIC.keySet());
    }

    /**
     * 이 토픽이 장치 상태 토픽인가. 배선의 {@code else if} 조건이 이것 하나면 된다.
     *
     * <p>🔴 {@code null} 검사를 지우지 마라. {@link Map#of} 가 만드는 불변 맵은
     * {@code containsKey(null)}·{@code get(null)} 에서 <b>NullPointerException 을 던진다</b>
     * (HashMap 과 다르다 — {@code false}/{@code null} 을 돌려주지 않는다).
     * 그 예외가 Paho 콜백 밖으로 나가면 클라이언트가 연결을 끊고 그 뒤로 아무 메시지도 오지 않는다.
     */
    public static boolean isDeviceState(String topic) {
        return topic != null && BY_TOPIC.containsKey(topic);
    }

    /**
     * 토픽이 가리키는 장치. 계약에 없는 토픽이면 {@code null}.
     *
     * <p>{@code null} 을 돌려주고 예외를 던지지 않는 이유 — 이 메서드는 Paho 수신 스레드에서
     * 불린다. 거기서 던진 예외가 콜백 밖으로 나가면 클라이언트가 연결을 끊고
     * 그 뒤로 <b>아무 메시지도 들어오지 않는다.</b> 판단은 호출자가 로그와 함께 한다.
     */
    public static ActuatorType resolve(String topic) {
        if (topic == null) {
            return null;   // Map.of 의 get(null) 은 NPE 다. isDeviceState 주석 참조
        }
        return BY_TOPIC.get(topic);
    }
}
