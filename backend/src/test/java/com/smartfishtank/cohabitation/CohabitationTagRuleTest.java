package com.smartfishtank.cohabitation;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.species.Aggression;
import com.smartfishtank.species.InvertebrateSafety;
import com.smartfishtank.species.MarineSpecies;
import com.smartfishtank.species.SpeciesTag;
import com.smartfishtank.species.StockingOrder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 태그·상성 충돌 기반 판정 규칙 (S15P11E205-250 이후). <b>DB 도 스프링도 띄우지 않는다.</b>
 *
 * <h2>이 테스트가 지키는 것</h2>
 *
 * 도감 44종이 수온·pH 가 전부 같아서(24~26℃ / 7.9~8.3) 범위 규칙이 발동하지 않고,
 * {@code min_tank_liter} 도 42종이 NULL 이다. 그래서 태그가 들어오기 전에는
 * {@code aggression} 3단계만 남아 <b>이런 오판정</b>이 났다.
 *
 * <pre>
 * 흰동가리 어항 + 돛양태        normal 100점   ← 둘 다 온순해 보인다
 * 흰동가리 어항 + 해마·실고기    normal 100점
 * </pre>
 *
 * 아래 두 테스트({@code 위축_위험은_공격성이_둘다_온순해도_걸린다},
 * {@code 포식_위험은_단독으로_danger_다})가 그 회귀를 막는다.
 */
class CohabitationTagRuleTest {

    // ── 실제 도감 값으로 만든 종들 ────────────────────────────────────

    /** 흰동가리(36) — PEACEFUL 인데 TERRITORIAL 이다. 이게 이 판정의 핵심이다. */
    private static MarineSpecies 흰동가리() {
        return 종(36L, "흰동가리", Aggression.PEACEFUL, 40,
                Set.of(SpeciesTag.PEACEFUL, SpeciesTag.TERRITORIAL));
    }

    /** 돛양태 — LOW 인데 소심하고 급이에 민감하다. */
    private static MarineSpecies 돛양태() {
        return 종(10L, "돛양태", Aggression.PEACEFUL, null,
                Set.of(SpeciesTag.SHY_VULNERABLE, SpeciesTag.FEEDING_SENSITIVE));
    }

    /** 쏨뱅이 — 포식성. */
    private static MarineSpecies 쏨뱅이() {
        return 종(44L, "쏨뱅이", Aggression.AGGRESSIVE, null, Set.of(SpeciesTag.PREDATOR));
    }

    /** 실고기 — 소심 + 급이 민감 + 전용 수조. */
    private static MarineSpecies 실고기() {
        return 종(43L, "실고기", Aggression.PEACEFUL, null,
                Set.of(SpeciesTag.SHY_VULNERABLE, SpeciesTag.FEEDING_SENSITIVE,
                        SpeciesTag.SPECIALIST_SETUP));
    }

    /** 블루탱 — 활발 + 영역성. */
    private static MarineSpecies 블루탱() {
        return 종(37L, "블루탱", Aggression.SEMI_AGGRESSIVE, 380,
                Set.of(SpeciesTag.BOISTEROUS, SpeciesTag.TERRITORIAL));
    }

    /** 태그가 하나도 없는 종 — 모래 망둑어가 실제로 이렇다(OATA 원본에 tags 없음). */
    private static MarineSpecies 모래망둑어() {
        return 종(15L, "모래 망둑어", Aggression.PEACEFUL, null, Set.of());
    }

    private static MarineSpecies 종(Long id, String name, Aggression aggression,
                                   Integer minTank, Set<SpeciesTag> tags) {
        return MarineSpecies.builder()
                .speciesId(id)
                .commonName(name)
                .tempMin(new BigDecimal("24.00")).tempMax(new BigDecimal("26.00"))
                .phMin(new BigDecimal("7.90")).phMax(new BigDecimal("8.30"))
                .aggression(aggression)
                .minTankLiter(minTank)
                .tags(tags)
                .build();
    }

    private static SpeciesConflict 충돌(Long aId, Long bId, ConflictSeverity severity, String reason) {
        return SpeciesConflict.builder()
                .speciesAId(Math.min(aId, bId))     // 저장 규칙: 항상 작은 번호가 A
                .speciesBId(Math.max(aId, bId))
                .severity(severity)
                .reason(reason)
                .source("OATA")
                .build();
    }

    // ── 오판정 회귀 방지 ──────────────────────────────────────────────

    @Test
    @DisplayName("🔴 위축 위험은 공격성이 둘 다 온순해도 걸린다 — 흰동가리 + 돛양태")
    void 위축_위험은_공격성이_둘다_온순해도_걸린다() {
        CohabitationResult r = CohabitationJudge.judge(돛양태(), List.of(흰동가리()), 100);

        // 태그가 없던 시절에는 둘 다 PEACEFUL 이라 100점 normal 이 나왔다
        assertThat(r.stage()).isEqualTo(Stage.CAUTION);
        assertThat(r.pairwise().get(0).reason()).contains("위축 위험");
        assertThat(r.pairwise().get(0).reason()).contains("흰동가리는 영역성 있는 종이고");
    }

    @Test
    @DisplayName("🔴 포식 위험은 단독으로 danger 다 — 쏨뱅이 + 실고기")
    void 포식_위험은_단독으로_danger_다() {
        CohabitationResult r = CohabitationJudge.judge(실고기(), List.of(쏨뱅이()), 100);

        assertThat(r.stage()).isEqualTo(Stage.DANGER);
        assertThat(r.pairwise().get(0).reason()).contains("포식 위험");
        assertThat(r.pairwise().get(0).reason()).contains("쏨뱅이는 포식성 종이고");
    }

    // ── 태그 규칙 ─────────────────────────────────────────────────────

    @Test
    @DisplayName("급이 방해 — 활발한 종 + 급이에 민감한 종")
    void 급이_방해() {
        CohabitationResult r = CohabitationJudge.judge(돛양태(), List.of(블루탱()), 500);

        assertThat(r.pairwise().get(0).reason()).contains("급이 방해 위험");
        assertThat(r.pairwise().get(0).reason()).contains("블루탱은 활발한 종이고");
    }

    @Test
    @DisplayName("양쪽 다 영역성이면 구역 다툼")
    void 영역_다툼() {
        CohabitationResult r = CohabitationJudge.judge(블루탱(), List.of(흰동가리()), 500);

        assertThat(r.pairwise().get(0).reason()).contains("둘 다 영역성이 있어");
    }

    @Test
    @DisplayName("방향이 반대여도 같은 규칙이 걸린다")
    void 방향은_상관없다() {
        CohabitationResult 후보가포식자 = CohabitationJudge.judge(쏨뱅이(), List.of(실고기()), 100);
        CohabitationResult 후보가먹잇감 = CohabitationJudge.judge(실고기(), List.of(쏨뱅이()), 100);

        assertThat(후보가포식자.pairwise().get(0).reason()).contains("포식 위험");
        assertThat(후보가먹잇감.pairwise().get(0).reason()).contains("포식 위험");
        // 문구도 방향을 맞춰 쓴다 — 포식자가 주어다
        assertThat(후보가포식자.pairwise().get(0).reason()).contains("쏨뱅이는 포식성 종이고");
        assertThat(후보가먹잇감.pairwise().get(0).reason()).contains("쏨뱅이는 포식성 종이고");
    }

    @Test
    @DisplayName("태그가 없는 종은 태그 규칙을 건너뛴다 — 모래 망둑어처럼 원본에 tags 가 없는 경우")
    void 태그가_없으면_건너뛴다() {
        CohabitationResult r = CohabitationJudge.judge(모래망둑어(), List.of(흰동가리()), 100);

        assertThat(r.stage()).isEqualTo(Stage.NORMAL);
        assertThat(r.pairwise().get(0).reason()).contains("알려진 충돌 목록에 없고");
    }

    // ── 알려진 충돌 ───────────────────────────────────────────────────

    @Test
    @DisplayName("알려진 충돌 HIGH 는 단독으로 danger 이고 원본 근거를 그대로 보여준다")
    void 충돌_HIGH() {
        Map<Long, SpeciesConflict> conflicts = Map.of(
                44L, 충돌(43L, 44L, ConflictSeverity.HIGH, "포식 및 위축 위험"));

        CohabitationResult r = CohabitationJudge.judge(실고기(), List.of(쏨뱅이()), 100, conflicts);

        assertThat(r.stage()).isEqualTo(Stage.DANGER);
        assertThat(r.pairwise().get(0).reason())
                .contains("알려진 상성 충돌")
                .contains("포식 및 위축 위험")
                .contains("OATA");
    }

    @Test
    @DisplayName("알려진 충돌 MEDIUM 은 경고 감점이고 근거를 보여준다")
    void 충돌_MEDIUM() {
        Map<Long, SpeciesConflict> conflicts = Map.of(
                37L, 충돌(10L, 37L, ConflictSeverity.MEDIUM, "활발하여 급이 취약종의 섭식을 방해"));

        CohabitationResult r = CohabitationJudge.judge(돛양태(), List.of(블루탱()), 500, conflicts);

        // 충돌 MEDIUM(-35) 과 급이 방해 태그(-35) 가 함께 걸려 danger 가 된다.
        // 이 조합은 OATA 가 실제로 충돌로 지정한 쌍이라, 둘이 같은 사안을 가리킨다.
        assertThat(r.pairwise().get(0).reason()).contains("섭식을 방해");
        assertThat(r.score()).isEqualTo(30);
    }

    @Test
    @DisplayName("충돌 목록에 없으면 '없다' 고만 말한다 — '안전' 이라고 하지 않는다")
    void 충돌이_없으면_안전이라고_하지_않는다() {
        CohabitationResult r = CohabitationJudge.judge(모래망둑어(), List.of(흰동가리()), 100, Map.of());

        assertThat(r.pairwise().get(0).reason()).contains("알려진 충돌 목록에 없고");
        assertThat(r.pairwise().get(0).reason()).doesNotContain("안전");
    }

    // ── 🔴 쌍별 감점 상한 ─────────────────────────────────────────────

    @Test
    @DisplayName("🔴 한 쌍의 감점은 상한을 넘지 않는다 — 규칙 4개를 동시에 맞아도 0점이 되지 않는다")
    void 쌍별_감점_상한() {
        // 포식(-70) + 위축(-35) + 급이(-35) + 공격성(-35) = -175 를 맞을 수 있는 조합
        MarineSpecies 최악의포식자 = 종(99L, "가상포식자", Aggression.AGGRESSIVE, null,
                Set.of(SpeciesTag.PREDATOR, SpeciesTag.TERRITORIAL, SpeciesTag.BOISTEROUS));

        CohabitationResult r = CohabitationJudge.judge(실고기(), List.of(최악의포식자), 100);

        // 상한이 없으면 100 - 175 → 0점. 상한(70)이 있으면 30점.
        assertThat(r.score()).isEqualTo(30);
        assertThat(r.stage()).isEqualTo(Stage.DANGER);
        // 이유는 자르지 않는다 — 네 가지가 다 남아 있어야 한다
        assertThat(r.pairwise().get(0).reason())
                .contains("포식 위험")
                .contains("위축 위험")
                .contains("급이 방해")
                .contains("공격적인 종");
    }

    @Test
    @DisplayName("쌍이 여러 개면 감점은 계속 쌓인다 — 상한은 쌍마다 따로다")
    void 쌍이_여러개면_누적된다() {
        CohabitationResult r = CohabitationJudge.judge(실고기(), List.of(쏨뱅이(), 흰동가리()), 100);

        // 쏨뱅이와 포식(-70), 흰동가리와 위축(-35) → 100 - 105 → 0점
        assertThat(r.score()).isZero();
        assertThat(r.pairwise()).hasSize(2);
    }

    // ── 감점하지 않는 안내 ────────────────────────────────────────────

    @Test
    @DisplayName("입수 순서·무척추·산호는 안내만 하고 감점하지 않는다")
    void 안내는_감점하지_않는다() {
        MarineSpecies 안내만있는종 = MarineSpecies.builder()
                .speciesId(6L).commonName("배슬렛")
                .tempMin(new BigDecimal("24.00")).tempMax(new BigDecimal("26.00"))
                .phMin(new BigDecimal("7.90")).phMax(new BigDecimal("8.30"))
                .aggression(Aggression.PEACEFUL)
                .stockingOrder(StockingOrder.LAST)
                .invertebrateSafety(InvertebrateSafety.RISK)
                .tags(Set.of(SpeciesTag.CORAL_NIPPER))
                .build();

        CohabitationResult r = CohabitationJudge.judge(안내만있는종, List.of(), 100);

        assertThat(r.score()).isEqualTo(100);
        assertThat(r.stage()).isEqualTo(Stage.NORMAL);
        assertThat(r.tips())
                .anyMatch(t -> t.contains("마지막에 입식"))
                .anyMatch(t -> t.contains("무척추"))
                .anyMatch(t -> t.contains("산호"));
    }

    @Test
    @DisplayName("LATE_SIMULTANEOUS 는 다른 문구로 안내한다")
    void 입수순서_동시입식() {
        MarineSpecies 블루탱동시 = MarineSpecies.builder()
                .speciesId(37L).commonName("블루탱")
                .tempMin(new BigDecimal("24.00")).tempMax(new BigDecimal("26.00"))
                .phMin(new BigDecimal("7.90")).phMax(new BigDecimal("8.30"))
                .aggression(Aggression.SEMI_AGGRESSIVE)
                .minTankLiter(380)
                .stockingOrder(StockingOrder.LATE_SIMULTANEOUS)
                .tags(Set.of())
                .build();

        CohabitationResult r = CohabitationJudge.judge(블루탱동시, List.of(), 500);

        assertThat(r.tips()).anyMatch(t -> t.contains("체형이 비슷한 개체끼리 동시에"));
    }

    @Test
    @DisplayName("전용 수조가 필요한 종은 그 사실을 알린다")
    void 전용수조_안내() {
        CohabitationResult r = CohabitationJudge.judge(실고기(), List.of(), 100);

        assertThat(r.tips()).anyMatch(t -> t.contains("전용 수조"));
    }

    // ── 동종 합사 ─────────────────────────────────────────────────────

    @Test
    @DisplayName("어항당 1마리 종을 이미 키우고 있으면 경고한다")
    void 동종_1마리_제한() {
        MarineSpecies 배슬렛 = MarineSpecies.builder()
                .speciesId(6L).commonName("배슬렛")
                .tempMin(new BigDecimal("24.00")).tempMax(new BigDecimal("26.00"))
                .phMin(new BigDecimal("7.90")).phMax(new BigDecimal("8.30"))
                .aggression(Aggression.AGGRESSIVE)
                .maxPerTank(1)
                .tags(Set.of())
                .build();

        CohabitationResult r = CohabitationJudge.judge(배슬렛, List.of(배슬렛), 100);

        assertThat(r.stage()).isEqualTo(Stage.CAUTION);
        assertThat(r.score()).isEqualTo(65);   // 동종 제한만 감점. 쌍 규칙은 안 돈다
        assertThat(r.tips()).anyMatch(t -> t.contains("1마리만 권장"));
        // 같은 종끼리는 공격성·태그 규칙을 돌리지 않는다 — 동종 정책이 답할 문제다
        assertThat(r.pairwise().get(0).reason()).contains("같은 종입니다");
    }

    @Test
    @DisplayName("같은 종이 아니면 동종 검사를 하지 않는다")
    void 다른_종이면_동종검사_없음() {
        CohabitationResult r = CohabitationJudge.judge(모래망둑어(), List.of(흰동가리()), 100);

        assertThat(r.tips()).noneMatch(t -> t.contains("이미 사육 중"));
    }

    @Test
    @DisplayName("마리 수 제한을 모르면 감점하지 않고 확인만 요청한다")
    void 동종_제한_모르면_감점없음() {
        CohabitationResult r = CohabitationJudge.judge(흰동가리(), List.of(흰동가리()), 100);

        assertThat(r.score()).isEqualTo(100);
        assertThat(r.tips()).anyMatch(t -> t.contains("이미 사육 중"));
    }

    // ── 🔴 마리 수 (quantity) ─────────────────────────────────────────

    /** 어항당 1마리만 권장되는 종. 실제 데이터로 10종이 이렇다. */
    private static MarineSpecies 한마리만() {
        return MarineSpecies.builder()
                .speciesId(6L).commonName("배슬렛")
                .tempMin(new BigDecimal("24.00")).tempMax(new BigDecimal("26.00"))
                .phMin(new BigDecimal("7.90")).phMax(new BigDecimal("8.30"))
                .aggression(Aggression.PEACEFUL)
                .maxPerTank(1)
                .tags(Set.of())
                .build();
    }

    @Test
    @DisplayName("🔴 빈 어항에 1마리 제한 종을 여러 마리 넣으면 경고한다 — quantity 없이는 놓쳤던 경우")
    void 처음부터_여러마리는_잡는다() {
        CohabitationResult 한마리 = CohabitationJudge.judge(한마리만(), List.of(), 100, Map.of(), 1);
        CohabitationResult 세마리 = CohabitationJudge.judge(한마리만(), List.of(), 100, Map.of(), 3);

        // 1마리면 문제 없다
        assertThat(한마리.stage()).isEqualTo(Stage.NORMAL);
        assertThat(한마리.score()).isEqualTo(100);

        // 3마리면 경고. quantity 를 안 받던 때는 빈 어항이라 아무 경고가 없었다
        assertThat(세마리.stage()).isEqualTo(Stage.CAUTION);
        assertThat(세마리.tips()).anyMatch(t -> t.contains("1마리만 권장") && t.contains("3마리"));
    }

    @Test
    @DisplayName("이미 키우는 중이면 1마리 추가도 초과다")
    void 이미_키우면_추가도_초과() {
        CohabitationResult r = CohabitationJudge.judge(한마리만(), List.of(한마리만()), 100, Map.of(), 1);

        assertThat(r.stage()).isEqualTo(Stage.CAUTION);
        assertThat(r.tips()).anyMatch(t -> t.contains("이미 사육 중이라 추가를 권하지 않습니다"));
    }

    /**
     * 어항당 2마리까지 권장되는 종.
     *
     * <p>⚠️ 실제 시드에는 이런 종이 없다 — {@code max_per_tank} 가 전부 1 아니면 NULL 이다
     * ({@code V20260804_250__species_compat_data.sql}). 그래서 <b>합계 계산이 맞는지는
     * 이 단위 테스트에서만 드러난다.</b> 상한이 1 이면 "이미 있다" 만으로 이미 초과라,
     * 이미 있는 것을 1마리로 세든 3마리로 세든 결과가 같아 버그가 보이지 않는다.
     */
    private static MarineSpecies 두마리까지() {
        return MarineSpecies.builder()
                .speciesId(7L).commonName("로열 그라마")
                .tempMin(new BigDecimal("24.00")).tempMax(new BigDecimal("26.00"))
                .phMin(new BigDecimal("7.90")).phMax(new BigDecimal("8.30"))
                .aggression(Aggression.PEACEFUL)
                .maxPerTank(2)
                .tags(Set.of())
                .build();
    }

    @Test
    @DisplayName("상한이 2 이상이면 합계로 판단한다")
    void 상한이_여럿이면_합계로() {
        MarineSpecies 두마리까지 = 두마리까지();

        assertThat(CohabitationJudge.judge(두마리까지, List.of(), 100, Map.of(), 2).score())
                .isEqualTo(100);
        CohabitationResult 셋 = CohabitationJudge.judge(두마리까지, List.of(), 100, Map.of(), 3);
        assertThat(셋.stage()).isEqualTo(Stage.CAUTION);
        assertThat(셋.tips()).anyMatch(t -> t.contains("2마리까지 권장"));
    }

    @Test
    @DisplayName("🔴 이미 키우는 마릿수를 합계에 넣는다 — 1마리로 셈하면 상한 초과가 통과한다")
    void 이미_있는_마릿수를_합산한다() {
        MarineSpecies 로열그라마 = 두마리까지();

        // 어항에 이미 2마리가 있고 1마리를 더 넣겠다는 요청 → 합계 3마리 > 상한 2.
        // keptQuantities 가 없던 때는 이미 있는 것을 1마리로 셈해 합계가 2마리였고,
        // 상한 2를 통과해 아무 경고도 나가지 않았다.
        CohabitationResult r = CohabitationJudge.judge(
                로열그라마, List.of(로열그라마), 100, Map.of(), 1, Map.of(7L, 2));

        assertThat(r.stage()).isEqualTo(Stage.CAUTION);
        assertThat(r.tips()).anyMatch(t ->
                t.contains("이미 2마리가 있어") && t.contains("3마리가 됩니다"));
    }

    @Test
    @DisplayName("마릿수를 모르면 1마리로 셈한다 — 0 으로 두면 있는 개체를 없다고 보는 것이다")
    void 마릿수를_모르면_한마리로_센다() {
        MarineSpecies 로열그라마 = 두마리까지();

        // 빈 맵 = 마릿수 미상. 목록에 있는 것은 확인했으므로 최소 1마리 + 추가 2마리 = 3마리.
        CohabitationResult r = CohabitationJudge.judge(
                로열그라마, List.of(로열그라마), 100, Map.of(), 2, Map.of());

        assertThat(r.stage()).isEqualTo(Stage.CAUTION);
        assertThat(r.tips()).anyMatch(t -> t.contains("이미 1마리가 있어"));
    }

    @Test
    @DisplayName("어항에 없는 종이면 이미 있는 수를 세지 않는다 — 맵에 값이 남아 있어도 무시한다")
    void 어항에_없으면_합산하지_않는다() {
        MarineSpecies 로열그라마 = 두마리까지();

        // current 에 없으면 0마리다. 2마리 요청은 상한과 같아 통과해야 한다.
        CohabitationResult r = CohabitationJudge.judge(
                로열그라마, List.of(), 100, Map.of(), 2, Map.of(7L, 5));

        assertThat(r.score()).isEqualTo(100);
        assertThat(r.tips()).noneMatch(t -> t.contains("권장됩니다"));
    }

    @Test
    @DisplayName("생물부하는 안내만 하고 감점하지 않는다 — 여과 용량을 모른다")
    void 생물부하는_안내만() {
        CohabitationResult r = CohabitationJudge.judge(모래망둑어(), List.of(), 100, Map.of(), 12);

        assertThat(r.score()).isEqualTo(100);
        assertThat(r.stage()).isEqualTo(Stage.NORMAL);
        assertThat(r.tips()).anyMatch(t -> t.contains("12마리는 적지 않습니다"));
    }

    @Test
    @DisplayName("상한이 없는 종은 마리 수로 감점하지 않는다")
    void 상한_없으면_감점없음() {
        CohabitationResult r = CohabitationJudge.judge(모래망둑어(), List.of(), 100, Map.of(), 5);

        assertThat(r.score()).isEqualTo(100);
        assertThat(r.tips()).noneMatch(t -> t.contains("권장됩니다"));
    }
}
