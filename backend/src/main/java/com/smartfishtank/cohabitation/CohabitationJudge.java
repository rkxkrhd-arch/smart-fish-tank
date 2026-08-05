package com.smartfishtank.cohabitation;

import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.species.Aggression;
import com.smartfishtank.species.InvertebrateSafety;
import com.smartfishtank.species.MarineSpecies;
import com.smartfishtank.species.SpeciesTag;
import com.smartfishtank.species.StockingOrder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 합사 위험도 판정 — <b>순수 함수</b>. DB·스프링을 모르고 입력만 보고 결과를 낸다.
 * 그래서 컨테이너 없이 단위 테스트로 규칙 전체를 고정할 수 있다.
 *
 * <h2>왜 공격성만으로는 안 되는가 (S15P11E205-250 이후)</h2>
 *
 * 도감 44종이 <b>수온·pH 가 전부 같다</b>(24~26℃ / 7.9~8.3). OATA 케어시트가 어종별
 * 최적값이 아니라 해수어항 공통 기준을 주기 때문이다. 그래서 범위 겹침 규칙은 데이터가
 * 채워지기 전까지 <b>한 번도 발동하지 않는다.</b> 규칙을 지운 게 아니라 재료를 기다린다.
 *
 * <p>{@code min_tank_liter} 도 44종 중 42종이 NULL 이다(OATA 가 "by design" 으로 적지 않는다).
 * 남은 것은 {@code aggression} 3단계뿐이었고, 그래서 이런 오판정이 났다.
 *
 * <pre>
 * 흰동가리 어항 + 돛양태        normal 100점   ← 둘 다 온순해 보인다
 *   실제: 흰동가리 TERRITORIAL, 돛양태 SHY_VULNERABLE + FEEDING_SENSITIVE
 *         OATA 는 흰동가리가 "소심한 종" 을 피해야 한다고 적어놨다
 *
 * 흰동가리 어항 + 해마·실고기    normal 100점
 *   실제: 해마 avoid = ["대부분의 어종"], SPECIALIST_SETUP
 * </pre>
 *
 * {@code species_tag} 와 {@code species_conflict} 가 그 구분을 준다.
 * 태그는 <b>왜 깨지는가</b>를 원인별로 갈라준다 — 잡아먹히거나, 먹이를 못 먹거나,
 * 영역을 빼앗기거나.
 *
 * <h2>감점 구조</h2>
 *
 * <pre>
 * 치명 (-70)   알려진 충돌 HIGH · 포식 위험 · 범위 불일치
 * 경고 (-35)   알려진 충돌 MEDIUM · 위축 · 영역 다툼 · 급이 방해 · 공격성 · 용량 부족
 * 안내 (0)     입수 순서 · 무척추 안전성 · 산호 손상 · 동종 정책
 * </pre>
 *
 * <h2>🔴 쌍별 감점에 상한이 있다</h2>
 *
 * 태그 규칙이 4개라 한 쌍이 여러 개를 동시에 맞을 수 있다. 그대로 합하면
 * {@code -35 × 4 = -140} 이 되어 <b>태그가 많은 종은 무조건 danger</b> 가 된다.
 * 규칙이 겹치는 것(TERRITORIAL+SHY 와 PREDATOR+SHY 는 둘 다 SHY 를 본다)은
 * 위험이 곱해지는 게 아니라 같은 위험을 다르게 부르는 것에 가깝다.
 * 그래서 <b>한 쌍의 감점은 {@link #PENALTY_MAX_PER_PAIR} 를 넘지 않는다.</b>
 * 이유는 전부 남기고 점수만 자른다.
 *
 * <h2>안내는 감점하지 않는다</h2>
 *
 * 입수 순서·무척추·산호는 <b>우리가 확인할 수 없는 조건</b>이다. 입수 이력을 기록하지
 * 않고, {@code tank_livestock} 은 무척추를 담지 않으며, 산호가 있는지도 모른다.
 * 모르는 걸로 점수를 깎으면 거짓이 되므로 {@code tips} 로만 알린다.
 *
 * <h2>NULL 은 0 이 아니다</h2>
 *
 * 값이 없으면 <b>그 항목만 건너뛰고</b> 뺐다는 사실을 tips 에 남긴다.
 * NULL 을 0 으로 취급하면 "40리터 어항에 블루탱(380L)이 들어간다" 같은 거짓말이 된다.
 */
public final class CohabitationJudge {

    /** 서식 범위 불일치·포식 위험·HIGH 충돌. 단독으로 danger 가 되도록 잡았다. */
    private static final int PENALTY_CRITICAL = 70;

    /** 공격성·용량·영역·급이 문제. 하나면 warning, 둘이면 danger. */
    private static final int PENALTY_WARNING = 35;

    /**
     * 한 쌍이 받을 수 있는 최대 감점. 겹치는 규칙 때문에 점수가 폭주하는 것을 막는다.
     * 치명 요인 하나와 같은 값이라, 한 쌍은 아무리 나빠도 "그 쌍만으로 danger" 까지다.
     */
    private static final int PENALTY_MAX_PER_PAIR = PENALTY_CRITICAL;

    /** 앱(mobile/constants/cohabit-mock.ts scoreToStage)과 같은 경계값. */
    private static final int NORMAL_THRESHOLD = 70;
    private static final int WARNING_THRESHOLD = 40;

    /**
     * 이 마리 수를 넘으면 생물부하를 안내한다. 감점은 하지 않는다 —
     * 여과 용량을 우리가 모른다. 앱 목 로직이 쓰던 기준(10)을 그대로 가져왔다.
     */
    private static final int BIOLOAD_HINT_QUANTITY = 10;

    private CohabitationJudge() {
    }

    /**
     * 알려진 충돌 없이 판정한다 — 태그·공격성·범위·용량 규칙만 돈다.
     *
     * <p>어항이 비었거나 후보와 겹치는 충돌이 없을 때가 실제로 대부분이다
     * (OATA 충돌은 13행뿐이고 전체 조합은 946쌍이다).
     *
     * <p>🔴 운영 코드에서 이걸 쓰면 충돌 규칙이 조용히 빠진다.
     * {@link CohabitationService} 는 항상 4인자 버전을 쓴다.
     */
    public static CohabitationResult judge(MarineSpecies candidate,
                                           List<MarineSpecies> current,
                                           Integer tankVolumeLiter) {
        return judge(candidate, current, tankVolumeLiter, Map.of(), 1);
    }

    /** 마리 수를 1로 보고 판정한다. 충돌만 주고 싶을 때 쓴다. */
    public static CohabitationResult judge(MarineSpecies candidate,
                                           List<MarineSpecies> current,
                                           Integer tankVolumeLiter,
                                           Map<Long, SpeciesConflict> conflicts) {
        return judge(candidate, current, tankVolumeLiter, conflicts, 1);
    }

    /**
     * 어항에 이미 몇 마리가 있는지 모르는 채로 판정한다 — 같은 종이 있으면 <b>1마리로 셈한다.</b>
     *
     * <p>단위 테스트가 쓰는 형태다. 운영 코드는 6인자 버전을 쓴다
     * ({@link CohabitationService} 가 {@code tank_livestock.quantity} 를 넘겨준다).
     */
    public static CohabitationResult judge(MarineSpecies candidate,
                                           List<MarineSpecies> current,
                                           Integer tankVolumeLiter,
                                           Map<Long, SpeciesConflict> conflicts,
                                           int quantity) {
        return judge(candidate, current, tankVolumeLiter, conflicts, quantity, Map.of());
    }

    /**
     * @param candidate        넣으려는 어종. {@code tags} 가 채워져 있어야 태그 규칙이 돈다
     * @param current          현재 사육 중인 어종들 (중복 없이)
     * @param tankVolumeLiter  어항 용량. 모르면 null — 용량 검사를 건너뛴다
     * @param conflicts        후보와 관련된 알려진 충돌. key = 상대 종 번호. 없으면 빈 맵
     * @param quantity         넣으려는 마리 수. 1 이상.
     *                         🔴 이 값이 없으면 {@code max_per_tank} 규칙이 반쪽만 돈다 —
     *                         "이미 키우고 있는가" 는 잡지만 "처음부터 3마리 넣겠다" 를 놓친다
     * @param keptQuantities   어항에 <b>이미 있는</b> 마릿수. key = 종 번호. 없으면 빈 맵.
     *                         🔴 이것까지 있어야 {@code max_per_tank} 가 온전히 돈다 —
     *                         빈 맵이면 "같은 종이 있다" 를 1마리로 셈하므로,
     *                         흰동가리 2마리를 키우는 어항에 1마리를 더하는 요청이
     *                         합계 2마리로 계산돼 상한 2를 통과한다(실제로는 3마리다)
     */
    public static CohabitationResult judge(MarineSpecies candidate,
                                           List<MarineSpecies> current,
                                           Integer tankVolumeLiter,
                                           Map<Long, SpeciesConflict> conflicts,
                                           int quantity,
                                           Map<Long, Integer> keptQuantities) {
        Map<Long, SpeciesConflict> known = conflicts == null ? Map.of() : conflicts;
        Map<Long, Integer> kept = keptQuantities == null ? Map.of() : keptQuantities;

        List<CohabitationResult.PairwiseCompat> pairwise = new ArrayList<>();
        Set<String> tips = new LinkedHashSet<>();   // 같은 안내가 종마다 반복되지 않게
        int totalPenalty = 0;

        for (MarineSpecies target : current) {
            PairVerdict verdict = judgePair(candidate, target, conflictWith(known, target), tips);
            totalPenalty += verdict.penalty();
            pairwise.add(new CohabitationResult.PairwiseCompat(
                    target.getCommonName(), verdict.stage(), verdict.reason()));
        }

        int wanted = Math.max(1, quantity);
        totalPenalty += judgeTankSize(candidate, tankVolumeLiter, tips);
        totalPenalty += judgeConspecific(candidate, current, wanted, kept, tips);

        addAdvisories(candidate, tips);

        if (current.isEmpty()) {
            tips.add("현재 사육 중인 생물이 없어 1:1 비교를 하지 않았습니다.");
        }

        int score = Math.max(0, 100 - totalPenalty);
        Stage stage = toStage(score);

        return new CohabitationResult(stage, score,
                summarize(candidate.getCommonName(), stage),
                List.copyOf(pairwise), List.copyOf(tips));
    }

    /**
     * 충돌 맵에서 이 종의 충돌을 꺼낸다.
     *
     * <p>🔴 {@code Map.of()} 는 불변 맵이라 {@code get(null)} 이 NPE 를 던진다
     * ({@code HashMap} 은 null 을 돌려준다). 단위 테스트는 {@code speciesId} 를
     * 채우지 않고 종을 만드는 경우가 있어 실제로 터졌다.
     */
    private static SpeciesConflict conflictWith(Map<Long, SpeciesConflict> known, MarineSpecies target) {
        Long id = target.getSpeciesId();
        return id == null ? null : known.get(id);
    }

    /** 같은 종인가. 번호가 없으면(단위 테스트) 이름으로 비교한다. */
    private static boolean sameSpecies(MarineSpecies a, MarineSpecies b) {
        if (a.getSpeciesId() != null && b.getSpeciesId() != null) {
            return a.getSpeciesId().equals(b.getSpeciesId());
        }
        return a.getCommonName() != null && a.getCommonName().equals(b.getCommonName());
    }

    /**
     * 후보와 기존 종 한 마리를 비교한다.
     *
     * <p>🔴 같은 종이면 쌍 규칙을 돌리지 않는다. "흰동가리 둘 다 영역성이 있어 구역 다툼" 은
     * 틀린 말은 아니지만, 같은 종끼리 둘 수 있는지는 {@code conspecific_policy} 가 답할
     * 문제다(흰동가리는 {@code PAIR_OK} 다). 쌍 규칙까지 돌리면 같은 사안으로 두 번 감점된다.
     */
    private static PairVerdict judgePair(MarineSpecies candidate, MarineSpecies target,
                                        SpeciesConflict conflict, Set<String> tips) {
        List<String> reasons = new ArrayList<>();
        int penalty = 0;

        String cName = candidate.getCommonName();
        String tName = target.getCommonName();

        if (sameSpecies(candidate, target)) {
            return new PairVerdict(Stage.NORMAL,
                    "같은 종입니다. 동종 합사 가능 여부는 아래 안내를 확인해 주세요.", 0);
        }

        // ── 알려진 충돌 — 가장 강한 근거. OATA 원문을 그대로 쓴다 ──────
        if (conflict != null) {
            boolean high = conflict.getSeverity() == ConflictSeverity.HIGH;
            penalty += high ? PENALTY_CRITICAL : PENALTY_WARNING;
            reasons.add("%s%s %s%s 알려진 상성 충돌이 있습니다 — %s (%s)".formatted(
                    cName, Josa.waGwa(cName), tName, Josa.eunNeun(tName),
                    conflict.getReason(), conflict.getSource()));
        }

        // ── 수온 ──────────────────────────────────────────────
        if (hasRange(candidate.getTempMin(), candidate.getTempMax(), target.getTempMin(), target.getTempMax())) {
            if (!overlaps(candidate.getTempMin(), candidate.getTempMax(),
                    target.getTempMin(), target.getTempMax())) {
                penalty += PENALTY_CRITICAL;
                reasons.add("적정 수온 범위가 겹치지 않습니다 (%s: %s~%s℃ / %s: %s~%s℃)".formatted(
                        cName, candidate.getTempMin(), candidate.getTempMax(),
                        tName, target.getTempMin(), target.getTempMax()));
            }
        } else {
            tips.add("수온 정보가 없는 종이 있어 수온 비교는 제외했습니다.");
        }

        // ── pH ────────────────────────────────────────────────
        if (hasRange(candidate.getPhMin(), candidate.getPhMax(), target.getPhMin(), target.getPhMax())) {
            if (!overlaps(candidate.getPhMin(), candidate.getPhMax(),
                    target.getPhMin(), target.getPhMax())) {
                penalty += PENALTY_CRITICAL;
                reasons.add("적정 pH 범위가 겹치지 않습니다 (%s: %s~%s / %s: %s~%s)".formatted(
                        cName, candidate.getPhMin(), candidate.getPhMax(),
                        tName, target.getPhMin(), target.getPhMax()));
            }
        } else {
            tips.add("pH 정보가 없는 종이 있어 pH 비교는 제외했습니다.");
        }

        // ── 태그 조합 ─────────────────────────────────────────
        // 포식은 잡아먹히는 쪽이 죽으므로 치명으로 본다. 방향은 양쪽 다 검사한다.
        if (eitherWay(candidate, target, SpeciesTag.PREDATOR, SpeciesTag.SHY_VULNERABLE)) {
            penalty += PENALTY_CRITICAL;
            reasons.add("포식 위험이 있습니다 — %s".formatted(
                    describePair(candidate, target, SpeciesTag.PREDATOR, "포식성", "위축되기 쉬운")));
        }
        if (eitherWay(candidate, target, SpeciesTag.TERRITORIAL, SpeciesTag.SHY_VULNERABLE)) {
            penalty += PENALTY_WARNING;
            reasons.add("위축 위험이 있습니다 — %s".formatted(
                    describePair(candidate, target, SpeciesTag.TERRITORIAL, "영역성 있는", "위축되기 쉬운")));
        }
        if (eitherWay(candidate, target, SpeciesTag.BOISTEROUS, SpeciesTag.FEEDING_SENSITIVE)) {
            penalty += PENALTY_WARNING;
            reasons.add("급이 방해 위험이 있습니다 — %s".formatted(
                    describePair(candidate, target, SpeciesTag.BOISTEROUS, "활발한", "급이에 민감한")));
        }
        if (candidate.hasTag(SpeciesTag.TERRITORIAL) && target.hasTag(SpeciesTag.TERRITORIAL)) {
            penalty += PENALTY_WARNING;
            reasons.add("%s%s %s 둘 다 영역성이 있어 구역 다툼이 생길 수 있습니다."
                    .formatted(cName, Josa.waGwa(cName), tName));
        }

        // ── 공격성 ────────────────────────────────────────────
        Aggression a = candidate.getAggression();
        Aggression b = target.getAggression();
        if (a == null || b == null) {
            tips.add("공격성 정보가 없는 종이 있어 공격성 비교는 제외했습니다.");
        } else if (a == Aggression.AGGRESSIVE || b == Aggression.AGGRESSIVE) {
            penalty += PENALTY_WARNING;
            reasons.add("공격적인 종이 포함되어 있습니다 (%s: %s / %s: %s)".formatted(
                    cName, korean(a), tName, korean(b)));
        } else if (a == Aggression.SEMI_AGGRESSIVE && b == Aggression.SEMI_AGGRESSIVE) {
            penalty += PENALTY_WARNING;
            reasons.add("양쪽 모두 준공격성이라 영역 다툼이 생길 수 있습니다.");
        }

        if (reasons.isEmpty()) {
            reasons.add("알려진 충돌 목록에 없고 공격성·특성 충돌도 없습니다.");
        }

        // 🔴 겹치는 규칙 때문에 점수가 폭주하지 않도록 자른다. 이유는 전부 남긴다.
        int capped = Math.min(penalty, PENALTY_MAX_PER_PAIR);

        return new PairVerdict(toStage(Math.max(0, 100 - capped)), String.join(" ", reasons), capped);
    }

    /** 어항이 이 종을 담을 만큼 큰가. 후보 종에만 걸리는 검사라 쌍별이 아니다. */
    private static int judgeTankSize(MarineSpecies candidate, Integer tankVolumeLiter, Set<String> tips) {
        Integer required = candidate.getMinTankLiter();
        String name = candidate.getCommonName();

        if (required == null) {
            tips.add("%s의 최소 사육 용량 정보가 없어 어항 크기 검사는 제외했습니다.".formatted(name));
            return 0;
        }
        if (tankVolumeLiter == null) {
            tips.add("어항 용량이 등록돼 있지 않아 크기 검사는 제외했습니다. 어항 정보에 용량을 입력해 주세요.");
            return 0;
        }
        if (tankVolumeLiter < required) {
            tips.add("%s%s 최소 %dL 이상이 권장됩니다. 현재 어항은 %dL입니다."
                    .formatted(name, Josa.eunNeun(name), required, tankVolumeLiter));
            return PENALTY_WARNING;
        }
        return 0;
    }

    /**
     * 같은 종을 이미 키우고 있는가. {@code quantity} 는 <b>추가분</b>이라 이미 있는 수와 더해야
     * {@code maxPerTank} 를 제대로 본다.
     *
     * <p>{@code current} 는 중복 없는 종 목록이라 후보가 그 안에 있으면 "이미 있다" 는 뜻이고,
     * 몇 마리인지는 {@code keptQuantities} 가 답한다.
     */
    private static int judgeConspecific(MarineSpecies candidate, List<MarineSpecies> current,
                                       int quantity, Map<Long, Integer> keptQuantities,
                                       Set<String> tips) {
        boolean alreadyKept = current.stream().anyMatch(s -> sameSpecies(s, candidate));
        String name = candidate.getCommonName();
        String josa = Josa.eunNeun(name);
        Integer max = candidate.getMaxPerTank();

        // 🔴 마리 수를 봐야 "처음부터 여러 마리" 를 잡는다. 이미 키우고 있는지만 보면
        //    빈 어항에 1마리 제한 종을 3마리 넣겠다는 요청이 그냥 통과한다.
        int existing = existingCountOf(candidate, alreadyKept, keptQuantities);
        int total = existing + quantity;

        if (max != null && total > max) {
            if (max == 1) {
                tips.add(alreadyKept
                        ? "%s%s 어항당 1마리만 권장됩니다. 이미 사육 중이라 추가를 권하지 않습니다."
                                .formatted(name, josa)
                        : "%s%s 어항당 1마리만 권장됩니다. %d마리는 권하지 않습니다."
                                .formatted(name, josa, quantity));
            } else if (alreadyKept) {
                // 🔴 "요청한 N마리" 라고 쓰지 않는다 — 사용자가 요청한 건 추가분이고
                //    상한을 넘긴 건 합계다. 둘을 같은 숫자로 부르면 화면에서
                //    "2마리 요청했는데 왜 3마리라고 하지" 가 된다.
                tips.add("%s%s 어항당 %d마리까지 권장됩니다. 이미 %d마리가 있어 %d마리를 더하면 %d마리가 됩니다."
                        .formatted(name, josa, max, existing, quantity, total));
            } else {
                tips.add("%s%s 어항당 %d마리까지 권장됩니다. 요청한 %d마리는 그보다 많습니다."
                        .formatted(name, josa, max, total));
            }
            return PENALTY_WARNING;
        }

        if (alreadyKept && max == null) {
            tips.add("%s%s 이미 사육 중입니다. 동종 합사 가능 여부를 확인해 주세요.".formatted(name, josa));
        }

        // 생물부하 안내 — 감점하지 않는다. 여과 용량을 우리가 모른다.
        if (quantity > BIOLOAD_HINT_QUANTITY) {
            tips.add("%d마리는 적지 않습니다. 여과·산소 공급에 여유가 있는지 확인해 주세요."
                    .formatted(quantity));
        }
        return 0;
    }

    /**
     * 어항에 이미 있는 이 종의 마릿수.
     *
     * <p>🔴 <b>모르면 0 이 아니라 1 이다.</b> 같은 종이 목록에 있다는 것은 이미 확인했으므로
     * ({@code alreadyKept}) 0 으로 두면 <b>있는 개체를 없다고 셈하는 것</b>이 된다.
     * "NULL 은 0 이 아니다" 를 여기서도 지킨다 — 모르는 쪽으로 틀리되 위험을 낮게 보지 않는다.
     *
     * <p>번호 없는 종({@code speciesId == null})은 단위 테스트가 만드는 형태다.
     * 맵으로 찾을 수 없으므로 같은 폴백을 탄다.
     */
    private static int existingCountOf(MarineSpecies candidate, boolean alreadyKept,
                                       Map<Long, Integer> keptQuantities) {
        if (!alreadyKept) {
            return 0;
        }
        Long id = candidate.getSpeciesId();
        Integer counted = id == null ? null : keptQuantities.get(id);
        return counted == null || counted < 1 ? 1 : counted;
    }

    /**
     * 감점 없는 안내. 우리가 확인할 수 없는 조건들이다.
     *
     * <p>입수 이력을 기록하지 않고, {@code tank_livestock} 은 무척추를 담지 않으며,
     * 산호가 있는지도 모른다. 모르는 걸로 점수를 깎으면 거짓이 된다.
     */
    private static void addAdvisories(MarineSpecies candidate, Set<String> tips) {
        String name = candidate.getCommonName();

        StockingOrder order = candidate.getStockingOrder();
        if (order == StockingOrder.LAST) {
            tips.add("%s%s 다른 종을 먼저 넣은 뒤 마지막에 입식하면 영역성을 억제할 수 있습니다."
                    .formatted(name, Josa.eunNeun(name)));
        } else if (order == StockingOrder.LATE_SIMULTANEOUS) {
            tips.add("%s%s 체형이 비슷한 개체끼리 동시에, 입식 후반부에 넣는 것이 좋습니다."
                    .formatted(name, Josa.eunNeun(name)));
        }

        if (candidate.getInvertebrateSafety() == InvertebrateSafety.RISK) {
            tips.add("%s%s 새우·소라게 같은 무척추를 해칠 수 있습니다. 함께 키우신다면 주의해 주세요."
                    .formatted(name, Josa.eunNeun(name)));
        }

        if (candidate.hasTag(SpeciesTag.CORAL_NIPPER)) {
            tips.add("%s%s 산호나 조개를 쪼을 수 있습니다.".formatted(name, Josa.eunNeun(name)));
        }

        if (candidate.hasTag(SpeciesTag.SPECIALIST_SETUP)) {
            tips.add("%s%s 전용 수조 구성이 필요한 종입니다. 일반 혼영 수조에는 적합하지 않습니다."
                    .formatted(name, Josa.eunNeun(name)));
        }
    }

    /** 두 태그가 어느 방향으로든 짝을 이루는가. (A가 포식·B가 소심) 또는 그 반대. */
    private static boolean eitherWay(MarineSpecies a, MarineSpecies b, SpeciesTag first, SpeciesTag second) {
        return (a.hasTag(first) && b.hasTag(second)) || (b.hasTag(first) && a.hasTag(second));
    }

    /** "쏨뱅이는 포식성 종이고 실고기는 위축되기 쉬운 종입니다" 를 방향에 맞게 만든다. */
    private static String describePair(MarineSpecies a, MarineSpecies b,
                                      SpeciesTag firstTag, String firstLabel, String secondLabel) {
        MarineSpecies holder = a.hasTag(firstTag) ? a : b;
        MarineSpecies other = holder == a ? b : a;
        return "%s%s %s 종이고 %s%s %s 종입니다".formatted(
                holder.getCommonName(), Josa.eunNeun(holder.getCommonName()), firstLabel,
                other.getCommonName(), Josa.eunNeun(other.getCommonName()), secondLabel);
    }

    /** 앱과 같은 기준으로 점수를 상태로 바꾼다. */
    private static Stage toStage(int score) {
        if (score >= NORMAL_THRESHOLD) {
            return Stage.NORMAL;
        }
        if (score >= WARNING_THRESHOLD) {
            return Stage.CAUTION;
        }
        return Stage.DANGER;
    }

    /**
     * 요약 한 줄. 앱은 이 자리에 "AI 분석 요약" 라벨을 달아 보여준다.
     *
     * <p>{@code Stage.WARNING}("경고")은 암모니아 전용이라 합사에서는 나오지 않지만,
     * {@code switch} 가 전체 값을 덮어야 컴파일된다 — 나중에 4단계로 늘리더라도
     * 여기서 빠뜨려 터지지 않게 {@code CAUTION} 과 같은 문구를 쓴다.
     */
    private static String summarize(String candidateName, Stage stage) {
        String josa = Josa.eunNeun(candidateName);   // 어종 이름이 데이터에서 오므로 조사를 계산한다
        return switch (stage) {
            case NORMAL -> "%s%s 현재 어항에 함께 두어도 무리가 없어 보입니다.".formatted(candidateName, josa);
            case CAUTION, WARNING -> "%s%s 합사할 수 있지만 주의가 필요합니다.".formatted(candidateName, josa);
            case DANGER -> "%s%s 현재 어항에 합사하지 않는 것을 권합니다.".formatted(candidateName, josa);
        };
    }

    private static boolean hasRange(BigDecimal aMin, BigDecimal aMax, BigDecimal bMin, BigDecimal bMax) {
        return aMin != null && aMax != null && bMin != null && bMax != null;
    }

    /** 두 구간이 한 점이라도 겹치는가. 경계가 같으면 겹치는 것으로 본다. */
    private static boolean overlaps(BigDecimal aMin, BigDecimal aMax, BigDecimal bMin, BigDecimal bMax) {
        return aMin.compareTo(bMax) <= 0 && bMin.compareTo(aMax) <= 0;
    }

    private static String korean(Aggression aggression) {
        return switch (aggression) {
            case PEACEFUL -> "온순";
            case SEMI_AGGRESSIVE -> "준공격성";
            case AGGRESSIVE -> "공격적";
        };
    }

    private record PairVerdict(Stage stage, String reason, int penalty) {
    }
}
