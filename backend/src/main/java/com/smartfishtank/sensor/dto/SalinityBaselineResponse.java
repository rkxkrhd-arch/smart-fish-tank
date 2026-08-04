package com.smartfishtank.sensor.dto;

import com.smartfishtank.sensor.domain.SalinityUnits;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 기준 염도 조회·수정 응답.
 *
 * <h2>🔴 단위를 키 이름에 박는다</h2>
 *
 * 이 프로젝트에서 염도의 단위가 <b>세 갈래</b>로 갈려 있다.
 *
 * <pre>
 * SG    사용자 입력 · 화면 표시        1.023      비중계로 읽는 값
 * ppt   저장 · 판정 · 계산             30.5600    marine_species 구간과 같은 단위
 * psu   notification SensorType       (라벨만)   푸시 문구용 기호 — 값은 안 싣는다
 * </pre>
 *
 * <p>그래서 {@code salinity} 같은 단위 없는 이름을 쓰지 않고 <b>{@code sg} · {@code ppt} 로
 * 나눠서 둘 다 내린다.</b> FE 가 어느 쪽을 받았는지 헷갈릴 여지를 없앤다.
 * 요청은 SG 하나만 받는다(입력 수단이 비중계 하나뿐이라 그렇다).
 *
 * <p>{@code ppt} 를 함께 내리는 이유 — 판정 구간이 ppt 이고
 * {@code marine_species.salinity_min/max}(26.60~33.20)와 나란히 보여줄 수 있어야 한다.
 * SG 만 주면 FE 가 환산을 다시 구현하게 되고, 그 순간 앵커가 두 벌이 된다.
 *
 * @param sg         비중. {@code ppt} 를 되돌린 값이라 입력값과 마지막 자리가 다를 수 있다
 * @param ppt        저장된 값 그대로
 * @param baselineAt 기준이 정해진 시각(UTC). 이 시각 이전의 {@code SALINITY} 기록은
 *                   <b>옛 기준으로 계산된 것</b>이다 — 재계산하지 않는다
 */
public record SalinityBaselineResponse(BigDecimal sg, BigDecimal ppt, LocalDateTime baselineAt) {

    /**
     * 설정된 적 없는 어항. <b>세 값이 모두 {@code null} 이다.</b>
     *
     * <p>404 를 주지 않는 이유 — 어항은 존재하고 접근 권한도 있다. 없는 것은 "값" 이고,
     * 화면은 그 경우에도 입력 폼을 띄워야 한다. 404 면 FE 가 오류 화면으로 분기한다.
     */
    public static SalinityBaselineResponse unset() {
        return new SalinityBaselineResponse(null, null, null);
    }

    /** 저장 단위(ppt)에서 응답을 만든다. SG 환산은 <b>여기 한 곳에서만</b> 한다. */
    public static SalinityBaselineResponse of(SalinityBaseline baseline) {
        if (baseline == null || !baseline.isSet()) {
            return unset();
        }
        return new SalinityBaselineResponse(
                SalinityUnits.toSg(baseline.ppt()), baseline.ppt(), baseline.baselineAt());
    }
}
