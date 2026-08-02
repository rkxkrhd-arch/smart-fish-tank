package com.smartfishtank.alert.service;

import com.smartfishtank.alert.AlertProperties;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.livestock.TankLivestock;
import com.smartfishtank.livestock.TankLivestockRepository;
import com.smartfishtank.sensor.entity.SensorType;
import com.smartfishtank.species.MarineSpecies;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

/**
 * 어항에 사는 어종들의 도감 범위 → 센서별 판정 구간.
 *
 * <h2>도감과 HW 상수는 경쟁이 아니라 층이 다르다</h2>
 *
 * <pre>
 * marine_species 범위   이 물고기가 건강한 구간   →  판정의 기준
 * HW 펌웨어 상수        그 구간을 지키려는 동작점  →  제어의 기준
 * </pre>
 *
 * 그래서 <b>알림이 제어보다 먼저 온다</b> — 26.0 주의 알림 → 26.2 냉각팬 작동.
 * 반대였다면 "냉각팬은 도는데 알림은 안 온다" 가 됐다.
 *
 * <h2>염도는 다른 센서와 성격이 다르다</h2>
 *
 * <p>구간을 만드는 방식은 수온·pH 와 똑같지만, <b>들어오는 값이 측정치가 아니라 추정치</b>다.
 * 염분 센서가 없어 수위 접점 두 개에서 역산하기 때문이다({@code SalinityCalculator}).
 * 접점이 두 개라 값이 세 개뿐이고, 그래서 <b>5구간 중 최대 3개까지만 점등된다.</b>
 * 나머지 2구간이 영영 안 켜지는 것은 버그가 아니라 희소 도달이다.
 *
 * <h2>여러 어종이면 교집합</h2>
 *
 * <pre>
 * 하한 = max(모든 어종의 min)      상한 = min(모든 어종의 max)
 * </pre>
 *
 * "가장 깐깐한 기준" 이 곧 교집합이고, 그래야 <b>모든 어종이 산다.</b>
 *
 * <h2>캐시하지 않는다</h2>
 *
 * 5초에 조회 한 번이고 {@code @EntityGraph} 로 어종까지 JOIN 해서 가져오므로 비용이
 * 무시할 만하다. 캐시하면 사용자가 어종을 추가해도 TTL 만큼 반영이 늦는다.
 * 그리고 Redis 는 판정 상태 전용이다 — 여기에 키를 하나 더 늘리지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpeciesThresholdResolver {

    private final TankLivestockRepository livestockRepository;
    private final AlertProperties properties;

    /**
     * 합사 경고를 이미 낸 어항. 5초 주기라 그대로 두면 같은 경고가 하루 17,000줄 쌓인다.
     *
     * <p>재시작하면 비워지고 그게 의도다 — 어종 구성이 바뀌었을 수 있으니 한 번은 다시 알린다.
     */
    private final Set<Long> conflictWarnedTanks = ConcurrentHashMap.newKeySet();

    /**
     * @return 판정 가능한 센서만 담긴 구간표. 어종이 없거나 도감 범위가 비어 있으면 빈 맵이다.
     *         빈 맵은 오류가 아니라 <b>"판정하지 않는다"</b> 는 정상 상태다
     *         (온보딩으로 만들어진 어항은 어종이 0행일 수 있다)
     */
    public Map<SensorType, ThresholdBand> resolve(long tankId) {
        List<TankLivestock> livestock = livestockRepository.findByTankId(tankId, Sort.unsorted());
        if (livestock.isEmpty()) {
            log.debug("[alert] 어종이 없어 판정하지 않는다 (tankId={})", tankId);
            return Map.of();
        }

        List<MarineSpecies> species = livestock.stream()
                .map(TankLivestock::getSpecies)
                .filter(java.util.Objects::nonNull)
                .toList();

        Map<SensorType, ThresholdBand> bands = new EnumMap<>(SensorType.class);
        put(bands, SensorType.TEMPERATURE, tankId, species,
                MarineSpecies::getTempMin, MarineSpecies::getTempMax,
                properties.margin().temperature());
        put(bands, SensorType.PH, tankId, species,
                MarineSpecies::getPhMin, MarineSpecies::getPhMax,
                properties.margin().ph());
        // 🔴 도감 salinity_min/max 는 ppt 다(흰동가리 26.60~33.20). 이 구간에 SG 값을 재면
        // classify 가 예외도 로그도 없이 영원히 CRITICAL + BELOW 를 돌려준다.
        // 그래서 sensor_reading 에는 ppt 로 저장하고 SG 변환은 FE 경계에서만 한다 — SalinityUnits.
        put(bands, SensorType.SALINITY, tankId, species,
                MarineSpecies::getSalinityMin, MarineSpecies::getSalinityMax,
                properties.margin().salinity());
        return bands;
    }

    private void put(Map<SensorType, ThresholdBand> bands,
                     SensorType sensorType,
                     long tankId,
                     List<MarineSpecies> species,
                     Function<MarineSpecies, BigDecimal> minOf,
                     Function<MarineSpecies, BigDecimal> maxOf,
                     BigDecimal margin) {

        // 도감 범위는 nullable 이다(V1__init.sql). 한쪽만 있는 어종은 구간을 만들 수 없다.
        List<MarineSpecies> usable = new ArrayList<>();
        for (MarineSpecies s : species) {
            if (minOf.apply(s) != null && maxOf.apply(s) != null) {
                usable.add(s);
            }
        }
        if (usable.isEmpty()) {
            return;   // 이 센서는 판정하지 않는다
        }

        BigDecimal strictMin = null;   // max(min)
        BigDecimal strictMax = null;   // min(max)
        BigDecimal looseMin = null;    // min(min)
        BigDecimal looseMax = null;    // max(max)

        for (MarineSpecies s : usable) {
            BigDecimal lo = minOf.apply(s);
            BigDecimal hi = maxOf.apply(s);
            strictMin = strictMin == null || lo.compareTo(strictMin) > 0 ? lo : strictMin;
            strictMax = strictMax == null || hi.compareTo(strictMax) < 0 ? hi : strictMax;
            looseMin = looseMin == null || lo.compareTo(looseMin) < 0 ? lo : looseMin;
            looseMax = looseMax == null || hi.compareTo(looseMax) > 0 ? hi : looseMax;
        }

        BigDecimal min = strictMin;
        BigDecimal max = strictMax;

        // 교집합이 비었다 = 함께 살 수 없는 조합이다.
        // 그렇다고 판정을 멈추면 어종 설정이 이상하다는 이유로 수온 감시까지 꺼진다.
        // 그게 더 위험하므로 합집합(넓은 쪽)으로 느슨하게 계속 간다.
        if (min.compareTo(max) > 0) {
            warnConflictOnce(tankId, sensorType, min, max);
            min = looseMin;
            max = looseMax;
        }

        bands.put(sensorType, ThresholdBand.of(min, max, margin));
    }

    private void warnConflictOnce(long tankId, SensorType sensorType, BigDecimal min, BigDecimal max) {
        if (conflictWarnedTanks.add(tankId)) {
            log.warn("[alert] 합사 경고 — {} 교집합이 비었다 (tankId={} 하한={} 상한={}). "
                            + "합집합으로 느슨하게 판정한다",
                    sensorType, tankId, min, max);
        }
    }
}
