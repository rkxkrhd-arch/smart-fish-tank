package com.smartfishtank.tanksetting;

import jakarta.validation.constraints.NotNull;

/**
 * 자동제어 ON/OFF. <b>DB·API 의 모양이다 — MQTT 페이로드가 아니다.</b>
 *
 * <h2>🔴 축이 넷에서 셋으로 줄었다 (S15P11E205-249)</h2>
 *
 * <p>{@code ph} 와 {@code ammonia} 를 {@link #phAmmonia} 하나로 합쳤다.
 * 펌웨어에서 두 축이 <b>같은 장치</b>를 움직이기 때문이다.
 *
 * <pre>
 * smartFishTank_HW/auto_control.py:73    "air": {"ph": False, "ammonia": False}
 * smartFishTank_HW/auto_control.py:137   "air": any(self.requests["air"].values())
 * </pre>
 *
 * <p>{@code any()} 라 <b>OR</b> 다. {@code ph} 를 꺼도 {@code ammonia} 가 켜져 있으면
 * 에어펌프는 계속 돈다. 두 값을 독립으로 노출하는 것은 <b>화면이 지킬 수 없는 약속</b>이었다.
 *
 * <h2>🔴 MQTT 는 여전히 네 키다 — 여기서 갈라진다</h2>
 *
 * <p>{@code control_config.py:129} 가 {@code CONTROL_KEYS}
 * ({@code temperature}·{@code ph}·{@code ammonia}·{@code waterLevel}) 밖의 키를 만나면
 * {@code ValueError} 로 <b>메시지 전체를 버린다.</b> {@code phAmmonia} 를 그대로 보낼 수 없다.
 *
 * <p>{@link ControlConfigMessage} 가 발행 직전에 두 키로 펼친다 — <b>하드웨어 변경 0</b>이다.
 *
 * <p>그래서 <b>조회 응답과 MQTT 페이로드의 모양이 의도적으로 다르다.</b>
 * 이전에는 이 record 하나를 양쪽에 썼다. 한쪽을 고칠 때 다른 쪽을 따라 고치지 않도록
 * {@link ControlConfigMessage} 에 같은 설명을 남겨 두었다.
 *
 * <h2>{@code boolean} 이 아니라 {@code Boolean} 인 이유</h2>
 *
 * <p>primitive 로 두면 JSON 에서 키가 <b>빠진 요청이 400 이 아니라 {@code false} 로 저장된다.</b>
 * ({@code @NotNull} 은 primitive 에 걸어도 무의미하다 — 절대 null 이 아니다.)
 * 자동제어를 켜 둔 사용자가 키 하나 빠진 요청을 보내면 그 기능이 <b>조용히 꺼진다.</b>
 * 수온 제어에서 이건 사고다. boxed 타입이어야 "미지정" 과 "꺼짐" 이 구분된다.
 *
 * <p>PUT 은 전체 교체라 세 키가 모두 필요하다. 일부만 보내는 것은 PATCH 의 의미인데,
 * 그러면 {@code false} 와 "안 보냄" 이 구분되지 않아 위와 같은 사고가 다시 열린다.
 *
 * <p><b>알아 둘 불일치</b> — Jackson 은 {@code 1} 이나 {@code "true"} 를 {@code Boolean.TRUE} 로
 * 강제 변환하지만 {@code control_config.py} 의 {@code _boolean()} 은 거부한다.
 * 즉 백엔드가 하드웨어보다 느슨하다. 막으려면 ObjectMapper 전역 설정을 건드려야 해서
 * 이 티켓 범위를 넘는다 — 기록만 남긴다.
 */
public record AutoControlSettings(

        @NotNull(message = "temperature 는 필수입니다.")
        Boolean temperature,

        /**
         * pH·암모니아 자동제어. 둘이 같은 장치(에어펌프)를 쓰므로 한 값이다.
         *
         * <p>이름에 두 축을 다 남긴 이유 — 화면이 사용자에게 무엇이 켜지는지 설명해야 한다.
         * {@code airPump} 로 두면 "장치가 아니라 센서 축" 이라는 계약이 깨지고,
         * {@code ph} 로 두면 암모니아 판정이 사라진 것처럼 보인다.
         */
        @NotNull(message = "phAmmonia 는 필수입니다.")
        Boolean phAmmonia,

        @NotNull(message = "waterLevel 은 필수입니다.")
        Boolean waterLevel
) {

    /**
     * 설정 행이 없는 어항의 기본값 — 전부 꺼짐.
     *
     * <p>{@code control_config.py} 의 {@code DEFAULT_AUTO_CONTROL}("Safe first boot") 과
     * 마이그레이션 컬럼 기본값과 같은 값이다.
     * 세 곳이 같은 규칙("설정한 적 없음 = 꺼짐")을 말해야 한다.
     */
    public static AutoControlSettings allOff() {
        return new AutoControlSettings(false, false, false);
    }
}
