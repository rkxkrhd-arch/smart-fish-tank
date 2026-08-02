package com.smartfishtank.tanksetting;

import jakarta.validation.constraints.NotNull;

/**
 * 센서별 자동제어 ON/OFF. 요청·응답이 같은 모양이라 하나를 공용으로 쓴다.
 *
 * <p><b>⚠️ 이 네 이름은 하드웨어 펌웨어가 고정한 값이다. 바꾸지 마라.</b>
 * 정본은 {@code smartFishTank_HW/control_config.py} 의 {@code CONTROL_KEYS} 이고,
 * 그 파일은 모르는 키가 오면 조용히 무시하지 않고 {@code ValueError} 를 던진다.
 *
 * <p><b>{@code boolean} 이 아니라 {@code Boolean} 인 이유 — 이게 이 클래스의 핵심이다.</b>
 * primitive 로 두면 JSON 에서 키가 <b>빠진 요청이 400 이 아니라 {@code false} 로 저장된다.</b>
 * ({@code @NotNull} 은 primitive 에 걸어도 무의미하다 — 절대 null 이 아니다.)
 * 자동제어를 켜 둔 사용자가 키 하나 빠진 요청을 보내면 그 기능이 <b>조용히 꺼진다.</b>
 * 수온 제어에서 이건 사고다. boxed 타입이어야 "미지정" 과 "꺼짐" 이 구분된다.
 *
 * <p>PUT 은 전체 교체라 네 키가 모두 필요하다. 일부만 보내는 것은 PATCH 의 의미인데,
 * 그러면 {@code false} 와 "안 보냄" 이 구분되지 않아 위와 같은 사고가 다시 열린다.
 *
 * <p><b>알아 둘 불일치</b> — Jackson 은 {@code 1} 이나 {@code "true"} 를 {@code Boolean.TRUE} 로
 * 강제 변환하지만 {@code control_config.py} 의 {@code _boolean()} 은 거부한다.
 * 즉 백엔드가 하드웨어보다 느슨하다. 지금은 발행을 하지 않아 무해하다
 * ({@link TankSettingPublisher} 참조). 막으려면 ObjectMapper 전역 설정을 건드려야 해서
 * 이 MR 범위를 넘는다 — 기록만 남긴다.
 */
public record AutoControlSettings(

        @NotNull(message = "temperature 는 필수입니다.")
        Boolean temperature,

        @NotNull(message = "ph 는 필수입니다.")
        Boolean ph,

        @NotNull(message = "ammonia 는 필수입니다.")
        Boolean ammonia,

        @NotNull(message = "waterLevel 은 필수입니다.")
        Boolean waterLevel
) {

    /**
     * 설정 행이 없는 어항의 기본값 — 넷 다 꺼짐.
     *
     * <p>{@code control_config.py} 의 {@code DEFAULT_AUTO_CONTROL}("Safe first boot") 과
     * 마이그레이션 {@code V20260802_229} 의 컬럼 기본값과 같은 값이다.
     * 세 곳이 같은 규칙("설정한 적 없음 = 꺼짐")을 말해야 한다.
     */
    public static AutoControlSettings allOff() {
        return new AutoControlSettings(false, false, false, false);
    }
}
