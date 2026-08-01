package com.smartfishtank.tank;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 어항 수정 요청 — PATCH.
 *
 * <p>모든 항목이 선택이다. <b>보낸 것만 반영</b>하고 생략한 항목은 그대로 둔다.
 * 그래서 등록 요청과 달리 @NotBlank 가 없다 — 이름을 안 보내는 것과
 * 빈 이름을 보내는 것은 다른 뜻이다.
 *
 * <p>다만 값을 보냈다면 형식은 등록과 같게 검사한다(길이·최솟값).
 *
 * <p>ownerId 는 받지 않는다. 소유자 이전은 이 API 의 일이 아니다.
 */
public record TankUpdateRequest(

        @Size(min = 1, max = 100, message = "어항 이름은 1~100자여야 합니다.")
        String name,

        TankSize tankSize,

        @Min(value = 1, message = "용량(L)은 1 이상이어야 합니다.")
        Integer volumeLiter,

        LocalDate setupDate,

        @Size(max = 255, message = "설명은 255자 이하여야 합니다.")
        String description
) {
}
