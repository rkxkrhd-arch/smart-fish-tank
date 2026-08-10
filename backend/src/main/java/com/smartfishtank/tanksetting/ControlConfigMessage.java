package com.smartfishtank.tanksetting;

/**
 * {@code control/config} MQTT 페이로드. <b>이 모양은 하드웨어가 고정했다.</b>
 *
 * <pre>
 * {"autoControl":{"temperature":true,"ph":true,"ammonia":true,"waterLevel":true}}
 * </pre>
 *
 * <h2>🔴 왜 {@link AutoControlSettings} 를 그대로 안 쓰나</h2>
 *
 * <p>{@code S15P11E205-249} 에서 DB·API 의 {@code ph}·{@code ammonia} 를
 * {@code phAmmonia} 하나로 합쳤다. 두 축이 같은 장치(에어펌프)를 움직여
 * 독립 제어가 의미가 없었기 때문이다({@code auto_control.py:137} 의 {@code any()}).
 *
 * <p>그런데 <b>펌웨어는 여전히 네 키를 요구한다.</b>
 *
 * <pre>
 * control_config.py:24   CONTROL_KEYS = ("temperature", "ph", "ammonia", "waterLevel")
 * control_config.py:129  unknown = set(source) - set(CONTROL_KEYS)
 *                        if unknown: raise ValueError(...)
 * </pre>
 *
 * <p>{@code phAmmonia} 를 보내면 <b>메시지 전체가 폐기된다.</b> 그래서 발행 직전에
 * {@link #of(AutoControlSettings)} 가 한 값을 두 키로 펼친다.
 * <b>하드웨어를 한 줄도 고치지 않는다.</b>
 *
 * <p>동작이 동일한 이유 — 펌웨어가 {@code air = any(ph, ammonia)} 로 계산한다.
 * 두 값이 항상 같으면 {@code any()} 결과가 그 값 그대로다.
 *
 * <h2>이 record 에 필드를 추가하지 마라</h2>
 *
 * <p>{@code control_config.py:116-122} 가 최상위에 {@code autoControl} 외의 키가 있으면
 * 역시 {@code ValueError} 다. 조회 응답({@link TankSettingResponse})에 무엇을 더해도
 * 여기는 따라오지 않아야 한다 — <b>두 모양이 갈라진 것이 의도다.</b>
 *
 * <h2>🔴 값은 반드시 JSON boolean 이어야 한다</h2>
 *
 * <p>{@code control_config.py:105-108} 의 {@code _boolean()} 이 {@code true}/{@code false}
 * 외의 값을 거부한다. {@code null} 하나로 메시지가 통째로 버려진다.
 * primitive {@code boolean} 으로 선언해 Jackson 이 {@code null} 을 쓸 수 없게 한다 —
 * {@link AutoControlSettings} 쪽 {@code @NotNull} 이 API 경계를 막고, 이 타입이 발행 경계를 막는다.
 */
public record ControlConfigMessage(AutoControl autoControl) {

    /** 펌웨어가 읽는 네 키. 이름·개수를 바꾸면 하드웨어가 메시지를 버린다. */
    public record AutoControl(boolean temperature,
                              boolean ph,
                              boolean ammonia,
                              boolean waterLevel) {
    }

    /**
     * DB·API 의 세 축을 펌웨어의 네 키로 펼친다.
     *
     * @param settings {@code null} 이면 안 된다 — 호출자가 저장 성공 직후에만 부른다
     */
    public static ControlConfigMessage of(AutoControlSettings settings) {
        boolean airAxis = Boolean.TRUE.equals(settings.phAmmonia());

        return new ControlConfigMessage(new AutoControl(
                Boolean.TRUE.equals(settings.temperature()),
                airAxis,      // ph
                airAxis,      // ammonia — 같은 값을 넣는다. 펌웨어가 OR 로 합친다
                Boolean.TRUE.equals(settings.waterLevel())));
    }
}
