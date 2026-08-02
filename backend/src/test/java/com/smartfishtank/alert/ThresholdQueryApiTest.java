package com.smartfishtank.alert;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 임계값 조회 API.
 *
 * <p>여기서 고정하는 것은 <b>서버 기준이 정본</b>이라는 계약이다.
 * FE 가 하드코딩을 버리고 이 숫자를 따르기로 했으므로(2026-08-02), 이 응답이 흔들리면
 * 앱 화면과 알림이 다시 갈라진다.
 */
class ThresholdQueryApiTest extends AlertQueryTestSupport {

    /**
     * 흰동가리 도감 24.0~26.0 · 여유폭 1.0 → 정상 24.0~26.0 · 주의 바깥 경계 23.0~27.0.
     *
     * <p>이 숫자가 정본인 근거는 HW 펌웨어 상수가 그대로 재현된다는 것이다 —
     * 급여 잠금 27.0 = 도감 상한 + 여유폭, 급여 해제 26.0 = 도감 상한.
     */
    @Test
    @DisplayName("수온 구간은 도감 교집합 ± 여유폭이다 — HW 급여 잠금선 27.0 과 맞는다")
    void temperatureBandComesFromSpeciesRange() throws Exception {
        long[] ids = insertUserWithTank();
        insertLivestock(ids[1], speciesIdByName("흰동가리"));

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/thresholds").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='TEMPERATURE')].kind")
                        .value("RANGE"))
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='TEMPERATURE')].normalMin")
                        .value(24.0))
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='TEMPERATURE')].normalMax")
                        .value(26.0))
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='TEMPERATURE')].cautionMin")
                        .value(23.0))
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='TEMPERATURE')].cautionMax")
                        .value(27.0))
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='TEMPERATURE')].unit")
                        .value("℃"));
    }

    /**
     * 암모니아는 구간이 아니라 등급 목록이다. 색상 센서가 시약의 반응 색을 읽어
     * <b>등급만</b> 판정하기 때문에 min/max 로 표현할 수 없다.
     */
    @Test
    @DisplayName("암모니아는 kind=GRADE 이고 4단계 목록이다 · stage 를 함께 준다")
    void ammoniaIsGradeList() throws Exception {
        long[] ids = insertUserWithTank();

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/thresholds").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='AMMONIA')].kind").value("GRADE"))
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='AMMONIA')].grades.length()")
                        .value(4))
                // FE 는 이미 stage 로 색을 정한다. 함께 주면 변환표를 앱에 또 만들 필요가 없다.
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='AMMONIA')].grades[3].grade")
                        .value("TOXIC"))
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='AMMONIA')].grades[3].stage")
                        .value("DANGER"))
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='AMMONIA')].grades[3].label")
                        .value("위험"));
    }

    /**
     * 임계값은 <b>도감에서 계산</b>하므로 센서 데이터가 한 행도 없어도 응답한다.
     * 운영에서 pH·암모니아 데이터가 아예 들어오지 않는데(2026-08-01 실측) 기준은 내려줘야 한다 —
     * 값이 없다는 사실은 {@code /sensors/latest} 가 이미 말한다.
     */
    @Test
    @DisplayName("센서 데이터가 0행이어도 임계값은 나온다 — 도감 계산이라 측정과 무관하다")
    void thresholdsDoNotDependOnSensorData() throws Exception {
        long[] ids = insertUserWithTank();
        insertLivestock(ids[1], speciesIdByName("흰동가리"));

        // sensor_reading 을 한 행도 넣지 않았다.
        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/thresholds").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sensors[?(@.sensorType=='TEMPERATURE')]").exists());
    }

    /**
     * 어종이 없으면 도감 기반 센서(수온·pH)가 빠진다. 오류가 아니라
     * "그 센서는 판정하지 않는다" 는 정상 상태다 — 온보딩으로 만든 어항은 어종이 0행일 수 있다.
     *
     * <p>암모니아는 남는다. 그 기준은 도감이 아니라 <b>고정값</b>이라 어종과 무관하다.
     */
    @Test
    @DisplayName("어종이 없으면 수온·pH 가 빠지고 암모니아만 남는다 — 500 이 아니다")
    void noSpeciesLeavesAmmoniaOnly() throws Exception {
        long[] ids = insertUserWithTank();

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/thresholds").header("X-User-Id", ids[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sensors.length()").value(1))
                .andExpect(jsonPath("$.data.sensors[0].sensorType").value("AMMONIA"));
    }

    @Test
    @DisplayName("어항 구성원이 아니면 403 이다")
    void nonMemberGetsForbidden() throws Exception {
        long[] ids = insertUserWithTank();
        long outsider = insertUser();

        mockMvc.perform(get("/api/v1/tanks/" + ids[1] + "/thresholds").header("X-User-Id", outsider))
                .andExpect(status().isForbidden());
    }
}
