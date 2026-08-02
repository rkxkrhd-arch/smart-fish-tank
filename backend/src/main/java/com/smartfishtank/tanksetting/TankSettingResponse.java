package com.smartfishtank.tanksetting;

/**
 * 어항 설정 조회·변경 응답. GET·PUT 이 같은 모양을 준다.
 *
 * <p><b>⛔ 최상위 필드를 추가하지 마라.</b> {@code updatedAt} 이나 {@code tankId} 를 옆에
 * 붙이고 싶어지는 순간이 오는데, {@code control_config.py} 의 {@code _settings_from_payload()}
 * 는 페이로드에 {@code autoControl} 이 있으면 <b>다른 최상위 키가 하나라도 있을 때 예외</b>를
 * 던진다. 지금은 발행을 하지 않아 안 터지지만, ACL 이 열려 이 응답 body 를 그대로
 * retained 발행하는 순간 하드웨어가 죽는다. 그 시점에 이 결정을 기억할 사람은 없다.
 *
 * <p>{@code TankSettingApiTest} 가 "최상위 키는 autoControl 하나뿐" 을 리터럴로 고정한다.
 * {@code MqttTopicsTest} 가 토픽 문자열을 고정하는 것과 같은 이유다.
 */
public record TankSettingResponse(AutoControlSettings autoControl) {

    public static TankSettingResponse of(AutoControlSettings autoControl) {
        return new TankSettingResponse(autoControl);
    }
}
