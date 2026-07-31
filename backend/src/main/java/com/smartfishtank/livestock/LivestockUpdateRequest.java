package com.smartfishtank.livestock;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * 사육 생물 수정 요청 (PATCH).
 *
 * <p>보낸 항목만 수정한다. 둘 다 생략하면 변경 없음.
 * 어종(speciesId)과 어항(tankId)은 수정 대상이 아니다 — 다른 종으로 바꾸는 건
 * 기존 생물을 삭제하고 새로 등록하는 것이 맞다.
 */
public record LivestockUpdateRequest(

        @Size(max = 50, message = "별명은 50자 이하여야 합니다.")
        String nickname,

        @Min(value = 1, message = "마릿수는 1 이상이어야 합니다.")
        Integer quantity
) {
}
