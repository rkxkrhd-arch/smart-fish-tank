package com.smartfishtank.onboarding;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 🔴 전체 루프 — 온보딩부터 알림 대상 조회까지 사슬 하나를 통째로 검증한다.
 *
 * <h2>왜 루프인가</h2>
 *
 * 개별 테스트는 조각이 도는지만 본다. 그런데 이 기능의 목적은 조각이 아니라 <b>사슬</b>이다.
 *
 * <pre>
 * 온보딩 → tank_member(센서 어항) → 푸시 토큰 등록 → 알림 대상 조회에 잡힘
 * </pre>
 *
 * <b>사슬 중간이 끊어져도 각 조각의 테스트는 전부 통과한다.</b>
 * {@code tank_member} 한 줄이 빠지면 온보딩도 201, 푸시 등록도 201 인데
 * {@code findFcmTokensByTankId} 만 빈 목록을 준다. 그리고 {@code AlertNotifier} 는
 * "대상 토큰 없음" 을 <b>debug 로그로만</b> 남기고 정상 종료한다 — 예외도 안 난다.
 * 끝점을 보지 않으면 알림 기능 전체가 죽어도 아무도 모른다.
 *
 * <p>슬라이스 선택 근거와 컨테이너 공유는 {@link OnboardingTestSupport} 에 적었다.
 */
class OnboardingLoopTest extends OnboardingTestSupport {

    @Test
    @DisplayName("① 어종조회 → ② 온보딩 → ③ 저장검증 → ④ 앱재실행 → ⑤⑥ 푸시등록 → ⑦ 알림대상에 잡힌다")
    void onboardingToAlertTargetChain() throws Exception {
        // ── ① 어종 목록 확보 — 번호는 DB 에서 가져온다. 박으면 다른 환경에서 조용히 깨진다.
        List<Long> species = speciesIds(2);
        long speciesA = species.get(0);
        long speciesB = species.get(1);

        RowCounts before = countRows();

        // ── ② 온보딩
        Session session = onboard("""
                {"salinity": 1.023, "volumeLiter": 60, "livestock": [
                  {"speciesId": %d, "quantity": 2},
                  {"speciesId": %d}
                ]}
                """.formatted(speciesA, speciesB));

        // ── ③ 저장 상태 검증
        // 어항이 둘로 갈리는 게 이 설계의 핵심이다. 같아지면 tank_member 가 한 줄로 합쳐져
        // 아래 +2 가 성립하지 않고, 애초에 "센서 어항 구성원" 검증이 무의미해진다.
        assertThat(session.myTankId()).as("내 어항과 센서 어항은 다른 어항이다").isNotEqualTo(session.sensorTankId());

        // 🔴 tank_setting 이 0 이다 (S15P11E205-252). 기준 염도가 센서 어항으로 가면서
        //    대상 행이 이미 존재하기 때문이다 — V20260804_248 이 tank 1 행을 만들어 뒀고
        //    upsert 가 INSERT 대신 UPDATE 로 떨어진다. 행 수가 아니라 값으로 검증한다(아래).
        assertThat(countRows())
                .as("user 1 · tank 1 · tank_member 2 · tank_livestock 2 · tank_setting 0(기존 행 UPDATE)")
                .isEqualTo(before.plus(1, 1, 2, 2, 0));

        assertThat(isMember(session.myTankId(), session.userId()))
                .as("내 어항 구성원").isTrue();
        assertThat(isMember(session.sensorTankId(), session.userId()))
                .as("센서 어항 구성원 — 이 줄이 빠지면 푸시가 한 통도 안 나간다").isTrue();

        // 염도는 tank_setting.baseline_salinity 로 간다.
        //
        // 🔴 입력은 SG 1.023 인데 저장은 ppt 30.56 이다 (S15P11E205-248).
        //    판정 구간이 marine_species(26.60~33.20 ppt)에서 오므로 단위를 맞춰야 한다.
        //    SG 로 저장하면 ThresholdBand.classify 가 영원히 CRITICAL 을 돌려주는데
        //    예외도 로그도 없어서 이 줄이 유일한 방어선이다.
        //    앵커: V3__seed_marine_species.sql:14 — 26.60 + (1.023-1.020)×1320 = 30.56
        //
        // 🔴 대상은 센서 어항이다 (S15P11E205-252). myTankId 에 쓰면 저장은 성공하는데
        //    TelemetryService 가 DEMO_TANK_ID(=1) 만 읽어서 아무도 그 값을 쓰지 않는다.
        assertThat(baselineSalinity(session.sensorTankId()))
                .as("SG 입력을 ppt 로 환산해 센서 어항에 저장한다 — 1.023 이면 염분 판정이 전부 위험으로 뜬다")
                .isEqualByComparingTo("30.56");
        assertThat(baselineSalinity(session.myTankId()))
                .as("내 어항에는 기준 염도를 쓰지 않는다 — 정본은 센서 어항 한 곳이다")
                .isNull();

        // 어종·마릿수가 그대로. quantity 를 안 보낸 쪽은 1 이다.
        assertThat(jdbc.queryForList("""
                SELECT species_id, quantity FROM tank_livestock WHERE tank_id = ? ORDER BY species_id
                """, session.myTankId()))
                .containsExactly(
                        Map.of("species_id", speciesA, "quantity", 2),
                        Map.of("species_id", speciesB, "quantity", 1));

        // ── ④ 앱 재실행 — 저장해 둔 userId 로 다시 물어본다. ② 와 같은 값이어야 한다.
        mockMvc.perform(get("/api/v1/users/{userId}", session.userId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(session.userId()))
                .andExpect(jsonPath("$.data.myTankId").value(session.myTankId()))
                .andExpect(jsonPath("$.data.sensorTankId").value(session.sensorTankId()));

        // ── ⑤ 홈 진입 · 푸시 토큰 등록
        String token = "fcm-loop-" + session.userId();
        registerPushToken(session.userId(), token);

        // ── ⑥ 홈 재진입 — FE 는 홈에 들어올 때마다 보낸다.
        //     uq_fcm_token 때문에 그냥 insert 였다면 여기서 500 이 난다.
        registerPushToken(session.userId(), token);
        assertThat(pushTokenRepository.findByFcmToken(token)).as("재등록은 갱신이지 추가가 아니다").isPresent();

        // ── ⑦ 🔴 끝점. 여기까지 와야 "알림이 이 사용자에게 도달할 수 있다" 가 증명된다.
        assertThat(pushTokenRepository.findFcmTokensByTankId(session.sensorTankId()))
                .as("센서 어항 경보의 발송 대상에 이 토큰이 잡혀야 한다")
                .contains(token);
    }

    /**
     * FE 전제가 "누가 접속하든 같은 알림" 이다. 사용자가 둘로 늘어도 둘 다 끝점에 잡혀야 한다.
     *
     * <p>한 명만 검증하면 "마지막 온보딩 사용자만 알림을 받는" 회귀를 못 잡는다.
     */
    @Test
    @DisplayName("두 사용자가 온보딩하면 둘 다 알림 대상에 잡힌다")
    void bothUsersBecomeAlertTargets() throws Exception {
        long species = speciesIds(1).get(0);
        String body = """
                {"volumeLiter": 45, "livestock": [{"speciesId": %d, "quantity": 1}]}
                """.formatted(species);

        Session userA = onboard(body);
        Session userB = onboard(body);
        assertThat(userB.userId()).isNotEqualTo(userA.userId());
        assertThat(userB.sensorTankId()).isEqualTo(userA.sensorTankId());

        String tokenA = "fcm-loop-A-" + userA.userId();
        String tokenB = "fcm-loop-B-" + userB.userId();
        registerPushToken(userA.userId(), tokenA);
        registerPushToken(userB.userId(), tokenB);

        assertThat(pushTokenRepository.findFcmTokensByTankId(userA.sensorTankId()))
                .contains(tokenA, tokenB);
    }

    /**
     * DB 초기화 시나리오 — 앱에는 번호가 남아 있는데 서버에는 없다.
     * <b>404 여야 한다.</b> 401 이 나오면 {@code SecurityConfig.PUBLIC_PATHS} 에서
     * {@code /api/v1/users/**} 가 빠졌다는 뜻이고, 앱은 온보딩으로 되돌아가지 못한다.
     */
    @Test
    @DisplayName("없는 사용자는 401 이 아니라 404 · U001")
    void unknownUserReturnsNotFoundNotUnauthorized() throws Exception {
        long unknownUserId = count("`user`") + 1_000_000L;

        mockMvc.perform(get("/api/v1/users/{userId}", unknownUserId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("U001"));
    }
}
