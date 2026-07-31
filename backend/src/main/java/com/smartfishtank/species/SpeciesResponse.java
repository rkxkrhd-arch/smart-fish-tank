package com.smartfishtank.species;

import java.math.BigDecimal;

/**
 * 어종 도감 응답 DTO.
 *
 * <p>Entity를 그대로 노출하지 않고, 바깥(앱)에 보여줄 필드만 담는다.
 * createdAt 같은 DB 내부 정보는 의도적으로 제외한다.
 */
public record SpeciesResponse(
        Long speciesId,
        String commonName,
        String scientificName,
        Integer minTankLiter,
        BigDecimal tempMin,
        BigDecimal tempMax,
        BigDecimal phMin,
        BigDecimal phMax,
        BigDecimal salinityMin,
        BigDecimal salinityMax,
        Aggression aggression,
        Diet diet,
        Boolean reefSafe,
        CareLevel careLevel,
        String careNote
) {

    /** Entity -> DTO 변환. Service가 이걸 호출해서 "접시에 담는다". */
    public static SpeciesResponse from(MarineSpecies s) {
        return new SpeciesResponse(
                s.getSpeciesId(),
                s.getCommonName(),
                s.getScientificName(),
                s.getMinTankLiter(),
                s.getTempMin(),
                s.getTempMax(),
                s.getPhMin(),
                s.getPhMax(),
                s.getSalinityMin(),
                s.getSalinityMax(),
                s.getAggression(),
                s.getDiet(),
                s.getReefSafe(),
                s.getCareLevel(),
                s.getCareNote()
        );
    }
}