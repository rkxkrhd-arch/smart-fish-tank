package com.smartfishtank.species;

import com.smartfishtank.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 어종 도감 조회 API (읽기 전용).
 *
 * <ul>
 *   <li>GET /api/v1/species — 목록, {@code ?q=}로 일반명 검색</li>
 *   <li>GET /api/v1/species/{speciesId} — 상세, 없으면 SPECIES_NOT_FOUND(404)</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/species")
@RequiredArgsConstructor
public class SpeciesController {

    private final SpeciesService speciesService;

    /** GET /api/v1/species?q=흰동 */
    @GetMapping
    public ApiResponse<List<SpeciesResponse>> list(
            @RequestParam(required = false) String q) {
        return ApiResponse.ok(speciesService.getSpecies(q));
    }

    /** GET /api/v1/species/1 */
    @GetMapping("/{speciesId}")
    public ApiResponse<SpeciesResponse> detail(
            @PathVariable Long speciesId) {
        return ApiResponse.ok(speciesService.getSpeciesDetail(speciesId));
    }
}