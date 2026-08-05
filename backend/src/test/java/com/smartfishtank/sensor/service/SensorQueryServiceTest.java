package com.smartfishtank.sensor.service;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.alert.domain.ThresholdBand;
import com.smartfishtank.alert.service.SpeciesThresholdResolver;
import com.smartfishtank.sensor.domain.TankLevelState;
import com.smartfishtank.sensor.dto.SensorLatestResponse;
import com.smartfishtank.sensor.entity.SensorType;
import com.smartfishtank.sensor.repository.SensorReadingRepository;
import com.smartfishtank.sensor.repository.projection.LatestReading;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * {@code /sensors/latest} 의 판정 칸 (S15P11E205-258).
 *
 * <h2>여기서 지키는 문장</h2>
 *
 * <ol>
 *   <li>등급은 <b>알림과 같은 구간</b>에서 나온다 — 화면 배지와 푸시가 갈라질 수 없다.</li>
 *   <li>구간이 없으면 {@code null} 이다 — 모르는 것을 {@code NORMAL} 로 지어내지 않는다.</li>
 *   <li>염도의 {@code value} 는 <b>그대로 나간다</b> — 반올림해서 정밀도를 숨기지 않는다.</li>
 *   <li>염도만 {@code levelState} 를 갖는다 — {@code 26.3927} 이 측정값처럼 보이는 문제의 답이다.</li>
 * </ol>
 *
 * <p>스프링 컨텍스트를 띄우지 않는다. 프로젝션이 인터페이스라 mock 으로 만들 수 있어
 * DB 없이 이 판단 전부를 검증할 수 있다.
 */
class SensorQueryServiceTest {

    private static final long 어항 = 1L;
    private static final LocalDateTime 측정 = LocalDateTime.parse("2026-08-05T00:52:00");

    /** 흰동가리 24.0~26.0 ± 1.0 · 염도 26.60~33.20 ± 2.0 */
    private static final Map<SensorType, ThresholdBand> BANDS = Map.of(
            SensorType.TEMPERATURE,
            ThresholdBand.of(new BigDecimal("24.0"), new BigDecimal("26.0"), new BigDecimal("1.0")),
            SensorType.SALINITY,
            ThresholdBand.of(new BigDecimal("26.60"), new BigDecimal("33.20"), new BigDecimal("2.0")));

    private SensorReadingRepository repository;
    private SpeciesThresholdResolver resolver;
    private SensorQueryService service;

    @BeforeEach
    void setUp() {
        repository = Mockito.mock(SensorReadingRepository.class);
        resolver = Mockito.mock(SpeciesThresholdResolver.class);
        service = new SensorQueryService(repository, resolver);

        ReflectionTestUtils.setField(service, "staleThresholdSeconds", 60L);
        ReflectionTestUtils.setField(service, "latestLookbackDays", 7L);
        ReflectionTestUtils.setField(service, "clockSkewToleranceHours", 12L);

        when(resolver.resolve(anyLong())).thenReturn(BANDS);
    }

    @Test
    @DisplayName("🔴 염도에 등급과 수위 상태가 함께 실린다 — 값은 그대로 두고 등급을 추가한다")
    void salinityCarriesStageAndLevelState() {
        // 주의 등급(위 센서만 마름)에서 역산한 35.3853 ppt
        given(row(SensorType.WATER_LEVEL, "1", "STATE", "CAUTION"),
                row(SensorType.SALINITY, "35.3853", "ppt", "DERIVED"));

        SensorLatestResponse.Item 염도 = item(SensorType.SALINITY);

        assertThat(염도.value())
                .as("반올림으로 정밀도를 숨기지 않는다 — 35.4 도 여전히 측정값처럼 보인다")
                .isEqualByComparingTo("35.3853");
        assertThat(염도.unit()).isEqualTo("ppt");
        assertThat(염도.status()).as("파생값 표시를 유지한다").isEqualTo("DERIVED");
        assertThat(염도.stage())
                .as("🔴 도감으로 재면 여유폭 상한 35.20 을 넘어 위험이다. 수위가 정본이라 주의다")
                .isEqualTo(Stage.CAUTION);
        assertThat(염도.levelState()).isEqualTo(TankLevelState.CAUTION);
    }

    @Test
    @DisplayName("🔴 수위와 염도는 반드시 같은 등급이다 — 한 사건에 화면이 두 등급을 말하면 안 된다")
    void waterLevelAndSalinityShareTheGrade() {
        given(row(SensorType.WATER_LEVEL, "0", "STATE", "DANGER"),
                row(SensorType.SALINITY, "42.0200", "ppt", "DERIVED"));

        assertThat(item(SensorType.WATER_LEVEL).stage()).isEqualTo(Stage.DANGER);
        assertThat(item(SensorType.SALINITY).stage()).isEqualTo(Stage.DANGER);
        assertThat(item(SensorType.SALINITY).levelState()).isEqualTo(TankLevelState.DANGER);
        assertThat(item(SensorType.WATER_LEVEL).levelState())
                .as("수위 칸에는 넣지 않는다 — stage 가 이미 같은 것을 말한다").isNull();
    }

    @Test
    @DisplayName("수온·pH 도 같은 구간에서 등급을 받는다 — FE 하드코딩 밴드를 걷어낼 수 있게 한다")
    void rangeSensorsGetStageToo() {
        given(row(SensorType.TEMPERATURE, "28.0", "C", "RAW"));

        assertThat(item(SensorType.TEMPERATURE).stage()).isEqualTo(Stage.DANGER);
    }

    @Test
    @DisplayName("보충통은 등급이 null 이다 — 어항 수위가 아니라 보충통 잔량이다")
    void freshwaterHasNullStage() {
        given(row(SensorType.WATER_LEVEL, "2", "STATE", "NORMAL"),
                row(SensorType.FRESHWATER_LEVEL, "1", "STATE", "AVAILABLE"));

        assertThat(item(SensorType.WATER_LEVEL).stage()).as("어항 수위는 등급이 있다")
                .isEqualTo(Stage.NORMAL);
        assertThat(item(SensorType.FRESHWATER_LEVEL).stage()).isNull();
    }

    @Test
    @DisplayName("암모니아 등급은 status 칸에 이름 그대로 있어 서버가 한 번 더 접지 않는다")
    void ammoniaStageStaysNull() {
        given(row(SensorType.AMMONIA, "2", "LEVEL", "ALARM"));

        assertThat(item(SensorType.AMMONIA).stage()).isNull();
        assertThat(item(SensorType.AMMONIA).status()).isEqualTo("ALARM");
    }

    @Test
    @DisplayName("🔴 어종이 0행이면 수온 등급만 사라진다 — 수위·염도는 도감을 보지 않는다")
    void noSpeciesOnlyBreaksSpeciesBasedSensors() {
        when(resolver.resolve(anyLong())).thenReturn(Map.of());
        given(row(SensorType.TEMPERATURE, "28.0", "C", "RAW"),
                row(SensorType.WATER_LEVEL, "0", "STATE", "DANGER"),
                row(SensorType.SALINITY, "42.0200", "ppt", "DERIVED"));

        assertThat(item(SensorType.TEMPERATURE).stage())
                .as("도감이 없으면 수온은 판정 기준이 없다").isNull();
        assertThat(item(SensorType.WATER_LEVEL).stage())
                .as("물이 마른 것은 어종과 무관한 사실이다").isEqualTo(Stage.DANGER);
        assertThat(item(SensorType.SALINITY).stage()).isEqualTo(Stage.DANGER);
    }

    @Test
    @DisplayName("수위 행이 없으면 염도 등급도 없다 — 등급의 출처가 수위다")
    void withoutWaterLevelRowSalinityHasNoStage() {
        given(row(SensorType.SALINITY, "42.0200", "ppt", "DERIVED"));

        assertThat(item(SensorType.SALINITY).levelState()).isNull();
        assertThat(item(SensorType.SALINITY).stage())
                .as("모르는 것을 NORMAL 로 지어내지 않는다").isNull();
        assertThat(item(SensorType.SALINITY).value())
                .as("값은 그대로 나간다").isEqualByComparingTo("42.0200");
    }

    @Test
    @DisplayName("🔴 옛 코드 9 는 등급을 만들지 않는다 — 접점 순서를 바로잡기 전 행이다")
    void legacyFaultCodeYieldsNoStage() {
        given(row(SensorType.WATER_LEVEL, "9", "STATE", "SENSOR_FAULT"),
                row(SensorType.SALINITY, "42.0200", "ppt", "DERIVED"));

        assertThat(item(SensorType.WATER_LEVEL).stage()).isNull();
        assertThat(item(SensorType.SALINITY).stage()).isNull();
    }

    @Test
    @DisplayName("기준 염도가 없는 어항은 염도 칸 자체가 없다 — 적재 단계에서 행을 안 만든다")
    void withoutBaselineThereIsNoSalinityItem() {
        // TelemetryMapper.addSalinity 가 baseline null 이면 행을 만들지 않는다.
        // 조회는 그 결과를 그대로 비춘다 — 여기서 0 이나 기본값을 채워 넣지 않는다.
        given(row(SensorType.TEMPERATURE, "25.0", "C", "RAW"),
                row(SensorType.WATER_LEVEL, "0", "STATE", "DANGER"));

        assertThat(service.getLatest(어항).sensors())
                .extracting(SensorLatestResponse.Item::sensorType)
                .doesNotContain(SensorType.SALINITY);
    }

    @Test
    @DisplayName("센서 순서는 고정이다 — DB 순서에 기대면 화면 항목이 요청마다 흔들린다")
    void orderIsStable() {
        given(row(SensorType.SALINITY, "42.0200", "ppt", "DERIVED"),
                row(SensorType.TEMPERATURE, "25.0", "C", "RAW"));

        assertThat(service.getLatest(어항).sensors())
                .extracting(SensorLatestResponse.Item::sensorType)
                .containsExactly(SensorType.TEMPERATURE, SensorType.SALINITY);
    }

    // ---------- 헬퍼 ----------

    private void given(LatestReading... rows) {
        when(repository.findLatestPerSensor(anyLong(), any())).thenReturn(List.of(rows));
    }

    private SensorLatestResponse.Item item(SensorType sensorType) {
        List<SensorLatestResponse.Item> found = new ArrayList<>();
        for (SensorLatestResponse.Item item : service.getLatest(어항).sensors()) {
            if (item.sensorType() == sensorType) {
                found.add(item);
            }
        }
        assertThat(found).as("%s 칸이 하나 있어야 한다", sensorType).hasSize(1);
        return found.get(0);
    }

    /**
     * 인터페이스 프로젝션을 mock 으로 만든다.
     *
     * <p>{@code sensorType} 을 String 으로 돌려주는 것이 실제와 같다 — 네이티브 쿼리는
     * Hibernate 의 enum 변환을 타지 않아 변환이 서비스에서 일어난다({@link LatestReading}).
     */
    private LatestReading row(SensorType sensorType, String value, String unit, String status) {
        LatestReading r = Mockito.mock(LatestReading.class);
        when(r.getSensorType()).thenReturn(sensorType.name());
        when(r.getValue()).thenReturn(new BigDecimal(value));
        when(r.getUnit()).thenReturn(unit);
        when(r.getStatus()).thenReturn(status);
        when(r.getMeasuredAt()).thenReturn(측정);
        when(r.getReceivedAt()).thenReturn(측정);
        return r;
    }
}
