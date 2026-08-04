package com.smartfishtank.actuator.dto;

import com.smartfishtank.tanksetting.AutoControlSettings;
import jakarta.validation.constraints.NotNull;

/**
 * {@code PUT /api/v1/tanks/{tankId}/devices} 요청. <b>장치 어휘로 받는다.</b>
 *
 * <p>화면이 "냉각팬 켜기" 라고 말하는데 API 가 {@code temperature} 를 요구하면,
 * 그 번역을 FE 가 하게 된다. 매핑을 두 곳에 두지 않기 위해 백엔드가 받는다.
 *
 * <h2>🔴 장치 : 축 = 1:1 이 된 것은 S15P11E205-249 부터다</h2>
 *
 * <pre>
 * coolingFan  →  temperature
 * airPump     →  phAmmonia      ← ph·ammonia 를 합쳤기 때문에 1:1 이다
 * waterPump   →  waterLevel
 * </pre>
 *
 * <p>합치기 전에는 에어펌프 하나에 축이 둘이라({@code ph}·{@code ammonia}) 이 요청을 만들 수 없었다 —
 * {@code airPump=false} 가 "둘 다 끄기" 인지 "하나만 끄기" 인지 정할 방법이 없었다.
 *
 * <p>{@code feeder} 는 여기 없다. 급여는 자동제어 축이 아니라 예약이고
 * {@code PUT /tanks/{id}/feeding} 의 {@code active} 가 담당한다.
 * {@code heater} 도 없다 — 하드웨어에 히터가 없다.
 *
 * <p>전체 교체다. 세 값이 모두 필요하다 — 이유는 {@link AutoControlSettings} javadoc 참조
 * (부분 전송을 허용하면 {@code false} 와 "안 보냄" 이 구분되지 않아 자동제어가 조용히 꺼진다).
 */
public record DeviceControlUpdateRequest(

        @NotNull(message = "coolingFan 은 필수입니다.")
        Boolean coolingFan,

        @NotNull(message = "airPump 는 필수입니다.")
        Boolean airPump,

        @NotNull(message = "waterPump 는 필수입니다.")
        Boolean waterPump
) {

    /** 장치 어휘 → 센서 축 어휘. 이 변환은 <b>여기 한 곳에만</b> 둔다. */
    public AutoControlSettings toAutoControl() {
        return new AutoControlSettings(coolingFan, airPump, waterPump);
    }
}
