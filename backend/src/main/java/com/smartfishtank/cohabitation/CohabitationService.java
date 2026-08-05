package com.smartfishtank.cohabitation;

import com.smartfishtank.alert.repository.TankAccessRepository;
import com.smartfishtank.common.exception.BusinessException;
import com.smartfishtank.common.exception.ErrorCode;
import com.smartfishtank.livestock.TankLivestock;
import com.smartfishtank.livestock.TankLivestockRepository;
import com.smartfishtank.species.MarineSpecies;
import com.smartfishtank.species.MarineSpeciesRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 합사 판정 — 재료를 모아 {@link CohabitationJudge} 에 넘기는 일만 한다.
 *
 * <p>판정 규칙은 순수 함수에 있고 여기엔 없다. 이 클래스가 하는 일은 네 가지다.
 * <ol>
 *   <li>어항 존재·권한 검사 — 없는 어항(404)과 남의 어항(403)을 가른다</li>
 *   <li>후보 어종·현재 사육 종·어항 용량을 모으기</li>
 *   <li>태그와 알려진 상성 충돌을 읽어오기 (S15P11E205-250)</li>
 *   <li>판정 함수 호출</li>
 * </ol>
 *
 * <h2>🔴 tank 엔티티를 쓰지 않는다 — S15P11E205-184 의 범위다</h2>
 *
 * {@code user} · {@code tank} · {@code tank_member} 엔티티는 -184 가 만든다. 같은 엔티티를
 * 두 브랜치가 각자 만들면 단순한 머지 충돌로 끝나지 않는다 — {@code ddl-auto: validate}
 * 라서 매핑이 한 칸만 어긋나도 <b>머지된 순간 아무도 앱을 못 띄운다.</b>
 *
 * <p>그래서 {@code onboarding}(-221) 이 쓴 방식을 그대로 따른다. 권한 검사는
 * {@link TankAccessRepository}(알림이 이미 쓰는 것)를, 어항 용량은
 * {@link CohabitationTankRepository}(네이티브 SQL 한 줄)를 쓴다.
 *
 * <p>-184 가 들어오면 이 둘을 {@code TankRepository} · {@code TankMemberRepository} 로
 * 갈아끼우고 {@link CohabitationTankRepository} 는 지우면 된다.
 *
 * <p>권한 기준은 <b>{@code tank_member}</b> 다 — {@code tank.owner_id} 가 아니다.
 * 소유권이 두 곳에 있는데 알림 수신자 쿼리가 {@code tank_member} 만 보기 때문에,
 * 조회·권한은 그쪽으로 통일한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CohabitationService {

    /** 사육 생물 조회에 정렬이 필요하다. 판정 결과는 순서와 무관하지만 pairwise 순서를 고정한다. */
    private static final Sort BY_ID = Sort.by(Sort.Direction.ASC, "livestockId");

    private final TankAccessRepository tankAccessRepository;
    private final CohabitationTankRepository tankVolumeRepository;
    private final TankLivestockRepository livestockRepository;
    private final MarineSpeciesRepository speciesRepository;
    private final SpeciesConflictRepository conflictRepository;

    /**
     * 이 어항에 해당 어종을 넣어도 되는지 판정한다.
     *
     * @param quantity 넣으려는 마리 수. 1 이상. {@code max_per_tank} 규칙과
     *                 생물부하 안내에 쓰인다
     * @throws BusinessException 어항이 없으면 TANK_NOT_FOUND(404),
     *                           내 어항이 아니면 TANK_FORBIDDEN(403),
     *                           어종이 없으면 SPECIES_NOT_FOUND(404)
     */
    public CohabitationResult judge(Long tankId, Long userId, Long speciesId, int quantity) {
        return facts(tankId, userId, speciesId, quantity).result();
    }

    /**
     * 판정과 <b>그 판정을 만든 재료</b>를 함께 돌려준다. LLM 해설이 쓴다.
     *
     * <p>🔴 {@link #judge} 가 이 메서드에 위임한다 — 두 경로가 각자 조회하면 같은 요청 안에서도
     * 서로 다른 어항 상태를 볼 수 있다. 재료를 안 쓰는 쪽이 조금 더 만들 뿐이고, 그 비용은
     * 이름 하나와 마릿수 목록이다(추가 쿼리가 없다).
     *
     * @throws BusinessException {@link #judge} 와 같다
     */
    public CohabitationFacts facts(Long tankId, Long userId, Long speciesId, int quantity) {
        // 🔴 존재와 권한을 따로 본다. 404 로 합치면 남의 어항이 "없는 어항" 으로 보여
        //    앱이 무한 재시도에 빠진다. 그래프 API 도 같은 이유로 403/404 를 가른다.
        if (!tankAccessRepository.tankExists(tankId)) {
            throw new BusinessException(ErrorCode.TANK_NOT_FOUND);
        }
        if (!tankAccessRepository.isMember(tankId, userId)) {
            throw new BusinessException(ErrorCode.TANK_FORBIDDEN);
        }

        TankStock stock = currentStock(tankId);
        List<MarineSpecies> current = stock.species();

        // 후보와 사육 종의 태그를 한 번에 읽는다. tags 가 LAZY 라서 그냥 findById 로
        // 가져오면 종마다 태그 쿼리가 따로 나간다(N+1).
        MarineSpecies candidate = loadWithTags(speciesId, current);

        // null 이면 용량 검사를 건너뛴다. 0 으로 바꾸면 모든 종이 용량 부족으로 걸린다.
        Integer volumeLiter = tankVolumeRepository.findVolumeLiter(tankId);

        CohabitationResult result = CohabitationJudge.judge(candidate, current, volumeLiter,
                conflictsFor(candidate, current), quantity, stock.quantities());

        return new CohabitationFacts(result, candidate.getCommonName(), quantity, volumeLiter,
                keptNotes(stock));
    }

    /** 종 목록과 마릿수 맵을 해설이 읽을 수 있는 한 줄씩으로 붙인다. */
    private List<CohabitationFacts.KeptSpecies> keptNotes(TankStock stock) {
        List<CohabitationFacts.KeptSpecies> notes = new ArrayList<>(stock.species().size());
        for (MarineSpecies species : stock.species()) {
            // currentStock 이 두 맵을 같은 반복에서 채우므로 여기 값이 비는 일은 없다.
            // 그래도 1을 폴백으로 둔다 — 목록에 있는 종을 0마리라고 적으면 그게 더 이상하다.
            Integer quantity = stock.quantities().get(species.getSpeciesId());
            notes.add(new CohabitationFacts.KeptSpecies(
                    species.getCommonName(), quantity == null ? 1 : quantity));
        }
        return notes;
    }

    /**
     * 후보 어종을 태그까지 채워서 읽는다. 사육 종의 태그도 같은 쿼리로 함께 채운다.
     *
     * <p>같은 트랜잭션·같은 영속성 컨텍스트라, 사육 종 엔티티는 이 조회로 태그가
     * 채워진 <b>동일 인스턴스</b>가 된다. 그래서 반환값을 따로 쓰지 않아도 된다.
     *
     * @throws BusinessException 어종이 없으면 SPECIES_NOT_FOUND(404)
     */
    private MarineSpecies loadWithTags(Long speciesId, List<MarineSpecies> current) {
        Set<Long> ids = new LinkedHashSet<>();
        ids.add(speciesId);
        for (MarineSpecies species : current) {
            ids.add(species.getSpeciesId());
        }

        return speciesRepository.findAllWithTags(ids).stream()
                .filter(s -> speciesId.equals(s.getSpeciesId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.SPECIES_NOT_FOUND));
    }

    /**
     * 후보와 사육 종 사이의 알려진 충돌. key 는 <b>상대 종 번호</b>다.
     *
     * <p>저장 규칙이 {@code speciesAId < speciesBId} 라 후보가 A 쪽일 수도 B 쪽일 수도 있다.
     * {@link SpeciesConflict#counterpartOf} 가 방향을 정리해준다.
     */
    private Map<Long, SpeciesConflict> conflictsFor(MarineSpecies candidate, List<MarineSpecies> current) {
        if (current.isEmpty()) {
            return Map.of();
        }
        List<Long> otherIds = new ArrayList<>(current.size());
        for (MarineSpecies species : current) {
            otherIds.add(species.getSpeciesId());
        }

        Map<Long, SpeciesConflict> byCounterpart = new LinkedHashMap<>();
        for (SpeciesConflict conflict : conflictRepository.findAllInvolving(candidate.getSpeciesId(), otherIds)) {
            byCounterpart.put(conflict.counterpartOf(candidate.getSpeciesId()), conflict);
        }
        return byCounterpart;
    }

    /**
     * 어항에 지금 있는 어종과 마릿수.
     *
     * <h2>종은 중복 없이, 마릿수는 합산해서</h2>
     *
     * tank_livestock 은 "흰동가리 2마리" 를 한 행으로도, 두 행으로도 넣을 수 있다.
     * 종 목록에 중복을 그대로 두면 같은 종과의 비교가 pairwise 에 여러 번 나오고 감점도
     * 중복된다. 반대로 <b>마릿수는 행을 가로질러 더해야</b> 실제 개체 수가 된다 —
     * "1마리 행 + 1마리 행" 을 1마리로 읽으면 상한 검사가 틀린다.
     *
     * <p>findByTankId 는 @EntityGraph 로 species 를 함께 읽어오므로 여기서 N+1 이 생기지 않는다.
     *
     * <p>{@code quantity} 가 NULL 인 행이 있다 — 컬럼에 NOT NULL 이 없고 오래된 행에
     * 실제로 비어 있다. 그런 행은 <b>1마리로 센다.</b> 0 으로 두면 "있는데 없다" 가 되고,
     * 건너뛰면 종 목록에는 있는데 마릿수만 빠져 더 헷갈린다.
     */
    private TankStock currentStock(Long tankId) {
        Map<Long, MarineSpecies> distinct = new LinkedHashMap<>();
        Map<Long, Integer> quantities = new LinkedHashMap<>();

        for (TankLivestock livestock : livestockRepository.findByTankId(tankId, BY_ID)) {
            MarineSpecies species = livestock.getSpecies();
            if (species == null) {
                continue;
            }
            Long id = species.getSpeciesId();
            distinct.putIfAbsent(id, species);

            Integer quantity = livestock.getQuantity();
            quantities.merge(id, quantity == null || quantity < 1 ? 1 : quantity, Integer::sum);
        }

        return new TankStock(List.copyOf(distinct.values()), Map.copyOf(quantities));
    }

    /**
     * 어항의 현재 재고 한 벌 — 종 목록과 종별 마릿수.
     *
     * <p>둘을 따로 조회하지 않는 것이 요점이다. 같은 {@code tank_livestock} 을 두 번 읽으면
     * 그 사이에 생물이 추가돼 <b>종 목록에는 있는데 마릿수에는 없는</b> 종이 생긴다.
     *
     * @param quantities key = 종 번호, value = 그 종의 총 마릿수. 1 이상이다
     */
    private record TankStock(List<MarineSpecies> species, Map<Long, Integer> quantities) {
    }
}
