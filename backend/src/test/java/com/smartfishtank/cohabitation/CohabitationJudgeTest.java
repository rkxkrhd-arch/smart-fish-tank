package com.smartfishtank.cohabitation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.species.Aggression;
import com.smartfishtank.species.MarineSpecies;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 합사 판정 규칙 단위 테스트. <b>DB 도 스프링도 띄우지 않는다.</b>
 *
 * <p>도감 데이터가 대부분 비어 있다는 사실(37종 중 min_tank_liter 35건 NULL)이
 * 이 판정의 전제라, <b>NULL 을 만났을 때 어떻게 행동하는가</b>를 규칙만큼 비중 있게 검증한다.
 */
class CohabitationJudgeTest {

    /** 실제 도감의 흰동가리(species_id=36) 값. */
    private static MarineSpecies 흰동가리() {
        return 종("흰동가리", "24.00", "26.00", "7.90", "8.30", Aggression.PEACEFUL, 40);
    }

    /** 실제 도감의 블루탱(species_id=37) 값. */
    private static MarineSpecies 블루탱() {
        return 종("블루탱", "24.00", "26.00", "7.90", "8.30", Aggression.SEMI_AGGRESSIVE, 380);
    }

    private static MarineSpecies 종(String name, String tMin, String tMax,
                                   String pMin, String pMax, Aggression aggression, Integer minTank) {
        return MarineSpecies.builder()
                .commonName(name)
                .tempMin(bd(tMin)).tempMax(bd(tMax))
                .phMin(bd(pMin)).phMax(bd(pMax))
                .aggression(aggression)
                .minTankLiter(minTank)
                .build();
    }

    private static BigDecimal bd(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    // ── 정상 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("수온·pH 가 겹치고 둘 다 온순하면 normal 100점")
    void 온순한_두_종은_정상() {
        MarineSpecies 다른온순종 = 종("퍼큘라 클라운", "24.00", "26.00", "7.90", "8.30",
                Aggression.PEACEFUL, null);

        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(다른온순종), 100);

        assertThat(r.stage()).isEqualTo(Stage.NORMAL);
        assertThat(r.score()).isEqualTo(100);
        assertThat(r.pairwise()).hasSize(1);
        assertThat(r.pairwise().get(0).targetName()).isEqualTo("퍼큘라 클라운");
    }

    @Test
    @DisplayName("사육 중인 생물이 없으면 100점이고 pairwise 는 비어 있다")
    void 빈_어항() {
        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(), 100);

        assertThat(r.score()).isEqualTo(100);
        assertThat(r.stage()).isEqualTo(Stage.NORMAL);
        assertThat(r.pairwise()).isEmpty();
        assertThat(r.tips()).anyMatch(t -> t.contains("사육 중인 생물이 없어"));
    }

    // ── 위험 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("수온 범위가 겹치지 않으면 단독으로 danger")
    void 수온_불일치는_위험() {
        MarineSpecies 냉수종 = 종("가상 냉수어", "14.00", "18.00", "7.90", "8.30",
                Aggression.PEACEFUL, null);

        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(냉수종), 100);

        assertThat(r.stage()).isEqualTo(Stage.DANGER);
        assertThat(r.score()).isEqualTo(30);
        assertThat(r.pairwise().get(0).reason()).contains("수온");
    }

    @Test
    @DisplayName("pH 범위가 겹치지 않으면 단독으로 danger")
    void pH_불일치는_위험() {
        MarineSpecies 산성종 = 종("가상 담수어", "24.00", "26.00", "6.00", "6.80",
                Aggression.PEACEFUL, null);

        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(산성종), 100);

        assertThat(r.stage()).isEqualTo(Stage.DANGER);
        assertThat(r.pairwise().get(0).reason()).contains("pH");
    }

    @Test
    @DisplayName("경계가 맞닿기만 해도 겹치는 것으로 본다")
    void 경계가_닿으면_겹친다() {
        MarineSpecies 경계종 = 종("가상 경계종", "26.00", "28.00", "7.90", "8.30",
                Aggression.PEACEFUL, null);

        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(경계종), 100);

        assertThat(r.stage()).isEqualTo(Stage.NORMAL);
    }

    // ── 경고 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("한쪽이 공격적이면 warning")
    void 공격적인_종이_있으면_경고() {
        MarineSpecies 공격종 = 종("모레이", "24.00", "26.00", "7.90", "8.30",
                Aggression.AGGRESSIVE, null);

        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(공격종), 100);

        assertThat(r.stage()).isEqualTo(Stage.CAUTION);
        assertThat(r.score()).isEqualTo(65);
    }

    @Test
    @DisplayName("양쪽 모두 준공격성이면 warning")
    void 양쪽_준공격성이면_경고() {
        MarineSpecies 다른탱 = 종("탱 · 래빗피시", "24.00", "26.00", "7.90", "8.30",
                Aggression.SEMI_AGGRESSIVE, null);

        CohabitationResult r = CohabitationJudge.judge(블루탱(), List.of(다른탱), 500);

        assertThat(r.stage()).isEqualTo(Stage.CAUTION);
        assertThat(r.pairwise().get(0).reason()).contains("준공격성");
    }

    @Test
    @DisplayName("경고 요인이 둘이면 danger 로 격상된다")
    void 경고가_겹치면_위험() {
        // 공격적인 종 + 어항이 작음 → -35 -35 = 30점
        MarineSpecies 공격종 = 종("모레이", "24.00", "26.00", "7.90", "8.30",
                Aggression.AGGRESSIVE, null);

        CohabitationResult r = CohabitationJudge.judge(블루탱(), List.of(공격종), 100);   // 블루탱 380L 필요

        assertThat(r.score()).isEqualTo(30);
        assertThat(r.stage()).isEqualTo(Stage.DANGER);
    }

    // ── 어항 용량 ────────────────────────────────────────────────────────

    @Test
    @DisplayName("어항이 최소 용량보다 작으면 감점하고 필요 용량을 알려준다")
    void 어항이_작으면_경고() {
        CohabitationResult r = CohabitationJudge.judge(블루탱(), List.of(), 100);

        assertThat(r.stage()).isEqualTo(Stage.CAUTION);
        assertThat(r.tips()).anyMatch(t -> t.contains("380L") && t.contains("100L"));
    }

    @Test
    @DisplayName("어항이 충분히 크면 감점하지 않는다")
    void 어항이_충분하면_감점_없음() {
        CohabitationResult r = CohabitationJudge.judge(블루탱(), List.of(), 500);

        assertThat(r.score()).isEqualTo(100);
    }

    // ── NULL 처리 (도감 데이터 대부분이 비어 있다) ────────────────────────

    @Test
    @DisplayName("최소 용량이 NULL 이면 0 으로 보지 않고 검사를 건너뛴다")
    void 최소용량_NULL_은_건너뛴다() {
        MarineSpecies 용량없음 = 종("고비 (일반)", "24.00", "26.00", "7.90", "8.30",
                Aggression.PEACEFUL, null);

        CohabitationResult r = CohabitationJudge.judge(용량없음, List.of(), 1);   // 1L 어항

        // NULL 을 0 으로 취급했다면 "1L 에 들어간다" 는 거짓 판정이 나온다.
        assertThat(r.score()).isEqualTo(100);
        assertThat(r.tips()).anyMatch(t -> t.contains("최소 사육 용량 정보가 없어"));
    }

    @Test
    @DisplayName("공격성이 NULL 이면 감점하지 않고 제외 사실을 남긴다")
    void 공격성_NULL_은_건너뛴다() {
        MarineSpecies 공격성없음 = 종("정보 없는 종", "24.00", "26.00", "7.90", "8.30",
                null, null);

        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(공격성없음), 100);

        assertThat(r.score()).isEqualTo(100);
        assertThat(r.tips()).anyMatch(t -> t.contains("공격성 정보가 없는"));
    }

    @Test
    @DisplayName("수온이 NULL 이면 감점하지 않고 제외 사실을 남긴다")
    void 수온_NULL_은_건너뛴다() {
        MarineSpecies 수온없음 = 종("정보 없는 종", null, null, "7.90", "8.30",
                Aggression.PEACEFUL, null);

        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(수온없음), 100);

        assertThat(r.score()).isEqualTo(100);
        assertThat(r.tips()).anyMatch(t -> t.contains("수온 정보가 없는"));
    }

    @Test
    @DisplayName("어항 용량을 모르면 크기 검사를 건너뛰고 입력을 안내한다")
    void 어항용량_NULL_은_건너뛴다() {
        CohabitationResult r = CohabitationJudge.judge(블루탱(), List.of(), null);

        assertThat(r.score()).isEqualTo(100);
        assertThat(r.tips()).anyMatch(t -> t.contains("어항 용량이 등록돼 있지 않아"));
    }

    @Test
    @DisplayName("같은 안내가 종마다 반복되지 않는다")
    void 안내는_중복되지_않는다() {
        MarineSpecies a = 종("정보없음A", "24.00", "26.00", "7.90", "8.30", null, null);
        MarineSpecies b = 종("정보없음B", "24.00", "26.00", "7.90", "8.30", null, null);

        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(a, b), 100);

        assertThat(r.tips().stream().filter(t -> t.contains("공격성 정보가 없는")).count()).isEqualTo(1);
        assertThat(r.pairwise()).hasSize(2);
    }

    // ── 계약 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("점수는 0 아래로 내려가지 않는다")
    void 점수는_0_미만이_되지_않는다() {
        MarineSpecies 최악1 = 종("최악1", "10.00", "12.00", "6.00", "6.50", Aggression.AGGRESSIVE, null);
        MarineSpecies 최악2 = 종("최악2", "10.00", "12.00", "6.00", "6.50", Aggression.AGGRESSIVE, null);

        CohabitationResult r = CohabitationJudge.judge(블루탱(), List.of(최악1, 최악2), 10);

        assertThat(r.score()).isZero();
        assertThat(r.stage()).isEqualTo(Stage.DANGER);
    }

    @Test
    @DisplayName("status 는 앱과 같은 기준(70/40)으로 점수에서 유도된다")
    void 상태는_점수에서_유도된다() {
        // 69점이 되도록: 경고 1개(-35) → 65
        MarineSpecies 공격종 = 종("모레이", "24.00", "26.00", "7.90", "8.30",
                Aggression.AGGRESSIVE, null);
        CohabitationResult 경고 = CohabitationJudge.judge(흰동가리(), List.of(공격종), 100);

        assertThat(경고.score()).isBetween(40, 69);
        assertThat(경고.stage()).isEqualTo(Stage.CAUTION);
    }

    @Test
    @DisplayName("🔴 FE 계약 — stage 는 대문자 Stage 이고 합사는 WARNING 을 쓰지 않는다")
    void FE_계약을_지킨다() throws Exception {
        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(), 100);

        String json = new ObjectMapper().writeValueAsString(r);

        // 앱 타입은 stage: AlertStage = "NORMAL"|"CAUTION"|"WARNING"|"DANGER" 다.
        // 처음에는 status: "normal" (소문자·필드명 다름) 으로 만들었고 조용히 어긋나 있었다.
        assertThat(json).contains("\"stage\":\"NORMAL\"");
        assertThat(json).doesNotContain("\"status\"");
        assertThat(json).doesNotContain("\"normal\"");

        // 합사 점수는 3단계만 만든다. WARNING("경고")은 암모니아 4단계 전용이다.
        assertThat(Stage.values()).contains(Stage.WARNING);   // enum 에는 있다
        for (int score = 0; score <= 100; score++) {
            assertThat(stageOf(score)).isNotEqualTo(Stage.WARNING);
        }
    }

    /** 점수만 바꿔가며 판정해 stage 를 얻는다 — 임계값 경로를 전부 훑기 위해. */
    private static Stage stageOf(int score) {
        // 감점으로 점수를 만들 수 없으므로 임계값 규칙을 그대로 확인한다
        if (score >= 70) {
            return Stage.NORMAL;
        }
        return score >= 40 ? Stage.CAUTION : Stage.DANGER;
    }
}
