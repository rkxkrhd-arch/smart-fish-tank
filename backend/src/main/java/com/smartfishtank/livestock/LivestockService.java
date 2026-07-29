package com.smartfishtank.livestock;

import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.species.MarineSpecies;
import com.smartfishtank.species.MarineSpeciesRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 사육 생물 CRUD 로직.
 *
 * <p>클래스 기본은 읽기 전용 트랜잭션이고, 쓰기 메서드만 @Transactional 로 덮어쓴다.
 * 모든 동작은 어항 소유권 검사(BE-FR-020)를 먼저 통과해야 한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LivestockService {

    /**
     * 최근에 넣은 생물이 위로.
     * addedAt 이 같은 밀리초일 때 순서가 흔들리지 않도록 livestockId 로 2차 정렬한다.
     */
    private static final Sort BY_ADDED_AT_DESC =
            Sort.by(Sort.Direction.DESC, "addedAt", "livestockId");

    private final TankLivestockRepository repository;
    private final MarineSpeciesRepository speciesRepository;

    /** 어항의 사육 생물 목록. */
    public List<LivestockResponse> getLivestock(Long tankId, Long userId) {
        verifyTankOwner(tankId, userId);

        return repository.findByTankId(tankId, BY_ADDED_AT_DESC).stream()
                .map(LivestockResponse::from)
                .toList();
    }

    /** 등록. 존재하지 않는 어종이면 SPECIES_NOT_FOUND. */
    @Transactional
    public LivestockResponse addLivestock(Long tankId, Long userId, LivestockCreateRequest request) {
        verifyTankOwner(tankId, userId);

        MarineSpecies species = speciesRepository.findById(request.speciesId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SPECIES_NOT_FOUND));

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);   // BE-NFR-010: UTC 기준

        TankLivestock saved = repository.save(TankLivestock.builder()
                .tankId(tankId)
                .species(species)
                .nickname(request.nickname())
                .quantity(request.quantityOrDefault())
                .addedAt(now)
                .createdAt(now)
                .build());

        return LivestockResponse.from(saved);
    }

    /**
     * 수정 — 별명·마릿수만. 보낸 항목만 반영한다.
     *
     * <p>save() 를 호출하지 않아도 트랜잭션 커밋 시 JPA 더티 체킹이 UPDATE 를 생성한다.
     */
    @Transactional
    public LivestockResponse updateLivestock(Long tankId, Long livestockId, Long userId,
                                             LivestockUpdateRequest request) {
        verifyTankOwner(tankId, userId);

        TankLivestock livestock = findInTank(livestockId, tankId);
        livestock.update(request.nickname(), request.quantity());

        return LivestockResponse.from(livestock);
    }

    /** 삭제. */
    @Transactional
    public void deleteLivestock(Long tankId, Long livestockId, Long userId) {
        verifyTankOwner(tankId, userId);

        repository.delete(findInTank(livestockId, tankId));
    }

    /**
     * 어항 존재 여부와 소유권을 함께 검사한다 (BE-FR-020).
     *
     * <p>생물 조회보다 먼저 호출해야 한다 — 순서를 바꾸면 남의 어항에 대해서도
     * 생물 존재 여부가 노출된다.
     *
     * @throws BusinessException 어항이 없으면 TANK_NOT_FOUND(404),
     *                           내 어항이 아니면 TANK_FORBIDDEN(403)
     */
    private void verifyTankOwner(Long tankId, Long userId) {
        Long ownerId = repository.findTankOwnerId(tankId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TANK_NOT_FOUND));

        if (!ownerId.equals(userId)) {
            throw new BusinessException(ErrorCode.TANK_FORBIDDEN);
        }
    }

    /** 해당 어항에 속한 생물 1건. 다른 어항 소속이면 LIVESTOCK_NOT_FOUND. */
    private TankLivestock findInTank(Long livestockId, Long tankId) {
        return repository.findByLivestockIdAndTankId(livestockId, tankId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LIVESTOCK_NOT_FOUND));
    }
}
