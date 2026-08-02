package com.smartfishtank.alert.service;

import com.smartfishtank.alert.AlertProperties;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.alert.domain.WaterGrade;
import com.smartfishtank.livestock.TankLivestock;
import com.smartfishtank.livestock.TankLivestockRepository;
import com.smartfishtank.sensor.entity.SensorType;
import com.smartfishtank.species.MarineSpecies;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 도감 범위 → 판정 구간.
 *
 * <p>여기서 나오는 숫자가 HW 펌웨어 상수와 맞물린다. 그래서 "그럴듯한 값" 이 아니라
 * <b>실제로 세 팀이 쓰는 값</b>이 재현되는지를 본다.
 */
class SpeciesThresholdResolverTest {

    private static final long TANK_ID = 1L;

    private TankLivestockRepository livestockRepository;
    private SpeciesThresholdResolver resolver;

    @BeforeEach
    void setUp() {
        livestockRepository = mock(TankLivestockRepository.class);
        resolver = new SpeciesThresholdResolver(livestockRepository, 설정());
    }

    private static AlertProperties 설정() {
        return new AlertProperties(new AlertProperties.Margin(
                new BigDecimal("1.0"), new BigDecimal("0.3"), new BigDecimal("2.0")));
    }

    @Test
    @DisplayName("흰동가리 한 마리 → HW 상수와 같은 구간이 나온다 (26.0 급여재개 · 27.0 급여잠금)")
    void singleSpeciesMatchesHardwareConstants() {
        stub(species("24.0", "26.0", "7.9", "8.3"));

        Map<SensorType, ThresholdBand> bands = resolver.resolve(TANK_ID);

        ThresholdBand temp = bands.get(SensorType.TEMPERATURE);
        assertThat(temp.normalMax()).as("HW 급여 재개선").isEqualByComparingTo("26.0");
        assertThat(temp.warnMax()).as("HW 급여 잠금선").isEqualByComparingTo("27.0");

        ThresholdBand ph = bands.get(SensorType.PH);
        assertThat(ph.normalMin()).as("HW 에어펌프 ON").isEqualByComparingTo("7.9");
        assertThat(ph.warnMin()).as("FE 하드코딩 하한").isEqualByComparingTo("7.6");
        assertThat(ph.warnMax()).as("FE 하드코딩 상한").isEqualByComparingTo("8.6");
    }

    @Test
    @DisplayName("여러 어종이면 교집합 — 가장 깐깐한 기준이라야 모든 어종이 산다")
    void intersection() {
        stub(species("24.0", "26.0", "7.9", "8.3"),
             species("25.0", "28.0", "8.0", "8.5"));

        ThresholdBand temp = resolver.resolve(TANK_ID).get(SensorType.TEMPERATURE);

        assertThat(temp.normalMin()).as("max(24.0, 25.0)").isEqualByComparingTo("25.0");
        assertThat(temp.normalMax()).as("min(26.0, 28.0)").isEqualByComparingTo("26.0");
    }

    @Test
    @DisplayName("교집합이 비면 멈추지 않고 합집합으로 느슨하게 간다 — 감시가 꺼지는 게 더 위험하다")
    void emptyIntersectionFallsBackToUnion() {
        // 24~26 과 28~30 은 함께 살 수 없다. 교집합 하한 28 > 상한 26.
        stub(species("24.0", "26.0", "7.9", "8.3"),
             species("28.0", "30.0", "7.9", "8.3"));

        ThresholdBand temp = resolver.resolve(TANK_ID).get(SensorType.TEMPERATURE);

        assertThat(temp).as("판정을 멈추면 안 된다").isNotNull();
        assertThat(temp.normalMin()).as("min(24.0, 28.0)").isEqualByComparingTo("24.0");
        assertThat(temp.normalMax()).as("max(26.0, 30.0)").isEqualByComparingTo("30.0");
    }

    @Test
    @DisplayName("염도도 도감 범위와 여유폭으로 구간이 만들어진다 — 흰동가리 26.60~33.20 ppt ± 2.0")
    void salinityBandComesFromSpeciesRange() {
        stub(species("24.0", "26.0", "7.9", "8.3", "26.60", "33.20"));

        ThresholdBand salinity = resolver.resolve(TANK_ID).get(SensorType.SALINITY);

        assertThat(salinity).as("이 구간이 없으면 SensorJudge 가 염도를 그냥 건너뛴다").isNotNull();
        assertThat(salinity.normalMin()).as("도감 하한 ppt").isEqualByComparingTo("26.60");
        assertThat(salinity.normalMax()).as("도감 상한 ppt").isEqualByComparingTo("33.20");
        assertThat(salinity.warnMin()).isEqualByComparingTo("24.60");
        assertThat(salinity.warnMax()).isEqualByComparingTo("35.20");
    }

    /**
     * 🔴 이 단언이 없으면 SG 오염을 못 잡는다. 값이 SG(1.023)면 {@code classify} 가
     * 예외도 로그도 없이 <b>영원히 CRITICAL + BELOW</b> 를 돌려준다.
     */
    @Test
    @DisplayName("🔴 염도 구간은 ppt 축이다 — SG 값 1.023 은 이 구간에서 위험 아래쪽으로 떨어진다")
    void salinityBandIsOnPptAxisNotSg() {
        stub(species("24.0", "26.0", "7.9", "8.3", "26.60", "33.20"));

        ThresholdBand salinity = resolver.resolve(TANK_ID).get(SensorType.SALINITY);

        assertThat(salinity.classify(new BigDecimal("30.56")))
                .as("SG 1.023 을 ppt 로 환산한 값이라야 정상이다").isEqualTo(WaterGrade.NORMAL);
        assertThat(salinity.classify(new BigDecimal("1.023")))
                .as("SG 를 그대로 넣으면 조용히 위험이 된다").isEqualTo(WaterGrade.CRITICAL);
    }

    @Test
    @DisplayName("염도 범위가 null 인 어종은 염도를 판정하지 않는다 — 컬럼이 nullable 이다")
    void nullSalinityRangeIsExcluded() {
        stub(species("24.0", "26.0", "7.9", "8.3", null, null));

        assertThat(resolver.resolve(TANK_ID)).doesNotContainKey(SensorType.SALINITY);
    }

    @Test
    @DisplayName("어종이 0행이면 빈 구간표 — 오류가 아니라 '판정하지 않는다' 는 정상 상태다")
    void noLivestock() {
        when(livestockRepository.findByTankId(anyLong(), any(Sort.class))).thenReturn(List.of());

        assertThat(resolver.resolve(TANK_ID)).isEmpty();
    }

    @Test
    @DisplayName("도감 범위가 null 인 어종은 그 센서의 계산에서 빠진다 — 컬럼이 nullable 이다")
    void nullRangesAreExcluded() {
        stub(species("24.0", "26.0", null, null));

        Map<SensorType, ThresholdBand> bands = resolver.resolve(TANK_ID);

        assertThat(bands).containsKey(SensorType.TEMPERATURE);
        assertThat(bands).as("pH 범위가 없으면 pH 는 판정하지 않는다").doesNotContainKey(SensorType.PH);
    }

    @Test
    @DisplayName("범위가 전부 null 이면 빈 구간표다")
    void allRangesNull() {
        stub(species(null, null, null, null));

        assertThat(resolver.resolve(TANK_ID)).isEmpty();
    }

    // ---------- 헬퍼 ----------

    private void stub(MarineSpecies... species) {
        List<TankLivestock> rows = List.of(species).stream()
                .map(s -> TankLivestock.builder().tankId(TANK_ID).species(s).quantity(1).build())
                .toList();
        when(livestockRepository.findByTankId(anyLong(), any(Sort.class))).thenReturn(rows);
    }

    /** 염도 범위가 없는 어종. 기존 테스트는 수온·pH 만 보므로 이쪽을 쓴다. */
    private static MarineSpecies species(String tempMin, String tempMax, String phMin, String phMax) {
        return species(tempMin, tempMax, phMin, phMax, null, null);
    }

    private static MarineSpecies species(String tempMin, String tempMax,
                                         String phMin, String phMax,
                                         String salinityMin, String salinityMax) {
        return MarineSpecies.builder()
                .commonName("테스트어종")
                .tempMin(decimal(tempMin))
                .tempMax(decimal(tempMax))
                .phMin(decimal(phMin))
                .phMax(decimal(phMax))
                .salinityMin(decimal(salinityMin))
                .salinityMax(decimal(salinityMax))
                .build();
    }

    private static BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
