package com.smartfishtank.sensor.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * 기준 염도 수정 요청. <b>비중(SG)으로 받는다</b> — 사용자가 비중계로 읽는 값이 그것이다.
 *
 * <h2>검증 범위를 온보딩과 같게 맞춘다</h2>
 *
 * {@code OnboardingCreateRequest.salinity} 와 <b>같은 1.0~1.1</b> 이다. 두 입구가 다른 범위를
 * 허용하면 온보딩은 거부하는 값을 수정 화면은 받아들이는 상태가 되고, 그 값이 그대로
 * 판정에 들어간다.
 *
 * <p>범위를 상수로 뽑아 공유하지 않은 이유 — 어노테이션 인자는 컴파일 상수여야 해서
 * {@code BigDecimal} 상수를 참조할 수 없다. 문자열 상수로 만들 수는 있지만,
 * 두 record 가 서로를 import 하게 되거나 공용 클래스가 하나 더 생긴다.
 * <b>대신 여기와 저기 양쪽 javadoc 에 "짝" 이라는 사실을 적어 둔다.</b>
 *
 * <h2>🔴 {@code null} 을 허용하지 않는다 — 온보딩과 다른 점이다</h2>
 *
 * 온보딩에서는 선택값이다(안 보내면 기준값을 안 만든다). 여기서는 <b>필수</b>다 —
 * 이 API 를 부르는 행위 자체가 "이 값으로 바꿔라" 이므로, {@code null} 은
 * "지우고 싶다" 인지 "실수로 빠뜨렸다" 인지 구분할 수 없다.
 * 기준값을 지우는 기능은 필요해지면 별도로 만든다.
 *
 * @param sg 비중. 예: {@code 1.026}
 */
public record SalinityBaselineUpdateRequest(

        @NotNull(message = "염도(sg)는 필수입니다.")
        @DecimalMin(value = "1.0", message = "염도(비중)는 1.0 이상이어야 합니다.")
        @DecimalMax(value = "1.1", message = "염도(비중)는 1.1 이하여야 합니다.")
        BigDecimal sg
) {
}
