package com.smartfishtank.livestock;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 사육 생물 등록 요청.
 *
 * <p>검증 실패 시 Controller 진입 전에 400(C001)이 반환된다.
 * quantity 를 생략하면 1마리로 저장한다(DB DEFAULT 1 과 동일).
 */
public record LivestockCreateRequest(

        @NotNull(message = "어종(speciesId)은 필수입니다.")
        Long speciesId,

        @Size(max = 50, message = "별명은 50자 이하여야 합니다.")
        String nickname,

        @Min(value = 1, message = "마릿수는 1 이상이어야 합니다.")
        Integer quantity
) {
    /** quantity 미지정 시 기본값 1. */
    public int quantityOrDefault() {
        return quantity == null ? 1 : quantity;
    }
}
