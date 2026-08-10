package com.smartfishtank.onboarding;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/**
 * 온보딩 입력. 앱의 "정보 입력" 화면이 그대로 보낸다.
 */
public record OnboardingCreateRequest(

        /**
         * 비중(SG). 예: 1.023
         *
         * <p>{@code tank_setting.baseline_salinity} 에 저장한다. 그 컬럼은 원래
         * <b>염도 추정의 기준값</b>으로 만들어 둔 자리라, 사용자가 온보딩에서 넣는
         * 초기 염도와 용도가 정확히 같다.
         *
         * <p>선택값이다 — FE 가 한때 범위에서 뺐다가 다시 넣었다. 안 보내도 저장은 성립한다.
         */
        @DecimalMin(value = "1.0", message = "염도(비중)는 1.0 이상이어야 합니다.")
        @DecimalMax(value = "1.1", message = "염도(비중)는 1.1 이하여야 합니다.")
        BigDecimal salinity,

        @NotNull(message = "수조 용량(volumeLiter)은 필수입니다.")
        @Min(value = 1, message = "수조 용량은 1L 이상이어야 합니다.")
        Integer volumeLiter,

        @NotEmpty(message = "어종(livestock)을 하나 이상 선택해야 합니다.")
        List<@Valid Item> livestock
) {

    /**
     * 어종 한 줄. {@code speciesId} 는 {@code GET /api/v1/species} 응답의 값이다.
     *
     * <p>FE 가 쓰던 {@code "clownfish"} 같은 문자열을 그대로 보내면 안 된다.
     * {@code tank_livestock.species_id} 가 {@code marine_species} 로 걸린 외래키라
     * 숫자가 아니면 저장 자체가 되지 않는다.
     */
    public record Item(

            @NotNull(message = "어종(speciesId)은 필수입니다.")
            Long speciesId,

            @Min(value = 1, message = "마릿수는 1 이상이어야 합니다.")
            Integer quantity
    ) {
        /** 마릿수를 안 보내면 1 로 본다. {@code tank_livestock.quantity} 의 DB 기본값과 같다. */
        public int quantityOrDefault() {
            return quantity == null ? 1 : quantity;
        }
    }
}
