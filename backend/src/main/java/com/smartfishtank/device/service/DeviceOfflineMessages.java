package com.smartfishtank.device.service;

import com.smartfishtank.device.domain.MonitoredDevice;
import com.smartfishtank.notification.dto.AlertMessage;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 기기 연결 알림 문구.
 *
 * <p>{@code AlertMessageFactory} 를 고치지 않고 새로 둔 이유 — 그 파일은 {@code -189} · {@code -190}
 * 이 동시에 작업 중인 {@code notification} 패키지에 있다. 문구 두 종류를 위해 공유 파일을
 * 건드릴 이유가 없다. 반환 타입만 {@link AlertMessage} 로 맞춰 호출부가 기존 흐름과 같아진다.
 *
 * <h2>기기 코드명을 사용자에게 보여주지 않는다</h2>
 *
 * {@code PICO} · {@code JETSON} 은 우리 어휘다. 사용자는 어항에 무엇이 붙어 있는지 모르고
 * 알아야 할 이유도 없다. {@link MonitoredDevice#label()} 의 한국어 이름을 쓴다.
 *
 * <h2>문구가 실행마다 뒤바뀌지 않는다</h2>
 *
 * 호출자가 {@code EnumSet} 을 넘기므로 순회 순서가 enum 선언 순서({@code PICO} → {@code JETSON})다.
 * {@code HashSet} 이었다면 같은 상황에서 "센서·카메라" 와 "카메라·센서" 가 번갈아 나올 수 있고,
 * 그건 사용자에게 서로 다른 사건처럼 보인다.
 */
public final class DeviceOfflineMessages {

    /** 문구를 잇는 구분자. 쉼표보다 짧아 {@code VARCHAR(255)} 여유에 유리하다. */
    private static final String JOINER = "·";

    private DeviceOfflineMessages() {
    }

    /**
     * 끊김 문구.
     *
     * <p>본문이 <b>사용자가 할 수 있는 행동</b>으로 끝난다. 원인이 네트워크·전원·배선이라
     * 앱에서 할 수 있는 일이 없고, "확인해 주세요" 없이 사실만 던지면 사용자는 무엇을 해야
     * 할지 모른 채 불안해한다.
     */
    public static AlertMessage offline(Set<MonitoredDevice> devices) {
        return new AlertMessage(
                "기기 연결 끊김",
                labels(devices) + "이 응답하지 않습니다. 기기 전원과 와이파이 연결을 확인해 주세요.");
    }

    /**
     * 복구 문구.
     *
     * <p>끊김 알림이 실제로 나간 사건에만 붙는다. 그래서 "무슨 소리지" 가 되지 않는다 —
     * 사용자는 방금 전에 끊김 알림을 받았다.
     */
    public static AlertMessage recovered(Set<MonitoredDevice> devices) {
        return new AlertMessage(
                "기기 연결 복구",
                labels(devices) + "이 다시 연결되었습니다.");
    }

    /**
     * {@code "센서 모듈"} · {@code "센서 모듈·카메라 모듈"}.
     *
     * <p>조사를 {@code 이/가} 로 분기하지 않는다. 두 라벨이 모두 받침으로 끝나("모듈")
     * {@code "이"} 하나로 항상 맞는다. 라벨을 추가할 때 받침이 없는 이름을 쓰면
     * 이 가정이 깨지므로 {@link MonitoredDevice} 쪽에 함께 확인할 것.
     */
    private static String labels(Set<MonitoredDevice> devices) {
        return devices.stream()
                .map(MonitoredDevice::label)
                .collect(Collectors.joining(JOINER));
    }
}
