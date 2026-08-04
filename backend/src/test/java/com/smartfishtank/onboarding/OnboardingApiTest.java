package com.smartfishtank.onboarding;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 온보딩 API 개별 검증 — 루프({@link OnboardingLoopTest})가 한 줄기로 훑고 지나간 곳의
 * 갈래(실패 경로·선택값·경계)를 따로 고정한다.
 *
 * <p>슬라이스 선택 근거와 컨테이너·컨텍스트 공유는 {@link OnboardingTestSupport} 에 적었다.
 */
class OnboardingApiTest extends OnboardingTestSupport {

    // =================================================================
    // 🔴 롤백 — 없는 어종이면 아무것도 남지 않는다
    // =================================================================

    /**
     * 어종 검증이 INSERT 뒤로 밀리면 고아 {@code user} 가 쌓인다.
     * <b>그때도 응답은 똑같이 4xx 라</b> 상태코드만 보는 테스트는 그대로 통과한다.
     * 그래서 다섯 테이블의 행 수를 요청 전후로 비교한다 — 이게 이 테스트의 존재 이유다.
     */
    @Test
    @DisplayName("없는 어종이면 4xx 이고 어떤 행도 남지 않는다")
    void unknownSpeciesLeavesNoRows() throws Exception {
        RowCounts before = countRows();

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"salinity": 1.023, "volumeLiter": 60,
                                 "livestock": [{"speciesId": %d, "quantity": 1}]}
                                """.formatted(missingSpeciesId())))
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("S001"));

        assertThat(countRows()).as("user·tank·tank_member·tank_livestock·tank_setting 전부 그대로").isEqualTo(before);
    }

    /** 어종이 여러 개일 때 하나만 없어도 전건이 막혀야 한다 — 부분 저장은 없다. */
    @Test
    @DisplayName("어종 중 하나만 없어도 전부 롤백된다")
    void oneUnknownSpeciesRollsBackEverything() throws Exception {
        long existingSpecies = speciesIds(1).get(0);
        RowCounts before = countRows();

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"volumeLiter": 60, "livestock": [
                                  {"speciesId": %d, "quantity": 2},
                                  {"speciesId": %d, "quantity": 1}
                                ]}
                                """.formatted(existingSpecies, missingSpeciesId())))
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.error.code").value("S001"));

        assertThat(countRows()).isEqualTo(before);
    }

    // =================================================================
    // 염도 — 선택값
    // =================================================================

    @Test
    @DisplayName("염도를 보내면 tank_setting 에 저장된다")
    void salinityIsStoredInTankSetting() throws Exception {
        Session session = onboard("""
                {"salinity": 1.0250, "volumeLiter": 60, "livestock": [{"speciesId": %d}]}
                """.formatted(speciesIds(1).get(0)));

        // 🔴 입력은 SG 1.025 인데 저장은 ppt 33.20 이다 (S15P11E205-248).
        //    1.025 는 환산 앵커의 상단이라 정확히 33.20 으로 떨어진다
        //    (V3__seed_marine_species.sql:14 — "25C 기준: SG 1.025 = 33.20 ppt").
        //    판정 구간이 marine_species(ppt)에서 오므로 단위를 맞춰야 한다.
        assertThat(baselineSalinity(session.myTankId()))
                .as("SG 입력을 ppt 로 환산해 저장한다 — SalinityUnits.ANCHOR_HIGH 와 같은 값")
                .isEqualByComparingTo("33.20");
    }

    /** FE 가 한때 범위에서 뺐다가 다시 넣은 값이다. 안 보내도 온보딩은 성립해야 한다. */
    @Test
    @DisplayName("염도를 빼면 201 이고 tank_setting 행이 생기지 않는다")
    void omittedSalinityCreatesNoTankSetting() throws Exception {
        long settingsBefore = count("tank_setting");

        Session session = onboard("""
                {"volumeLiter": 60, "livestock": [{"speciesId": %d}]}
                """.formatted(speciesIds(1).get(0)));

        assertThat(count("tank_setting")).isEqualTo(settingsBefore);
        assertThat(baselineSalinity(session.myTankId())).isNull();
    }

    @Test
    @DisplayName("염도가 범위를 벗어나면 400")
    void salinityOutOfRangeIsRejected() throws Exception {
        long species = speciesIds(1).get(0);
        expectBadRequest("""
                {"salinity": 0.9, "volumeLiter": 60, "livestock": [{"speciesId": %d}]}
                """.formatted(species));
        expectBadRequest("""
                {"salinity": 1.2, "volumeLiter": 60, "livestock": [{"speciesId": %d}]}
                """.formatted(species));
    }

    // =================================================================
    // 알림 배선 — 갈래 검증 (본줄기는 OnboardingLoopTest)
    // =================================================================

    /** 데모 시드가 이미 {@code (1,1)} 을 갖고 있어도 온보딩이 유니크 제약에 걸려 죽지 않는다. */
    @Test
    @DisplayName("센서 어항 구성원 중복은 조용히 무시된다")
    void duplicateSensorTankMembershipIsIgnored() throws Exception {
        String body = """
                {"volumeLiter": 40, "livestock": [{"speciesId": %d}]}
                """.formatted(speciesIds(1).get(0));

        Session first = onboard(body);
        Session second = onboard(body);

        assertThat(second.userId()).isNotEqualTo(first.userId());
        assertThat(second.sensorTankId()).isEqualTo(first.sensorTankId());
        assertThat(isMember(second.sensorTankId(), second.userId())).isTrue();
    }

    // =================================================================
    // 생성
    // =================================================================

    @Test
    @DisplayName("온보딩하면 201 과 세 어항번호를 돌려준다")
    void onboardingReturnsCreatedWithThreeIds() throws Exception {
        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"volumeLiter": 60, "livestock": [{"speciesId": %d, "quantity": 3}]}
                                """.formatted(speciesIds(1).get(0))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.userId").isNotEmpty())
                .andExpect(jsonPath("$.data.myTankId").isNotEmpty())
                .andExpect(jsonPath("$.data.sensorTankId").isNotEmpty());
    }

    @Test
    @DisplayName("요청한 어종과 마릿수가 그대로 저장된다")
    void requestedSpeciesAndQuantitiesAreStored() throws Exception {
        List<Long> species = speciesIds(2);

        Session session = onboard("""
                {"volumeLiter": 120, "livestock": [
                  {"speciesId": %d, "quantity": 3},
                  {"speciesId": %d, "quantity": 5}
                ]}
                """.formatted(species.get(0), species.get(1)));

        List<Map<String, Object>> livestock = jdbc.queryForList(
                "SELECT species_id, quantity FROM tank_livestock WHERE tank_id = ? ORDER BY species_id",
                session.myTankId());

        assertThat(livestock).hasSize(2);
        assertThat(livestock.get(0)).containsEntry("species_id", species.get(0)).containsEntry("quantity", 3);
        assertThat(livestock.get(1)).containsEntry("species_id", species.get(1)).containsEntry("quantity", 5);

        assertThat(jdbc.queryForObject("SELECT volume_liter FROM tank WHERE tank_id = ?",
                Integer.class, session.myTankId())).isEqualTo(120);
    }

    /** {@code quantity} 를 안 보내면 1. {@code tank_livestock.quantity} DB 기본값과 같은 값이다. */
    @Test
    @DisplayName("마릿수를 생략하면 1 이 된다")
    void omittedQuantityDefaultsToOne() throws Exception {
        Session session = onboard("""
                {"volumeLiter": 60, "livestock": [{"speciesId": %d}]}
                """.formatted(speciesIds(1).get(0)));

        assertThat(jdbc.queryForObject("SELECT quantity FROM tank_livestock WHERE tank_id = ?",
                Integer.class, session.myTankId())).isEqualTo(1);
    }

    // =================================================================
    // 조회
    // =================================================================

    @Test
    @DisplayName("있는 사용자를 조회하면 생성 때와 같은 값이 나온다")
    void lookupReturnsSameValuesAsCreation() throws Exception {
        Session created = onboard("""
                {"salinity": 1.022, "volumeLiter": 60, "livestock": [{"speciesId": %d, "quantity": 1}]}
                """.formatted(speciesIds(1).get(0)));

        mockMvc.perform(get("/api/v1/users/{userId}", created.userId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.userId").value(created.userId()))
                .andExpect(jsonPath("$.data.myTankId").value(created.myTankId()))
                .andExpect(jsonPath("$.data.sensorTankId").value(created.sensorTankId()));
    }

    /** 숫자가 아니면 404 가 아니라 400 이다 — 앱에는 "404 또는 400 이면 지우고 온보딩" 으로 안내한다. */
    @Test
    @DisplayName("숫자가 아닌 아이디는 400 · C001")
    void nonNumericIdIsBadRequest() throws Exception {
        mockMvc.perform(get("/api/v1/users/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("C001"));
    }

    // =================================================================
    // 입력 검증
    // =================================================================

    @Test
    @DisplayName("어종이 빈 배열이면 400")
    void emptyLivestockIsRejected() throws Exception {
        expectBadRequest("""
                {"volumeLiter": 60, "livestock": []}
                """);
    }

    @Test
    @DisplayName("용량이 없으면 400")
    void missingVolumeIsRejected() throws Exception {
        expectBadRequest("""
                {"livestock": [{"speciesId": %d, "quantity": 1}]}
                """.formatted(speciesIds(1).get(0)));
    }

    @Test
    @DisplayName("어종번호가 없으면 400")
    void missingSpeciesIdIsRejected() throws Exception {
        expectBadRequest("""
                {"volumeLiter": 60, "livestock": [{"quantity": 1}]}
                """);
    }

    /** 400 으로 걸러진 요청은 SQL 을 한 줄도 실행하지 않는다. */
    @Test
    @DisplayName("검증에 걸린 요청은 아무것도 저장하지 않는다")
    void rejectedRequestStoresNothing() throws Exception {
        RowCounts before = countRows();
        expectBadRequest("""
                {"volumeLiter": 60, "livestock": []}
                """);
        assertThat(countRows()).isEqualTo(before);
    }

    private void expectBadRequest(String body) throws Exception {
        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("C001"));
    }
}
