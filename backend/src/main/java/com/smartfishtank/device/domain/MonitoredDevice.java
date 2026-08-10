package com.smartfishtank.device.domain;

/**
 * 생존을 감시하는 기기. <b>둘은 근거 컬럼도 임계도 다르다 — 하나로 합칠 수 없다.</b>
 *
 * <pre>
 *          발행 토픽                근거                        값을 찍는 주체
 * PICO     .../telemetry (5초)     sensor_reading.received_at  <b>서버</b>
 * JETSON   .../heartbeat (30초)    device.last_seen_at         Jetson 자신
 * </pre>
 *
 * <p>🔴 <b>Pico 는 {@code device} 테이블에 행이 없다.</b> {@code device_type} ENUM 에
 * {@code 'RPI5'} 자리는 있지만 시드된 행은 {@code JETSON} 하나뿐이고({@code V20260730_1}),
 * heartbeat 를 발행하는 것도 Jetson 뿐이다. 그래서 Pico 생존을 {@code last_seen_at} 으로 재면
 * <b>영원히 "한 번도 살아 있던 적 없음"</b> 이 된다. 반대로 Jetson 은 센서값을 발행하지 않으므로
 * {@code sensor_reading} 으로 잴 수 없다.
 *
 * <p>{@code device_type} ENUM 의 {@code RPI5} 와 이름이 다른 것은 의도다 —
 * 실제 하드웨어는 Raspberry Pi Pico 이고 {@code RPI5} 는 계약이 잡아둔 자리표시자다.
 * 나중에 Pico 가 heartbeat 토픽을 쓰게 되면 {@code deviceType='RPI5'} 로 들어온다
 * ({@code MqttTopics.heartbeat()} javadoc).
 */
public enum MonitoredDevice {

    /** 센서 모듈. 이게 죽으면 <b>수질 감시 전체가 죽는다.</b> */
    PICO("센서 모듈"),

    /** 카메라 모듈(AI 비전). */
    JETSON("카메라 모듈");

    private final String label;

    MonitoredDevice(String label) {
        this.label = label;
    }

    /**
     * 알림 문구에 쓰는 한국어 이름.
     *
     * <p>기기 코드명({@code PICO} · {@code JETSON})을 사용자에게 보여주지 않는다 —
     * 사용자는 어항에 뭐가 붙어 있는지 모르고, 알아야 할 이유도 없다.
     */
    public String label() {
        return label;
    }
}
