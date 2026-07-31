package com.smartfishtank.species;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 어종 도감 조회 로직.
 *
 * <p>읽기 전용 도메인이므로 클래스 전체에 readOnly 트랜잭션을 적용한다.
 */
@Service                            // 스프링이 관리하는 Service 층 빈
@RequiredArgsConstructor            // final 필드를 받는 생성자 자동 생성 = 의존성 주입
@Transactional(readOnly = true)     // 읽기 전용 트랜잭션
public class SpeciesService {

    /** 목록 정렬 기준 — 도감이므로 일반명 오름차순. ORDER BY 없이는 순서가 보장되지 않는다. */
    private static final Sort BY_COMMON_NAME = Sort.by(Sort.Direction.ASC, "commonName");

    private final MarineSpeciesRepository repository;   // 스프링이 자동으로 주입

    /**
     * 목록 조회. 검색어가 없으면 전체, 있으면 일반명 부분일치 검색.
     * 두 경우 모두 일반명 오름차순으로 정렬한다.
     *
     * @param q 검색어 (null 또는 공백이면 전체 조회)
     */
    public List<SpeciesResponse> getSpecies(String q) {
        List<MarineSpecies> found = (q == null || q.isBlank())
                ? repository.findAll(BY_COMMON_NAME)
                : repository.findByCommonNameContainingIgnoreCase(q, BY_COMMON_NAME);

        return found.stream()
                .map(SpeciesResponse::from)
                .toList();
    }

    /**
     * 상세 조회.
     *
     * @throws BusinessException 해당 id의 어종이 없으면 SPECIES_NOT_FOUND(404)
     */
    public SpeciesResponse getSpeciesDetail(Long speciesId) {
        MarineSpecies entity = repository.findById(speciesId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SPECIES_NOT_FOUND));

        return SpeciesResponse.from(entity);
    }
}
