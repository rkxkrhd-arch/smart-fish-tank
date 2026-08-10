package com.smartfishtank.cohabitation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 합사 판정 API — HTTP 층 계약. {@link CohabitationJudgeTest} 가 규칙을 보고 여기는 <b>경로</b>를 본다.
 *
 * <h2>슬라이스 테스트로는 잡을 수 없는 것들</h2>
 *
 * <ul>
 *   <li><b>보안 체인</b> — {@code SecurityConfig.PUBLIC_PATHS} 에 {@code "/api/v1/tanks/**"} 가
 *       이미 있어 통과한다. 그 가정이 조용히 깨지면 401 이 나가고 컨트롤러는 <b>호출조차 되지
 *       않는다</b> — 로그도 안 남는다. 첫 번째 테스트가 그것을 지킨다.</li>
 *   <li><b>Stage 직렬화</b> — {@code CohabitationJudgeTest} 가 ObjectMapper 로 검사하지만,
 *       실제 응답은 스프링이 만든다. 메시지 컨버터 설정이 바뀌면 그 테스트는 통과하고
 *       API 만 깨진다.</li>
 *   <li><b>quantity 검증</b> — 컨트롤러가 던지는 {@code BusinessException} 이
 *       {@code GlobalExceptionHandler} 를 타고 400 으로 나가는지. 예외를 던지는 것과
 *       400 이 나가는 것은 다른 문제다.</li>
 *   <li><b>tank 엔티티 없이 도는지</b> — 이 브랜치는 {@code TankAccessRepository}(네이티브 SQL)와
 *       {@code CohabitationTankRepository} 로 -184 를 대체한다. 빈 배선이면 여기서 500 이 난다.</li>
 * </ul>
 *
 * <p>⚠️ 이 클래스는 <b>메모리를 많이 쓴다</b>(MySQL 컨테이너 + 전체 컨텍스트).
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "mqtt.enabled=false",
        "fcm.enabled=false",
        "sensor.rollup.rebuild-on-startup=false"
})
@AutoConfigureMockMvc
class CohabitationApiTest {

    /**
     * 싱글턴 컨테이너 — {@code @Testcontainers} + {@code @Container} 를 쓰지 않는다.
     * 그 조합은 수명이 클래스 단위라, 먼저 끝난 클래스가 컨테이너를 내려버리면
     * 캐시된 컨텍스트만 남은 다음 클래스가 죽은 포트로 붙는다
     * ({@code GraphApiTest} 가 같은 사고를 기록해 두었다).
     */
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    static {
        MYSQL.start();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    // ---------------------------------------------------------------- 픽스처

    private long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 이메일은 매번 새로 만든다 — {@code uq_user_email} 때문에 고정값은 두 번째부터 죽는다. */
    private long insertUser() {
        jdbc.update("""
                INSERT INTO `user` (email, password_hash, nickname, status, created_at, updated_at)
                VALUES (?, 'x', '합사테스트', 'ACTIVE', NOW(3), NOW(3))
                """, "cohabit-" + UUID.randomUUID() + "@e205.local");
        return lastId();
    }

    /** 사용자 + 어항 + 구성원. {@code [userId, tankId]} */
    private long[] insertUserWithTank(Integer volumeLiter) {
        long userId = insertUser();
        jdbc.update("""
                INSERT INTO tank (owner_id, name, volume_liter, created_at, updated_at)
                VALUES (?, '합사 어항', ?, NOW(3), NOW(3))
                """, userId, volumeLiter);
        long tankId = lastId();
        jdbc.update("INSERT INTO tank_member (tank_id, user_id, created_at) VALUES (?, ?, NOW(3))",
                tankId, userId);
        return new long[]{userId, tankId};
    }

    /** 도감에서 이름으로 번호를 찾는다 — species_id 는 AUTO_INCREMENT 라 환경마다 다르다. */
    private long speciesId(String commonName) {
        return jdbc.queryForObject(
                "SELECT species_id FROM marine_species WHERE common_name = ?", Long.class, commonName);
    }

    private void insertLivestock(long tankId, String commonName, int quantity) {
        jdbc.update("""
                INSERT INTO tank_livestock (tank_id, species_id, quantity, added_at, created_at)
                VALUES (?, ?, ?, NOW(3), NOW(3))
                """, tankId, speciesId(commonName), quantity);
    }

    // ---------------------------------------------------------------- 경로·보안

    @Test
    @DisplayName("🔴 401 이 아니다 — 컨트롤러가 스프링에 잡히고 보안 체인을 통과한다")
    void 경로가_열려_있다() throws Exception {
        long[] ids = insertUserWithTank(100);

        mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                        .header("X-User-Id", ids[0])
                        .param("speciesId", String.valueOf(speciesId("흰동가리"))))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("없는 어항은 404 다 — 앱이 저장한 어항 번호가 낡았다는 뜻이다")
    void 없는_어항은_404() throws Exception {
        long userId = insertUser();

        mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", 99_999_999L)
                        .header("X-User-Id", userId)
                        .param("speciesId", String.valueOf(speciesId("흰동가리"))))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("🔴 남의 어항은 403 이다 — 404 로 합치면 앱이 무한 재시도에 빠진다")
    void 남의_어항은_403() throws Exception {
        long[] mine = insertUserWithTank(100);
        long stranger = insertUser();

        mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", mine[1])
                        .header("X-User-Id", stranger)
                        .param("speciesId", String.valueOf(speciesId("흰동가리"))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("없는 어종은 404 다")
    void 없는_어종은_404() throws Exception {
        long[] ids = insertUserWithTank(100);

        mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                        .header("X-User-Id", ids[0])
                        .param("speciesId", "99999999"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("X-User-Id 가 없으면 400 이다 — required=false 로 두면 남의 어항이 열린다")
    void 헤더가_없으면_400() throws Exception {
        long[] ids = insertUserWithTank(100);

        mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                        .param("speciesId", String.valueOf(speciesId("흰동가리"))))
                .andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------- quantity 검증

    @Nested
    @DisplayName("quantity 검증")
    class QuantityValidation {

        @Test
        @DisplayName("생략하면 1 로 본다")
        void 생략하면_1() throws Exception {
            long[] ids = insertUserWithTank(100);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("흰동가리"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stage").value("NORMAL"));
        }

        @Test
        @DisplayName("🔴 0 이면 400 이고 C001 이다 — 예외를 던지는 것과 400 이 나가는 것은 다르다")
        void 영이면_400() throws Exception {
            long[] ids = insertUserWithTank(100);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("흰동가리")))
                            .param("quantity", "0"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.error.code").value("C001"));
        }

        @Test
        @DisplayName("음수면 400 이다")
        void 음수면_400() throws Exception {
            long[] ids = insertUserWithTank(100);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("흰동가리")))
                            .param("quantity", "-1"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("C001"));
        }

        @Test
        @DisplayName("상한(999)을 넘으면 400 이다")
        void 상한초과면_400() throws Exception {
            long[] ids = insertUserWithTank(100);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("흰동가리")))
                            .param("quantity", "1000"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("C001"));
        }

        @Test
        @DisplayName("상한 자체(999)는 통과한다 — 경계값")
        void 상한값은_통과() throws Exception {
            long[] ids = insertUserWithTank(100);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("흰동가리")))
                            .param("quantity", "999"))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("숫자가 아니면 400 이다")
        void 숫자가_아니면_400() throws Exception {
            long[] ids = insertUserWithTank(100);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("흰동가리")))
                            .param("quantity", "많이"))
                    .andExpect(status().isBadRequest());
        }
    }

    // ---------------------------------------------------------------- 본문 계약

    @Nested
    @DisplayName("본문 계약")
    class BodyContract {

        @Test
        @DisplayName("🔴 stage 는 대문자 Stage 다 — status 소문자로 내보내면 FE 화면이 안 뜬다")
        void stage_는_대문자다() throws Exception {
            long[] ids = insertUserWithTank(100);
            insertLivestock(ids[1], "흰동가리", 1);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("돛양태"))))
                    .andExpect(status().isOk())
                    // 위축 위험(TERRITORIAL + SHY_VULNERABLE) → CAUTION
                    .andExpect(jsonPath("$.data.stage").value("CAUTION"))
                    .andExpect(jsonPath("$.data.pairwise[0].stage").value("CAUTION"))
                    .andExpect(jsonPath("$.data.status").doesNotExist());
        }

        @Test
        @DisplayName("필드가 앱 타입과 같다 — stage · score · summary · pairwise · tips")
        void 필드_구성() throws Exception {
            long[] ids = insertUserWithTank(100);
            insertLivestock(ids[1], "흰동가리", 1);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("흰동가리"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stage").exists())
                    .andExpect(jsonPath("$.data.score").exists())
                    .andExpect(jsonPath("$.data.summary").exists())
                    .andExpect(jsonPath("$.data.pairwise").isArray())
                    .andExpect(jsonPath("$.data.tips").isArray());
        }

        @Test
        @DisplayName("사육 생물이 없으면 pairwise 가 비고 그 사실을 tips 에 남긴다")
        void 빈_어항() throws Exception {
            long[] ids = insertUserWithTank(100);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("흰동가리"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.pairwise").isEmpty())
                    .andExpect(jsonPath("$.data.tips[0]").exists());
        }

        @Test
        @DisplayName("🔴 어항 용량이 NULL 이면 크기 검사를 건너뛴다 — 0 으로 보면 모든 종이 걸린다")
        void 용량이_NULL() throws Exception {
            long[] ids = insertUserWithTank(null);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            // 블루탱은 380L 가 필요하다. 0 으로 봤다면 용량 부족으로 감점된다
                            .param("speciesId", String.valueOf(speciesId("블루탱"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.score").value(100))
                    .andExpect(jsonPath("$.data.stage").value("NORMAL"));
        }

        @Test
        @DisplayName("용량이 부족하면 필요 용량을 알려준다 — CohabitationTankRepository 가 값을 읽어온다")
        void 용량_부족() throws Exception {
            long[] ids = insertUserWithTank(100);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("블루탱"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stage").value("CAUTION"))
                    .andExpect(jsonPath("$.data.tips[0]").value(
                            org.hamcrest.Matchers.containsString("380L")));
        }

        @Test
        @DisplayName("동종 상한을 넘으면 안내한다 — quantity 가 판정에 실제로 쓰인다")
        void 동종_상한() throws Exception {
            long[] ids = insertUserWithTank(100);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            // 배슬렛은 max_per_tank = 1 이다
                            .param("speciesId", String.valueOf(speciesId("배슬렛")))
                            .param("quantity", "3"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stage").value("CAUTION"))
                    .andExpect(jsonPath("$.data.tips", org.hamcrest.Matchers.hasItem(
                            org.hamcrest.Matchers.containsString("1마리만 권장"))));
        }

        /**
         * 🔴 같은 종을 <b>두 행</b>으로 넣는다. tank_livestock 은 그것을 허용한다.
         *
         * <p>{@code currentStock} 이 종은 중복 없이 담고 마릿수만 합산하는지 보는 자리다.
         * 종을 중복해서 담으면 같은 종과의 비교가 pairwise 에 두 번 나오고 감점도 두 번 된다 —
         * 흰동가리 어항이 행을 나눠 넣었다는 이유만으로 더 위험하게 판정된다.
         */
        @Test
        @DisplayName("🔴 같은 종이 여러 행이어도 1:1 비교는 한 번만 나온다")
        void 같은_종이_여러_행() throws Exception {
            long[] ids = insertUserWithTank(100);
            insertLivestock(ids[1], "쏨뱅이", 1);
            insertLivestock(ids[1], "쏨뱅이", 2);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("흰동가리"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.pairwise.length()").value(1))
                    .andExpect(jsonPath("$.data.pairwise[0].targetName").value("쏨뱅이"));
        }

        /**
         * 이미 키우는 종을 더 넣겠다는 요청. {@code max_per_tank = 1} 이라 초과가 확실하다.
         *
         * <p>⚠️ 이 테스트는 <b>마릿수 합산이 맞는지는 증명하지 못한다</b> — 시드의
         * {@code max_per_tank} 가 전부 1 아니면 NULL 이라, 이미 있는 것을 1마리로 세든
         * 5마리로 세든 상한 1은 똑같이 넘는다. 합산 자체는
         * {@code CohabitationTagRuleTest.이미_있는_마릿수를_합산한다} 가 고정한다.
         * 여기서 보는 것은 <b>DB 행이 판정까지 흘러가 동종 경로를 탄다</b>는 것이다.
         */
        @Test
        @DisplayName("이미 키우는 종을 더 넣으면 안내한다 — 사육 행이 동종 검사까지 흘러간다")
        void 이미_키우는_종_추가() throws Exception {
            long[] ids = insertUserWithTank(100);
            insertLivestock(ids[1], "배슬렛", 5);

            mockMvc.perform(get("/api/v1/tanks/{tankId}/cohabitation", ids[1])
                            .header("X-User-Id", ids[0])
                            .param("speciesId", String.valueOf(speciesId("배슬렛")))
                            .param("quantity", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stage").value("CAUTION"))
                    .andExpect(jsonPath("$.data.tips", org.hamcrest.Matchers.hasItem(
                            org.hamcrest.Matchers.containsString("이미 사육 중이라 추가를 권하지 않습니다"))));
        }
    }
}
