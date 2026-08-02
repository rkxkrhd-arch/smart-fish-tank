package com.smartfishtank.notification.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 알림 설정 저장 요청. 키 이름은 {@link NotificationSettingResponse} 와 같다 — 그쪽 설명 참고.
 *
 * <h2>일곱 개를 전부 필수로 받는다</h2>
 *
 * {@code Boolean} 래퍼에 {@code @NotNull} 을 건다. {@code boolean} 원시형으로 두면
 * <b>빠진 값이 조용히 {@code false} 가 된다</b> — 그게 정확히 막으려는 사고다.
 *
 * <pre>
 * FE 가 6개만 보냄 → 빠진 하나가 false 로 덮임 → 사용자는 끈 적이 없는 알림을 잃는다
 *                  → 화면에는 200 만 보이고 원인 추적이 매우 어렵다
 * </pre>
 *
 * <p>전체 교체는 PUT 의 원래 의미이기도 하다. 부분 갱신이 필요해지면 그때 PATCH 를 따로 낸다.
 */
public record NotificationSettingUpdateRequest(

        @NotNull(message = "lowWaterRefill 은 필수입니다.")
        Boolean lowWaterRefill,

        @NotNull(message = "temperature 는 필수입니다.")
        Boolean temperature,

        @NotNull(message = "salinity 는 필수입니다.")
        Boolean salinity,

        @NotNull(message = "ph 는 필수입니다.")
        Boolean ph,

        @NotNull(message = "ammonia 는 필수입니다.")
        Boolean ammonia,

        @NotNull(message = "feeding 은 필수입니다.")
        Boolean feeding,

        @NotNull(message = "behavior 는 필수입니다.")
        Boolean behavior
) {
}
