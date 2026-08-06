package com.smartfishtank.onboarding;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 기준 염도 API — {@code S15P11E205-252}.
 *
 * <p>패키지 선택 이유는 {@link TankSettingApiTest} 클래스 주석과 같다 — {@code OnboardingTestSupport}
 * 가 {@code @SpringBootTest} 컨텍스트와 MySQL 컨테이너를 들고 있고 package-private 이라
 * 다른 패키지에서 상속할 수 없다. 새 {@code @SpringBootTest} 를 만들면 컨테이너가 하나 더 뜬다.
 *
 * <h2>이 테스트가 지키는 것</h2>
 *
 * <pre>
 * ① SG 로 받아 ppt 로 저장한다 — 단위가 갈리면 판정이 무증상으로 망가진다
 * ② 설정된 적 없으면 세 값이 null 인 200 이다 (404 가 아니다)
 * ③ 다른 도메인 컬럼(auto_control_* · feed_*)을 건드리지 않는다
 * ④ 구성원이 아니면 403, 없는 어항은 404
 * </pre>
 */
@DisplayName("기준 염도 API")
class SalinityBaselineApiTest extends OnboardingTestSupport {

    private static final String PATH = "/api/v1/tanks/%d/salinity";

    private long tankId;
    private long ownerId;
    private long strangerId;

    @BeforeEach
    void createFixture() {
        long unique = System.nanoTime();
        ownerId = createUser("salinity-owner-" + unique + "@e205.com", "염도주인");
        strangerId = createUser("salinity-stranger-" + unique + "@e205.com", "남");
        tankId = createTank(ownerId, "염도어항-" + unique);
        addMember(tankId, ownerId);
    }

    private ResultActions putSalinity(String body, long userId) throws Exception {
        return mockMvc.perform(put(PATH.formatted(tankId))
                .header("X-User-Id", userId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions putSalinity(String body) throws Exception {
        return putSalinity(body, ownerId);
    }

    private ResultActions getSalinity() throws Exception {
        return mockMvc.perform(get(PATH.formatted(tankId)).header("X-User-Id", ownerId));
    }

    /**
     * 저장된 ppt. <b>행이 없어도 {@code null}</b> 이다.
     *
     * <p>🔴 {@code queryForObject} 를 쓰면 안 된다 — 행이 없을 때
     * {@code EmptyResultDataAccessException} 을 던진다. 거부(400·403) 경로에서는
     * {@code tank_setting} 행 자체가 만들어지지 않으므로 그게 정상 상황이고,
     * 예외가 나면 "값이 안 바뀌었다" 를 검증하려던 테스트가 그 예외로 죽는다.
     *
     * <p>행이 없는 것과 컬럼이 {@code NULL} 인 것은 다르지만, <b>이 헬퍼의 질문은
     * "지금 저장된 기준값이 있나" 하나</b>라서 둘을 같게 다룬다
     * ({@code TankBaselineRepository.findBaselineSalinityPpt} 가 같은 이유로 같은 선택을 했다).
     */
    private BigDecimal storedPpt() {
        return jdbc.query(
                        "SELECT baseline_salinity FROM tank_setting WHERE tank_id = ?",
                        (rs, rowNum) -> rs.getBigDecimal("baseline_salinity"),
                        tankId)
                .stream()
                .findFirst()
                .orElse(null);
    }

    // =================================================================
    // 1. 단위 — 이 절이 이 API 의 존재 이유다
    // =================================================================

    /**
     * 🔴 SG 를 그대로 저장하면 {@code ThresholdBand.classify} 가 영원히 {@code CRITICAL} 을
     * 돌려주는데 <b>예외도 로그도 나지 않는다</b>. 판정 구간이
     * {@code marine_species.salinity_min/max}(26.60~33.20 ppt)에서 오기 때문이다.
     * 이 테스트가 그 무증상 결함의 방어선이다.
     *
     * <p>1.025 를 쓰는 이유 — 환산 앵커의 상단이라 정확히 33.20 으로 떨어진다
     * ({@code V3__seed_marine_species.sql:14} "25C 기준: SG 1.025 = 33.20 ppt").
     * 반올림 오차가 끼지 않아 실패했을 때 원인이 분명하다.
     */
    @Test
    @DisplayName("🔴 SG 로 받아 ppt 로 저장한다 — 1.025 → 33.20")
    void sgIsStoredAsPpt() throws Exception {
        putSalinity("""
                {"sg": 1.025}
                """).andExpect(status().isOk());

        assertThat(storedPpt())
                .as("SG 가 그대로 저장되면 염도 판정이 전부 CRITICAL 로 뜬다")
                .isEqualByComparingTo("33.20");
    }

    /**
     * 등급별 염도 3값. <b>행이 없으면 세 값 모두 {@code null}</b> 이다
     * ({@link #storedPpt()} 와 같은 이유로 {@code queryForObject} 를 쓰지 않는다).
     */
    private BigDecimal[] storedGrades() {
        return jdbc.query("""
                                SELECT salinity_normal, salinity_caution, salinity_danger
                                  FROM tank_setting WHERE tank_id = ?
                                """,
                        (rs, rowNum) -> new BigDecimal[]{
                                rs.getBigDecimal("salinity_normal"),
                                rs.getBigDecimal("salinity_caution"),
                                rs.getBigDecimal("salinity_danger")},
                        tankId)
                .stream()
                .findFirst()
                .orElse(new BigDecimal[]{null, null, null});
    }

    // =================================================================
    // 1-2. 등급별 3값 (S15P11E205-271)
    //
    //   telemetry 가 5초마다 이 세 컬럼을 읽어 수위 등급으로 하나를 고른다.
    //   비어 있으면 SALINITY 행이 통째로 안 만들어지고, 증상이
    //   "염도만 조용히 없음" 하나뿐이라 로그 없이는 찾을 수 없다.
    // =================================================================

    /**
     * 🔴 기준값과 파생 3값이 <b>같은 UPDATE 로</b> 나가야 한다. 문장을 나누면 그 사이에
     * telemetry 가 끼어들어 새 기준값 + 옛 3값 조합으로 SALINITY 행이 하나 만들어진다.
     */
    @Test
    @DisplayName("🔴 저장하면 등급별 3값이 함께 채워진다 — 30.5600 · 37.3154 · 41.2205")
    void gradesAreStoredWithBaseline() throws Exception {
        putSalinity("""
                {"sg": 1.023}
                """).andExpect(status().isOk());

        BigDecimal[] grades = storedGrades();
        assertThat(grades[0]).as("정상 — 기준 그대로").isEqualByComparingTo("30.5600");
        assertThat(grades[1]).as("주의 — × 29.0/23.75").isEqualByComparingTo("37.3154");
        assertThat(grades[2]).as("위험 — × 29.0/21.5").isEqualByComparingTo("41.2205");
    }

    /**
     * 파생값이 정본 옆에 앉아 있어서 생기는 유일한 위험이 이것이다 — 기준값만 바뀌고
     * 3값이 옛 것으로 남는 상태. 그러면 화면의 기준 염도와 실제 산출되는 염도가
     * 어긋나는데 <b>예외도 로그도 없다.</b>
     */
    @Test
    @DisplayName("🔴 기준을 바꾸면 3값도 함께 바뀐다 — 한쪽만 남으면 무증상으로 어긋난다")
    void gradesFollowBaselineChange() throws Exception {
        putSalinity("""
                {"sg": 1.020}
                """).andExpect(status().isOk());
        assertThat(storedGrades()[0]).isEqualByComparingTo("26.6000");

        putSalinity("""
                {"sg": 1.025}
                """).andExpect(status().isOk());

        BigDecimal[] grades = storedGrades();
        assertThat(grades[0]).as("정상이 새 기준을 따라야 한다").isEqualByComparingTo("33.2000");
        assertThat(grades[2]).as("위험도 함께 — 33.20 × 29.0/21.5")
                .isEqualByComparingTo("44.7814");
    }

    @Test
    @DisplayName("거부된 요청은 3값도 만들지 않는다")
    void rejectedRequestLeavesGradesEmpty() throws Exception {
        putSalinity("""
                {"sg": 1.5}
                """).andExpect(status().isBadRequest());

        assertThat(storedGrades()).containsOnlyNulls();
    }

    @Test
    @DisplayName("응답은 sg 와 ppt 를 함께 준다 — 단위를 키 이름에 박는다")
    void responseCarriesBothUnits() throws Exception {
        putSalinity("""
                {"sg": 1.025}
                """)
                .andExpect(jsonPath("$.data.sg").value(1.025))
                .andExpect(jsonPath("$.data.ppt").value(33.2000))
                .andExpect(jsonPath("$.data.baselineAt").exists());
    }

    @Test
    @DisplayName("응답 data 는 정확히 세 키다 — sg · ppt · baselineAt")
    void responseShapeIsLocked() throws Exception {
        // ⛔ 깨졌다면 응답에 필드를 추가한 것이다. FE 계약이므로 되돌려라.
        putSalinity("""
                {"sg": 1.023}
                """)
                .andExpect(jsonPath("$.data").value(aMapWithSize(3)));
    }

    @Test
    @DisplayName("저장한 값이 조회에서 되살아난다")
    void savedValueIsReadBack() throws Exception {
        putSalinity("""
                {"sg": 1.026}
                """).andExpect(status().isOk());

        // 26.60 + (1.026 − 1.020) × 1320 = 34.52
        getSalinity()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ppt").value(34.5200));
    }

    // =================================================================
    // 2. 값이 없는 상태 — 404 가 아니다
    // =================================================================

    /**
     * 어항은 존재하고 접근 권한도 있다. 없는 것은 <b>값</b>이다.
     * 404 를 주면 FE 가 오류 화면으로 분기하는데, 그때 띄워야 하는 것은 입력 폼이다.
     */
    @Test
    @DisplayName("🔴 설정된 적 없으면 세 값이 null 인 200 이다 — 404 가 아니다")
    void unsetBaselineIsOkWithNulls() throws Exception {
        getSalinity()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sg").doesNotExist())
                .andExpect(jsonPath("$.data.ppt").doesNotExist())
                .andExpect(jsonPath("$.data.baselineAt").doesNotExist());
    }

    /**
     * 행은 있는데 염도만 없는 경우. 자동제어나 급여 설정을 먼저 저장하면 이 상태가 된다 —
     * 그 API 들이 {@code tank_setting} 행을 만들면서 {@code baseline_salinity} 는 NULL 로 남긴다.
     */
    @Test
    @DisplayName("행은 있고 염도만 NULL 이어도 200 이다")
    void rowWithoutSalinityIsOkWithNulls() throws Exception {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
        jdbc.update("""
                INSERT INTO tank_setting (tank_id, auto_control_temperature, updated_at)
                VALUES (?, TRUE, ?)
                """, tankId, now);

        getSalinity()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ppt").doesNotExist());
    }

    // =================================================================
    // 3. 도메인 경계 — 남의 컬럼을 건드리지 않는다
    // =================================================================

    /**
     * 🔴 염도 저장이 자동제어를 끄면 사용자가 켜 둔 제어가 조용히 사라진다.
     * {@code tank_setting} 은 어항당 1행이라 upsert 가 같은 행을 건드리므로 실수하기 쉽다.
     */
    @Test
    @DisplayName("🔴 PUT 이 자동제어·급여 컬럼을 건드리지 않는다")
    void putKeepsOtherDomainColumns() throws Exception {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
        jdbc.update("""
                INSERT INTO tank_setting (tank_id, auto_control_temperature, auto_control_ph_ammonia,
                                          auto_control_water_level, auto_control_feed,
                                          feed_time, feed_amount_g, updated_at)
                VALUES (?, TRUE, TRUE, TRUE, TRUE, '18:00:00', 0.50, ?)
                """, tankId, now);

        putSalinity("""
                {"sg": 1.023}
                """).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("""
                SELECT auto_control_temperature AND auto_control_ph_ammonia
                   AND auto_control_water_level AND auto_control_feed
                  FROM tank_setting WHERE tank_id = ?
                """, Boolean.class, tankId))
                .as("자동제어 네 축이 모두 켜진 채로 남아야 한다")
                .isTrue();

        assertThat(jdbc.queryForObject(
                "SELECT feed_amount_g FROM tank_setting WHERE tank_id = ?", BigDecimal.class, tankId))
                .as("급여량도 그대로")
                .isEqualByComparingTo("0.50");
    }

    @Test
    @DisplayName("두 번 저장해도 어항당 1행이다 — 두 번째는 UPDATE")
    void secondPutUpdatesSameRow() throws Exception {
        putSalinity("""
                {"sg": 1.021}
                """).andExpect(status().isOk());
        putSalinity("""
                {"sg": 1.025}
                """).andExpect(status().isOk());

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM tank_setting WHERE tank_id = ?", Long.class, tankId))
                .isEqualTo(1);
        assertThat(storedPpt()).isEqualByComparingTo("33.20");
    }

    // =================================================================
    // 4. 검증 — 온보딩과 같은 범위여야 한다
    // =================================================================

    /**
     * 온보딩({@code OnboardingCreateRequest.salinity})과 <b>같은 1.0~1.1</b> 이다.
     * 두 입구가 다른 범위를 허용하면 온보딩이 거부하는 값을 수정 화면이 받아들이고,
     * 그 값이 그대로 판정에 들어간다.
     */
    @Test
    @DisplayName("범위를 벗어난 SG 는 400 — 온보딩과 같은 1.0~1.1")
    void outOfRangeSgIsRejected() throws Exception {
        putSalinity("""
                {"sg": 0.9}
                """).andExpect(status().isBadRequest());
        putSalinity("""
                {"sg": 1.5}
                """).andExpect(status().isBadRequest());

        assertThat(storedPpt()).as("거부된 값이 저장되면 안 된다").isNull();
    }

    @Test
    @DisplayName("sg 를 빼면 400 — null 은 '지우기' 인지 '실수' 인지 구분할 수 없다")
    void missingSgIsRejected() throws Exception {
        putSalinity("{}").andExpect(status().isBadRequest());
    }

    // =================================================================
    // 5. 인가 — PUBLIC_PATHS 가 이 경로를 지켜주지 않는다
    // =================================================================

    @Test
    @DisplayName("구성원이 아니면 403 이고 값이 바뀌지 않는다")
    void strangerIsForbidden() throws Exception {
        putSalinity("""
                {"sg": 1.025}
                """, strangerId).andExpect(status().isForbidden());

        assertThat(storedPpt()).isNull();
    }

    @Test
    @DisplayName("없는 어항은 404")
    void missingTankIsNotFound() throws Exception {
        mockMvc.perform(get(PATH.formatted(999_999_999L)).header("X-User-Id", ownerId))
                .andExpect(status().isNotFound());
    }

    // =================================================================
    // 픽스처
    // =================================================================

    private long createUser(String email, String nickname) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
        jdbc.update("""
                INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                VALUES (?, 'test-hash', ?, 'ACTIVE', ?, ?)
                """, email, nickname, now, now);

        // LAST_INSERT_ID() 는 커넥션 단위라 풀에서 다른 커넥션이 나오면 틀린 값을 준다.
        return jdbc.queryForObject(
                "SELECT user_id FROM `user` WHERE email = ?", Long.class, email);
    }

    private void addMember(long tank, long user) {
        jdbc.update("""
                INSERT INTO tank_member (tank_id, user_id, created_at)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE tank_id = tank_id
                """, tank, user, Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC)));
    }

    private long createTank(long owner, String name) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
        jdbc.update("""
                INSERT INTO tank (owner_id, name, created_at, updated_at)
                VALUES (?, ?, ?, ?)
                """, owner, name, now, now);

        return jdbc.queryForObject(
                "SELECT tank_id FROM tank WHERE name = ?", Long.class, name);
    }
}
