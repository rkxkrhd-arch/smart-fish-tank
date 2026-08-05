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
 * {@code -229} 어항 설정 API — 자동제어 4개 값의 저장·조회.
 *
 * <h2>왜 tanksetting 이 아니라 onboarding 패키지에 있나</h2>
 *
 * <b>MySQL 컨테이너를 하나 더 띄우지 않기 위해서다.</b> {@link OnboardingTestSupport} 가
 * 이미 {@code @SpringBootTest} 컨텍스트와 컨테이너를 들고 있는데 그 클래스가 package-private 이라
 * 다른 패키지에서는 상속할 수 없다. 새 {@code @SpringBootTest} 를 만들면 프로퍼티가 같아도
 * 컨테이너가 하나 더 뜬다.
 *
 * <p>랩탑 메모리가 5.8G(여유 1.5G)인데 세션 여덟 개가 병렬로 돈다.
 * 테스트 클래스마다 컨테이너를 띄우면 전체 테스트가 랩탑을 멈춘다 —
 * {@code NotificationSettingApiTest}({@code -190})가 같은 이유로 같은 선택을 했다.
 *
 * <p>검증 대상이 온보딩과 실제로 맞닿아 있기도 하다 — {@code tank_setting} 행은
 * 온보딩에서 염도를 넣은 어항에만 생기고, 이 API 는 <b>행이 없는 경우</b>를 처리해야 한다.
 *
 * <h2>왜 슬라이스가 아니라 전체 컨텍스트인가</h2>
 * 위험이 계층 <b>사이</b>에 있다 — {@code SecurityConfig.PUBLIC_PATHS},
 * {@code GlobalExceptionHandler} 의 404/403/400 분기, {@code X-User-Id} 헤더 바인딩,
 * 그리고 {@code INSERT ... ON DUPLICATE KEY UPDATE} 의 실제 MySQL 동작.
 * H2 로 바꾸면 upsert 문법과 외래키 동작이 달라 검증이 무의미해진다.
 *
 * <p>MQTT 는 {@link OnboardingTestSupport} 가 이미 꺼 두었다. 이 MR 은 발행 자체가 없지만
 * (발행 계층이 의도된 no-op 이다) 로컬 브로커는 1883 포트 하나를 여러 세션이 공유하므로
 * 꺼져 있는 편이 안전하다.
 *
 * <p>이 클래스는 어항·사용자를 직접 만들고 지우지 않는다. 온보딩 테스트들의 행 수 검증은
 * 전부 메서드 안의 before/after 차분이라 여기서 남긴 행이 그쪽 기대값을 흔들지 않는다.
 */
@DisplayName("어항 설정 API")
class TankSettingApiTest extends OnboardingTestSupport {

    private static final String PATH = "/api/v1/tanks/%d/settings";

    /** 네 키가 모두 든 정상 요청. */
    private static final String ALL_KEYS = """
            {"autoControl":{"temperature":true,"phAmmonia":false,"waterLevel":false}}
            """;

    private long ownerId;
    private long strangerId;
    private long tankId;

    @BeforeEach
    void createFixtures() {
        // 데모 시드에 기대지 않고 매번 새로 만든다. 시드의 tank_id 는 환경마다 다르고,
        // 다른 테스트가 같은 행을 건드리면 기대값이 실행 순서에 따라 흔들린다.
        String unique = String.valueOf(System.nanoTime());
        ownerId = createUser("owner-" + unique + "@e205.com", "주인");
        strangerId = createUser("stranger-" + unique + "@e205.com", "남");
        tankId = createTank(ownerId, "setting-test-" + unique);

        // 권한 기준이 tank_member 라 구성원 행이 있어야 한다. 온보딩도 소유자를 자기 어항의
        // 구성원으로 넣는다(OnboardingService — insertTankMember(myTankId, userId)).
        // 이 줄을 빼면 소유자조차 403 을 받는다.
        addMember(tankId, ownerId);
    }

    // =================================================================
    // 조회
    // =================================================================

    /**
     * 🔴 {@code false} 3개였던 기대값을 {@code true} 3개로 뒤집었다 (S15P11E205-245).
     *
     * <p>폴백이 {@code AutoControlSettings.allOff()} 에서 {@code allOn()} 으로 바뀌었다.
     * 근거는 그 메서드 javadoc 에 있다 — 요약하면 <b>행이 없을 때 기기가 실제로 하는 일이
     * "전부 켜짐"</b> 이다. 행이 없으면 {@code control/config} 를 발행한 적이 없고,
     * 그러면 펌웨어는 자기 {@code DEFAULT_AUTO_CONTROL}(2026-08-05 부터 전부 {@code True})로 돈다.
     *
     * <p>이 테스트가 지키는 것은 값 자체가 아니라 <b>404 가 아니라는 것</b>과
     * <b>조회가 행을 만들지 않는다는 것</b>이다. 그 둘은 그대로다.
     */
    @Test
    @DisplayName("설정 행이 없는 어항도 200 이고 자동제어가 전부 true 다")
    void returnsDefaultsWhenNoSettingRow() throws Exception {
        // tank_setting 행은 온보딩에서 염도를 넣은 어항에만 생긴다.
        // 404 를 주면 염도를 건너뛴 사용자가 설정 화면을 못 연다.
        assertThat(settingRowCount()).isZero();

        mockMvc.perform(get(PATH.formatted(tankId)).header("X-User-Id", ownerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.autoControl.temperature").value(true))
                .andExpect(jsonPath("$.data.autoControl.phAmmonia").value(true))
                .andExpect(jsonPath("$.data.autoControl.waterLevel").value(true));

        assertThat(settingRowCount()).as("조회는 행을 만들지 않는다").isZero();
    }

    // =================================================================
    // 변경
    // =================================================================

    @Test
    @DisplayName("PUT 으로 저장한 네 값이 GET 에 그대로 나온다")
    void savedValuesAreReadBack() throws Exception {
        putSettings(ALL_KEYS).andExpect(status().isOk());

        mockMvc.perform(get(PATH.formatted(tankId)).header("X-User-Id", ownerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoControl.temperature").value(true))
                .andExpect(jsonPath("$.data.autoControl.phAmmonia").value(false))
                .andExpect(jsonPath("$.data.autoControl.waterLevel").value(false));
    }

    @Test
    @DisplayName("설정 행이 없어도 PUT 이 행을 만들고, 두 번째 PUT 은 같은 행을 덮어쓴다")
    void putUpsertsSingleRow() throws Exception {
        assertThat(settingRowCount()).isZero();

        putSettings(ALL_KEYS).andExpect(status().isOk());
        assertThat(settingRowCount()).as("없으면 만든다").isEqualTo(1);

        putSettings("""
                {"autoControl":{"temperature":false,"phAmmonia":true,"waterLevel":true}}
                """).andExpect(status().isOk());

        assertThat(settingRowCount()).as("어항당 1행 — 두 번째는 INSERT 가 아니라 UPDATE").isEqualTo(1);
        mockMvc.perform(get(PATH.formatted(tankId)).header("X-User-Id", ownerId))
                .andExpect(jsonPath("$.data.autoControl.temperature").value(false))
                .andExpect(jsonPath("$.data.autoControl.phAmmonia").value(true));
    }

    @Test
    @DisplayName("다른 도메인의 컬럼은 PUT 이 건드리지 않는다")
    void putKeepsOtherDomainColumns() throws Exception {
        // 온보딩이 남긴 염도가 설정 변경으로 지워지면 염분 추정의 기준값이 사라진다.
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
        jdbc.update("""
                INSERT INTO tank_setting (tank_id, baseline_salinity, baseline_at, updated_at)
                VALUES (?, ?, ?, ?)
                """, tankId, new BigDecimal("1.0230"), now, now);

        putSettings(ALL_KEYS).andExpect(status().isOk());

        BigDecimal salinity = jdbc.queryForObject(
                "SELECT baseline_salinity FROM tank_setting WHERE tank_id = ?",
                BigDecimal.class, tankId);
        assertThat(salinity).isEqualByComparingTo("1.0230");
    }

    // =================================================================
    // 계약 고정 — 이 MR 의 핵심 방어선
    // =================================================================

    @Test
    @DisplayName("응답 data 의 최상위 키는 autoControl 하나뿐이고 그 안은 정확히 세 키다")
    void responseShapeIsLocked() throws Exception {
        // ⛔ 이 테스트가 깨졌다면 응답에 필드를 추가한 것이다. 되돌려라.
        //    S15P11E205-249 부터 ph·ammonia 가 phAmmonia 한 축으로 합쳐져 세 키다.
        //    MQTT 페이로드는 여전히 네 키이고, 그 펼치기는 ControlConfigMessage 가 한다 —
        //    TankSettingPublisherTest 가 그쪽 모양을 고정한다.
        //    이 응답 모양과 MQTT 모양은 이제 의도적으로 다르다. 하나로 되돌리지 마라.
        putSettings(ALL_KEYS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(aMapWithSize(1)))
                .andExpect(jsonPath("$.data.autoControl").value(aMapWithSize(3)))
                .andExpect(jsonPath("$.data.autoControl.temperature").exists())
                .andExpect(jsonPath("$.data.autoControl.phAmmonia").exists())
                .andExpect(jsonPath("$.data.autoControl.waterLevel").exists());
    }

    // =================================================================
    // 검증 · 권한
    // =================================================================

    @Test
    @DisplayName("autoControl 에 키가 하나라도 빠지면 400 이다")
    void missingKeyIsRejected() throws Exception {
        // primitive boolean 이었다면 여기서 400 이 아니라 false 로 저장된다.
        // 켜 둔 자동제어가 조용히 꺼지는 사고라 반드시 400 이어야 한다.
        putSettings("""
                {"autoControl":{"temperature":true,"phAmmonia":false}}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("C001"));

        assertThat(settingRowCount()).as("검증 실패는 저장되지 않는다").isZero();
    }

    @Test
    @DisplayName("autoControl 자체가 없으면 400 이다")
    void missingAutoControlIsRejected() throws Exception {
        putSettings("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));
    }

    @Test
    @DisplayName("소유자가 아니어도 구성원이면 설정을 바꿀 수 있다")
    void memberWhoIsNotOwnerCanUpdate() throws Exception {
        // 🔴 이 테스트가 이 MR 에서 가장 중요하다.
        //    자동제어 설정이 의미를 갖는 어항은 하드웨어가 달린 센서 어항(tank 1) 하나뿐인데,
        //    그 어항의 owner 는 로그인 불가 자리표시자 계정(V2 시드 user 1)이고
        //    실사용자는 전부 구성원으로만 들어간다. 소유권 기준으로 막으면
        //    실사용자 전원이 403 을 받아 기능이 통째로 죽는다.
        long member = createUser("member-" + System.nanoTime() + "@e205.com", "구성원");
        addMember(tankId, member);

        mockMvc.perform(put(PATH.formatted(tankId))
                        .header("X-User-Id", member)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ALL_KEYS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoControl.temperature").value(true));
    }

    @Test
    @DisplayName("구성원이 아니면 설정을 바꿀 수 없다 (403)")
    void updatingOthersTankIsForbidden() throws Exception {
        mockMvc.perform(put(PATH.formatted(tankId))
                        .header("X-User-Id", strangerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ALL_KEYS))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("T002"));

        assertThat(settingRowCount()).as("거부된 요청은 저장되지 않는다").isZero();
    }

    @Test
    @DisplayName("구성원이 아니면 조회도 403 이다")
    void readingOthersTankIsForbidden() throws Exception {
        // 접근 검사를 설정 조회보다 먼저 해야 한다. 순서가 바뀌면 남의 어항에 대해서도
        // 설정 존재 여부가 응답 차이로 새어 나간다.
        mockMvc.perform(get(PATH.formatted(tankId)).header("X-User-Id", strangerId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("T002"));
    }

    @Test
    @DisplayName("없는 어항이면 404 다")
    void unknownTankIsNotFound() throws Exception {
        Long missing = jdbc.queryForObject(
                "SELECT COALESCE(MAX(tank_id), 0) + 1000 FROM tank", Long.class);

        mockMvc.perform(get(PATH.formatted(missing)).header("X-User-Id", ownerId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("T001"));
    }

    @Test
    @DisplayName("X-User-Id 가 없으면 400 이다")
    void missingUserHeaderIsRejected() throws Exception {
        // required=false 나 defaultValue 를 쓰면 헤더를 빠뜨린 요청이 남의 어항을 바꾼다.
        mockMvc.perform(get(PATH.formatted(tankId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("C001"));
    }

    // =================================================================
    // 도우미
    // =================================================================

    private ResultActions putSettings(String body) throws Exception {
        return mockMvc.perform(put(PATH.formatted(tankId))
                .header("X-User-Id", ownerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private long settingRowCount() {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM tank_setting WHERE tank_id = ?", Long.class, tankId);
        return count == null ? 0 : count;
    }

    private long createUser(String email, String nickname) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
        jdbc.update("""
                INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                VALUES (?, 'test-hash', ?, 'ACTIVE', ?, ?)
                """, email, nickname, now, now);

        // LAST_INSERT_ID() 는 커넥션 단위라 풀에서 다른 커넥션이 나오면 틀린 값을 준다.
        // 유니크 키인 email 로 되찾는 것이 안전하다.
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
