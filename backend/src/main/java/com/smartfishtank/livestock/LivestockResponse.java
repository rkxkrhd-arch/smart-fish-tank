package com.smartfishtank.livestock;

import java.time.LocalDateTime;

/**
 * 사육 생물 응답 DTO.
 *
 * <p>어종 이름(commonName)을 함께 내려준다 — 앱이 목록에 "흰동가리 2마리"처럼
 * 표시하려면 id만으론 부족하다. @ManyToOne 연결 덕분에 별도 조회 없이 얻는다.
 */
public record LivestockResponse(
        Long livestockId,
        Long tankId,
        Long speciesId,
        String commonName,
        String nickname,
        Integer quantity,
        LocalDateTime addedAt
) {

    /**
     * Entity -> DTO 변환.
     *
     * <p>getSpecies() 가 LAZY 로딩을 유발하므로 트랜잭션 안에서 호출해야 한다
     * (Service 가 @Transactional 이므로 안전).
     */
    public static LivestockResponse from(TankLivestock livestock) {
        return new LivestockResponse(
                livestock.getLivestockId(),
                livestock.getTankId(),
                livestock.getSpecies().getSpeciesId(),
                livestock.getSpecies().getCommonName(),
                livestock.getNickname(),
                livestock.getQuantity(),
                livestock.getAddedAt()
        );
    }
}
