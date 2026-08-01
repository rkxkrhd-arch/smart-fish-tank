package com.smartfishtank.tank;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 어항 응답 DTO.
 *
 * <p>엔티티를 그대로 내보내지 않고 이 그릇에 옮겨 담는다. 엔티티는 DB 사정에 맞춰
 * 바뀌는데 응답 형태가 거기에 끌려다니면 앱이 깨진다. 지금은 필드가 거의 같지만
 * 나중에 소유자 정보를 붙이거나 내부용 컬럼이 생겨도 응답은 그대로 유지할 수 있다.
 */
public record TankResponse(
        Long tankId,
        Long ownerId,
        String name,
        TankSize tankSize,
        Integer volumeLiter,
        LocalDate setupDate,
        String description,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    /** Entity -> DTO 변환. */
    public static TankResponse from(Tank tank) {
        return new TankResponse(
                tank.getTankId(),
                tank.getOwnerId(),
                tank.getName(),
                tank.getTankSize(),
                tank.getVolumeLiter(),
                tank.getSetupDate(),
                tank.getDescription(),
                tank.getCreatedAt(),
                tank.getUpdatedAt()
        );
    }
}
