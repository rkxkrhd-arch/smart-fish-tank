package com.smartfishtank.onboarding;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.smartfishtank.notification.repository.PushTokenRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 온보딩 테스트 공통 바탕 — 컨테이너 하나·컨텍스트 하나를 하위 클래스가 나눠 쓴다.
 *
 * <h2>왜 {@code @SpringBootTest} + {@code MockMvc} 인가</h2>
 *
 * <ul>
 *   <li>{@code @DataJpaTest} 는 JPA 슬라이스다. {@code OnboardingRepository} 는 엔티티가 아니라
 *       {@code JdbcTemplate} 이고 컨트롤러·{@code GlobalExceptionHandler} 도 안 뜬다.</li>
 *   <li>{@code @JdbcTest} 는 SQL 까지는 되지만 HTTP 계층이 없다. 404/400 분기와
 *       <b>SecurityConfig 의 PUBLIC_PATHS</b> 가 통째로 빠진다. {@code /api/v1/users} 두 줄 중
 *       하나만 지워도 컨트롤러가 아예 호출되지 않는데, 슬라이스는 그걸 절대 못 잡는다.</li>
 *   <li>루프의 끝점인 {@code PushTokenRepository.findFcmTokensByTankId} 는 JPA 리포지토리라
 *       JdbcTemplate 슬라이스에 없다. 그리고 루프 중간의 {@code POST /api/v1/push-tokens} 는
 *       <b>온보딩과 다른 도메인의 컨트롤러</b>다 — 어떤 슬라이스로도 한 테스트에 못 담는다.</li>
 * </ul>
 *
 * 이 기능의 위험은 전부 계층 <b>사이</b>(트랜잭션 · 보안 경로 · 어항 구성원 조인)에 있다.
 * 그래서 전체 컨텍스트다.
 *
 * <p>DB 는 {@code PushTokenRepositoryTest} 와 같은 관례로 Testcontainers MySQL 이다.
 * H2 로 바꾸면 ENUM·외래키 동작이 달라 롤백 검증이 무의미해진다.
 * MQTT 만 끈다 — 브로커가 없으면 {@code ApplicationReadyEvent} 에서 연결 실패 로그가 뜬다.
 *
 * <p>{@code @SpringBootTest} 와 컨테이너를 이 바탕에 두는 이유는 {@link OnboardingLoopTest} 와
 * {@link OnboardingApiTest} 가 설정이 같아서다 — 컨텍스트 캐시와 컨테이너를 그대로 공유해
 * MySQL 을 두 번 띄우지 않는다. ({@code OnboardingSensorTankFallbackTest} 는 {@code device} 를
 * REVOKED 로 바꿔야 해서 일부러 이 바탕을 쓰지 않는다. 그 상태가 새면 여기 기대값이
 * 실행 순서에 따라 흔들린다.)
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "mqtt.enabled=false",
        "fcm.enabled=false"
})
@AutoConfigureMockMvc
abstract class OnboardingTestSupport {

    /**
     * 싱글턴 컨테이너 — {@code @Testcontainers} + {@code @Container} 를 쓰지 않는다.
     *
     * <p>그 조합은 컨테이너 수명이 <b>클래스 단위</b>다. 하위 클래스가 static 필드 하나를
     * 나눠 쓰면 먼저 끝난 클래스의 {@code afterAll} 이 컨테이너를 내려버리고,
     * 캐시된 스프링 컨텍스트만 남은 다음 클래스가 죽은 포트로 붙어
     * {@code CommunicationsException: Connection refused} 로 무너진다(실제로 겪었다).
     * 직접 start 해 JVM 수명으로 두면 컨텍스트 캐시와 수명이 맞는다. 정리는 Ryuk 이 한다.
     */
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    static {
        MYSQL.start();
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected PushTokenRepository pushTokenRepository;

    // =================================================================
    // 어종 — 절대 하드코딩하지 않는다
    // =================================================================

    /**
     * 실제로 존재하는 {@code species_id} 를 필요한 만큼 가져온다.
     *
     * <p>🔴 번호를 박으면 안 된다. {@code marine_species.species_id} 는 AUTO_INCREMENT 라
     * 시드 적용 순서에 따라 밀린다 — 같은 흰동가리가 EC2 에서는 39, 로컬에서는 36 이다
     * (둘 다 37종). DB 를 다시 만들면 또 바뀐다. 박아두면 다른 환경에서 조용히 깨진다.
     */
    protected List<Long> speciesIds(int count) {
        List<Long> ids = jdbc.queryForList(
                "SELECT species_id FROM marine_species ORDER BY species_id LIMIT " + count, Long.class);
        assertThat(ids).as("marine_species 시드가 %d종 이상 있어야 한다", count).hasSize(count);
        return ids;
    }

    /** 확실히 없는 어종 번호. {@code 999999} 도 언젠가는 실제 번호가 될 수 있으니 최대값에서 띄운다. */
    protected long missingSpeciesId() {
        Long id = jdbc.queryForObject(
                "SELECT COALESCE(MAX(species_id), 0) + 1000 FROM marine_species", Long.class);
        return id == null ? 1000L : id;
    }

    // =================================================================
    // 요청
    // =================================================================

    /** 온보딩을 한 번 수행하고 응답의 세 번호를 꺼낸다. */
    protected Session onboard(String body) throws Exception {
        String json = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.userId").isNotEmpty())
                .andExpect(jsonPath("$.data.myTankId").isNotEmpty())
                .andExpect(jsonPath("$.data.sensorTankId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        DocumentContext parsed = JsonPath.parse(json);
        return new Session(
                ((Number) parsed.read("$.data.userId")).longValue(),
                ((Number) parsed.read("$.data.myTankId")).longValue(),
                ((Number) parsed.read("$.data.sensorTankId")).longValue());
    }

    /** 앱이 홈에 들어올 때 하는 그 호출. 온보딩과 다른 도메인의 컨트롤러다. */
    protected void registerPushToken(long userId, String token) throws Exception {
        mockMvc.perform(post("/api/v1/push-tokens")
                        .header("X-User-Id", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token": "%s", "platform": "ANDROID"}
                                """.formatted(token)))
                .andExpect(status().is2xxSuccessful());
    }

    // =================================================================
    // 조회
    // =================================================================

    protected boolean isMember(long tankId, long userId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM tank_member WHERE tank_id = ? AND user_id = ?",
                Integer.class, tankId, userId);
        return count != null && count == 1;
    }

    /** 행이 없으면 {@code null} — 염도는 선택값이라 "행 자체가 없음" 이 정상 상태다. */
    protected BigDecimal baselineSalinity(long tankId) {
        return jdbc.query("SELECT baseline_salinity FROM tank_setting WHERE tank_id = ?",
                rs -> rs.next() ? rs.getBigDecimal(1) : null, tankId);
    }

    protected RowCounts countRows() {
        return new RowCounts(
                count("`user`"),
                count("tank"),
                count("tank_member"),
                count("tank_livestock"),
                count("tank_setting"));
    }

    protected long count(String table) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    /** 온보딩 응답의 세 번호. */
    protected record Session(long userId, long myTankId, long sensorTankId) {
    }

    /**
     * 롤백 검증용 스냅숏. record 라 {@code isEqualTo} 가 다섯 값을 한 번에 비교하고
     * 어긋난 값도 그대로 찍힌다. {@code tank_setting} 은 염도가 붙으면서 늘어난 테이블이다.
     */
    protected record RowCounts(long user, long tank, long tankMember, long tankLivestock, long tankSetting) {

        /** "이만큼 늘었어야 한다" 를 한 줄로 쓰기 위한 기대값 생성. */
        RowCounts plus(long user, long tank, long tankMember, long tankLivestock, long tankSetting) {
            return new RowCounts(this.user + user, this.tank + tank, this.tankMember + tankMember,
                    this.tankLivestock + tankLivestock, this.tankSetting + tankSetting);
        }
    }
}
