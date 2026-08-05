package com.smartfishtank.onboarding;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code -245} 자동제어 기본값 ON — {@code V20260807_245} 가 실제로 무엇을 남겼는지 고정한다.
 *
 * <h2>🔴 이 클래스의 첫째 목적은 마이그레이션 <b>순서</b>다</h2>
 *
 * <p>{@code application.yml} 의 {@code out-of-order: true} 때문에 Flyway 는 번호 순서를
 * 강제하지 않는다. 그래서 {@code V20260805_245} 같은 이름으로 두면
 * {@code [20260805,245] < [20260805,249]} 가 되어 <b>새 DB 에서</b>
 * {@code auto_control_ph_ammonia}(249 가 만든다)·{@code auto_control_feed}(252 가 개명한다) 가
 * 아직 없는 시점에 돌고 {@code ERROR 1054} 로 죽는다. EC2 처럼 이미 컬럼이 있는 DB 에서는
 * <b>아무 증상이 없다</b> — 팀원 로컬·평가 환경·재구축에서만 터진다.
 *
 * <p>{@link OnboardingTestSupport} 가 매 실행마다 <b>빈 MySQL 컨테이너</b>에 전체 마이그레이션을
 * 처음부터 돌린다. 순서가 틀리면 스프링 컨텍스트 부팅 자체가 실패하므로, 이 클래스가
 * 실행되는 것만으로 이미 순서 검증이다. 아래 {@link #migrationRanAfterTheColumnsExisted()} 는
 * 그 사실을 <b>단언으로 적어 두는 것</b>이다 — 실패했을 때 원인이 "순서" 라는 걸
 * 다음 사람이 곧바로 알 수 있게.
 *
 * <h2>왜 onboarding 패키지인가</h2>
 *
 * <p>{@link TankSettingApiTest} 클래스 주석과 같은 이유다 — MySQL 컨테이너를 하나 더 띄우지 않는다.
 * 검증 대상이 온보딩과 맞닿아 있기도 하다: {@code DEFAULT} 가 실제로 먹는 이유가
 * {@code OnboardingRepository.insertTankSetting} 이 자동제어 네 컬럼을 <b>명시하지 않는</b>
 * 데 있기 때문이다. 명시하면 DEFAULT 는 죽은 설정이 된다 — 그것을 지키는 것이
 * {@link #newlyOnboardedTankHasEveryAxisOn()} 이다.
 */
@DisplayName("자동제어 기본값 ON (V20260807_245)")
class TankSettingAutoControlDefaultTest extends OnboardingTestSupport {

    /** 밑줄이 점으로 바뀐 형태가 {@code flyway_schema_history.version} 에 들어간다. */
    private static final String THIS_MIGRATION = "20260807.245";

    /**
     * 이 마이그레이션보다 <b>먼저</b> 돌아야 하는 것들.
     *
     * <pre>
     * 20260804.248   tank 1 시드 행을 INSERT 한다   → 백필 대상이 존재해야 한다
     * 20260805.249   auto_control_ph_ammonia 를 만든다
     * 20260805.252   feed_active → auto_control_feed 로 개명한다
     * </pre>
     */
    private static final List<String> MUST_RUN_EARLIER =
            List.of("20260804.248", "20260805.249", "20260805.252");

    /** 네 축 전부. {@code auto_control_feed} 는 급여 도메인이지만 기본값 결정은 같다. */
    private static final List<String> AXES = List.of(
            "auto_control_temperature",
            "auto_control_ph_ammonia",
            "auto_control_water_level",
            "auto_control_feed");

    /**
     * 센서 어항. {@code V2} 가 어항을, {@code V20260804_248} 이 {@code tank_setting} 행을 만든다.
     *
     * <p>사용자가 온보딩을 거치지 않는 어항이라 <b>값을 고칠 경로가 아예 없다</b> —
     * 그래서 마이그레이션의 백필이 유일한 통로다.
     */
    private static final long SENSOR_TANK_ID = 1L;

    // =================================================================
    // ① 순서 — 이 티켓의 핵심 리스크
    // =================================================================

    @Test
    @DisplayName("🔴 빈 DB 에서 컬럼이 생긴 뒤에 돈다 — 앞서면 ERROR 1054 다")
    void migrationRanAfterTheColumnsExisted() {
        assertThat(successfulRank(THIS_MIGRATION))
                .as("이 마이그레이션이 성공으로 기록돼야 한다")
                .isNotNull();

        MUST_RUN_EARLIER.forEach(earlier -> assertThat(successfulRank(THIS_MIGRATION))
                .as("%s 는 %s 보다 뒤에 적용돼야 한다", THIS_MIGRATION, earlier)
                .isGreaterThan(successfulRank(earlier)));
    }

    // =================================================================
    // ② 컬럼 기본값 — 새 INSERT 가 켜진 채로 생긴다
    // =================================================================

    @Test
    @DisplayName("네 컬럼의 DEFAULT 가 모두 1 이다")
    void everyAxisDefaultsToOne() {
        AXES.forEach(axis -> assertThat(columnDefault(axis))
                .as("%s 의 컬럼 기본값", axis)
                .isEqualTo("1"));
    }

    /**
     * {@code DEFAULT} 가 죽은 설정이 아님을 <b>온보딩 경로로</b> 확인한다.
     *
     * <p>{@code INSERT} 문에 컬럼을 하나 추가하는 순간 이 테스트가 깨진다. 그게 의도다 —
     * 그때는 기본값의 정본이 DB 에서 Java 로 옮겨간 것이므로 같이 고쳐야 한다.
     *
     * <p>염도를 함께 보내는 이유 — {@code tank_setting} 행은 염도가 있을 때만 생긴다
     * ({@code OnboardingApiTest} 의 "염도를 빼면 행이 생기지 않는다" 가 그 동작을 고정한다).
     */
    @Test
    @DisplayName("🔴 온보딩으로 만든 새 어항은 네 축이 전부 ON 이다")
    void newlyOnboardedTankHasEveryAxisOn() throws Exception {
        Session session = onboard("""
                {"salinity": 1.023, "volumeLiter": 60, "livestock": [{"speciesId": %d, "quantity": 1}]}
                """.formatted(speciesIds(1).get(0)));

        assertThat(axesOf(session.myTankId()))
                .as("DEFAULT 1 이 실제로 박혀야 한다")
                .containsExactly(true, true, true, true);

        // 화면이 보는 값도 같아야 한다 — 응답은 세 축(급여는 다른 API)이다.
        settingsOf(session.myTankId(), session.userId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoControl.temperature").value(true))
                .andExpect(jsonPath("$.data.autoControl.phAmmonia").value(true))
                .andExpect(jsonPath("$.data.autoControl.waterLevel").value(true));
    }

    // =================================================================
    // ③ 기존 행 백필 — tank 1 시드
    // =================================================================

    /**
     * {@code DEFAULT} 는 새 {@code INSERT} 에만 적용된다. 그리고 tank 1 행을 만드는
     * {@code V20260804_248} 은 <b>이 마이그레이션보다 앞</b>이어야 하므로(①), 그 행은
     * 그때의 기본값 0 으로 생긴다. 백필이 없으면 센서 어항만 영원히 꺼진 채 남는다.
     *
     * <p>이 컨텍스트를 나눠 쓰는 다른 테스트들은 자기가 만든 어항만 쓰고 tank 1 의
     * 자동제어 컬럼에 쓰지 않는다. 온보딩의 {@code tank_setting} upsert 도
     * {@code baseline_salinity}·{@code baseline_at}·{@code updated_at} 만 갱신한다 —
     * 그래서 실행 순서에 흔들리지 않는다.
     */
    @Test
    @DisplayName("🔴 tank 1 시드 행도 네 축이 전부 ON 이다 — DEFAULT 만으로는 안 된다")
    void sensorTankSeedRowIsBackfilled() {
        assertThat(axesOf(SENSOR_TANK_ID)).containsExactly(true, true, true, true);
    }

    // =================================================================
    // 조회 도구
    // =================================================================

    private ResultActions settingsOf(long tankId, long userId) throws Exception {
        return mockMvc.perform(get("/api/v1/tanks/{tankId}/settings", tankId)
                .header("X-User-Id", userId));
    }

    /** {@link #AXES} 순서 그대로. */
    private List<Boolean> axesOf(long tankId) {
        return AXES.stream()
                .map(axis -> jdbc.queryForObject(
                        "SELECT " + axis + " FROM tank_setting WHERE tank_id = ?",
                        Boolean.class, tankId))
                .toList();
    }

    /**
     * 컬럼 기본값. {@code BOOLEAN} 은 {@code TINYINT(1)} 이라 문자열 {@code "1"} 로 보인다.
     *
     * <p>값이 아니라 스키마를 보는 이유 — 값은 이 마이그레이션의 {@code UPDATE} 로도 1 이 된다.
     * <b>앞으로 만들어지는 행</b>이 켜진 채로 생기는지는 {@code COLUMN_DEFAULT} 만이 말해준다.
     */
    private String columnDefault(String column) {
        return jdbc.queryForObject("""
                SELECT column_default
                  FROM information_schema.columns
                 WHERE table_schema = DATABASE()
                   AND table_name   = 'tank_setting'
                   AND column_name  = ?
                """, String.class, column);
    }

    /** 성공으로 기록된 마이그레이션의 적용 순번. 없으면 {@code null} 이라 단언에서 드러난다. */
    private Integer successfulRank(String version) {
        List<Integer> ranks = jdbc.queryForList("""
                SELECT installed_rank
                  FROM flyway_schema_history
                 WHERE version = ?
                   AND success = 1
                """, Integer.class, version);

        assertThat(ranks).as("%s 가 성공 기록 1건이어야 한다", version).hasSize(1);
        return ranks.get(0);
    }
}
