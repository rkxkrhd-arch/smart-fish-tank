package com.smartfishtank.tank;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 어항 등록 요청.
 *
 * <p>검증 실패 시 Controller 진입 전에 400(C001)이 반환된다.
 *
 * <p><b>ownerId 를 받지 않는다.</b> 요청 본문으로 받으면 남의 번호를 적어
 * 다른 사람 이름으로 어항을 만들 수 있다. 소유자는 X-User-Id 헤더에서만 정한다.
 *
 * <p>필수는 name 뿐이다 — tank 테이블에서 NOT NULL 인 컬럼이 name 하나이기 때문이다
 * (created_at·updated_at 은 서버가 채운다).
 */
public record TankCreateRequest(

        @NotBlank(message = "어항 이름은 필수입니다.")
        @Size(max = 100, message = "어항 이름은 100자 이하여야 합니다.")
        String name,

        /** CUBE_30 · CUBE_45 · JA2_STANDARD · JA2_MEDIUM · JA2_WIDE. 없는 값이면 400. */
        TankSize tankSize,

        @Min(value = 1, message = "용량(L)은 1 이상이어야 합니다.")
        Integer volumeLiter,

        /** 어항을 세팅한 날. 시각 없는 날짜다(DATE 컬럼). */
        LocalDate setupDate,

        @Size(max = 255, message = "설명은 255자 이하여야 합니다.")
        String description
) {
}
