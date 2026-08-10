package com.smartfishtank.tanksetting;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * 어항 설정 변경 요청 (PUT).
 *
 * <pre>
 * { "autoControl": { "temperature": true, "ph": false, "ammonia": true, "waterLevel": false } }
 * </pre>
 *
 * <p>{@code @Valid} 가 필수다 — 없으면 검증이 중첩 record 안까지 내려가지 않아
 * {@link AutoControlSettings} 의 {@code @NotNull} 네 개가 전부 무시된다.
 * 그러면 키를 빠뜨린 요청이 400 이 아니라 {@code null} 로 통과해 저장 시점에 터진다.
 */
public record TankSettingUpdateRequest(

        @NotNull(message = "autoControl 은 필수입니다.")
        @Valid
        AutoControlSettings autoControl
) {
}
