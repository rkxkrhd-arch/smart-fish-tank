package com.smartfishtank.ai.prompt;

import com.smartfishtank.ai.prompt.CohabitContext.KeptNote;
import com.smartfishtank.ai.prompt.CohabitContext.PairNote;
import com.smartfishtank.alert.domain.Stage;
import com.smartfishtank.cohabitation.CohabitationFacts;
import com.smartfishtank.cohabitation.CohabitationResult;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 합사 해설 지시문 조립.
 *
 * <p>이 지시문의 요점은 하나다 — <b>모델은 판정하지 않고 이미 내려진 판정을 설명한다.</b>
 * 그래서 규칙이 만든 것은 전부 넣고, 어종의 원본 속성은 넣지 않는다.
 */
class CohabitPromptBuilderTest {

    private final CohabitPromptBuilder builder = new CohabitPromptBuilder();

    private static CohabitContext context(String stageLabel, int score,
                                          List<KeptNote> kept, List<PairNote> pairwise,
                                          List<String> tips) {
        return new CohabitContext("블루탱", 2, 100, kept, stageLabel, score,
                "블루탱은 합사할 수 있지만 주의가 필요합니다.", pairwise, tips);
    }

    private static CohabitContext basic() {
        return context("주의", 65,
                List.of(new KeptNote("흰동가리", 2)),
                List.of(new PairNote("흰동가리", "주의",
                        "블루탱과 흰동가리 둘 다 영역성이 있어 구역 다툼이 생길 수 있습니다.")),
                List.of());
    }

    // =================================================================
    // 판정을 뒤집지 못하게 하는 못
    // =================================================================

    @Test
    @DisplayName("🔴 등급과 점수를 바꾸지 말라고 못 박는다 — 이게 없으면 배지와 문장이 어긋난다")
    void 판정을_뒤집지_말라() {
        String prompt = builder.build(basic());

        assertThat(prompt).contains("판정 등급과 점수를 바꾸지 마라");
        assertThat(prompt).contains("이미 내려진 판정을 설명하는 것이다");
    }

    @Test
    @DisplayName("🔴 점수 방향을 알려준다 — 높을수록 좋다고 안 적으면 65점을 나쁘게 읽는다")
    void 점수_방향을_적는다() {
        assertThat(builder.build(basic())).contains("적합도 점수는 높을수록 좋다");
    }

    @Test
    @DisplayName("🔴 다른 후보를 언급하지 못하게 한다 — 후보끼리의 궁합은 규칙이 판정하지 않는다")
    void 다른_후보를_막는다() {
        String prompt = builder.build(basic());

        assertThat(prompt).contains("지금 보는 후보는 한 종뿐이다");
        assertThat(prompt).contains("후보끼리 같이 넣어도 되는지는 판단하지 말고");
    }

    @Test
    @DisplayName("🔴 지시문이 없는 절을 가리키지 않는다 — 빈 어항이면 [판정 근거] 절이 아예 없다")
    void 없는_절을_가리키지_않는다() {
        CohabitContext 빈어항 = context("정상", 100, List.of(), List.of(), List.of());

        // 1번 항목은 언제나 존재하는 [판정] 을 가리킨다. 절 이름을 박아두면 그 절이
        // 안 만들어지는 경우에 모델이 근거를 지어내거나 "근거가 없습니다" 를 화면에 낸다.
        assertThat(builder.build(빈어항)).contains("1. 왜 이 판정이 나왔는지 — [판정] 에 적힌 것만 근거로");
    }

    @Test
    @DisplayName("참고 절이 있을 때만 그 읽는 법을 설명한다")
    void 참고_규칙은_조건부() {
        CohabitContext 참고있음 = context("주의", 65, List.of(), List.of(),
                List.of("수온 정보가 없는 종이 있어 수온 비교는 제외했습니다."));

        assertThat(builder.build(참고있음))
                .contains("\"제외했습니다\" 라고 적힌 항목은 검사하지 않은 것이다");
        assertThat(builder.build(basic()))
                .doesNotContain("\"제외했습니다\" 라고 적힌 항목은 검사하지 않은 것이다");
    }

    @Test
    @DisplayName("🔴 비교 대상이 없으면 관계를 지어내지 말라고 못 박는다")
    void 빈_어항이면_관계를_막는다() {
        CohabitContext 빈어항 = context("정상", 100, List.of(), List.of(), List.of());

        assertThat(builder.build(빈어항)).contains("다른 어종과의 관계를 지어내지 마라");
        assertThat(builder.build(basic())).doesNotContain("다른 어종과의 관계를 지어내지 마라");
    }

    // =================================================================
    // 판정 절
    // =================================================================

    @Nested
    @DisplayName("판정")
    class Verdict {

        @Test
        @DisplayName("후보·마릿수·등급·점수·요약이 모두 들어간다")
        void 판정_구성() {
            String prompt = builder.build(basic());

            assertThat(prompt).contains("- 넣으려는 어종: 블루탱 2마리");
            assertThat(prompt).contains("- 판정 등급: 주의 (합사 적합도 65점)");
            assertThat(prompt).contains("블루탱은 합사할 수 있지만 주의가 필요합니다.");
        }

        @Test
        @DisplayName("어항 용량을 적는다")
        void 용량() {
            assertThat(builder.build(basic())).contains("- 어항 용량: 100L");
        }

        @Test
        @DisplayName("🔴 용량이 없으면 \"확인 안 됨\" 이다 — 0L 로 적으면 모델이 이상 신호로 읽는다")
        void 용량_없음() {
            CohabitContext ctx = new CohabitContext("블루탱", 2, null, List.of(), "정상", 100,
                    "요약", List.of(), List.of());

            assertThat(builder.build(ctx)).contains("- 어항 용량: 확인 안 됨");
        }
    }

    // =================================================================
    // 사육 생물
    // =================================================================

    @Nested
    @DisplayName("현재 사육 생물")
    class Kept {

        @Test
        @DisplayName("🔴 마릿수까지 적는다 — 사용자가 요구한 \"내 어항 상태\" 가 이 줄이다")
        void 마릿수를_적는다() {
            CohabitContext ctx = context("주의", 65,
                    List.of(new KeptNote("흰동가리", 2), new KeptNote("모래 망둑어", 1)),
                    List.of(), List.of());

            String prompt = builder.build(ctx);

            assertThat(prompt).contains("· 흰동가리 2마리");
            assertThat(prompt).contains("· 모래 망둑어 1마리");
        }

        @Test
        @DisplayName("빈 어항이면 그렇다고 적는다 — 빈칸으로 두면 모델이 어종을 지어낸다")
        void 빈_어항() {
            CohabitContext ctx = context("정상", 100, List.of(), List.of(), List.of());

            assertThat(builder.build(ctx)).contains("- 현재 사육 생물: 없습니다. 빈 어항입니다.");
        }
    }

    // =================================================================
    // 판정 근거
    // =================================================================

    @Nested
    @DisplayName("판정 근거")
    class Grounds {

        @Test
        @DisplayName("1:1 판정의 이유를 그대로 싣는다 — 모델이 쓸 수 있는 사실의 거의 전부다")
        void 쌍별_이유() {
            String prompt = builder.build(basic());

            assertThat(prompt).contains("[판정 근거] 기존 생물과의 1:1 판정");
            assertThat(prompt).contains(
                    "· 흰동가리 — 주의 — 블루탱과 흰동가리 둘 다 영역성이 있어 구역 다툼이 생길 수 있습니다.");
        }

        @Test
        @DisplayName("🔴 비교 대상이 없으면 절 자체를 만들지 않는다 — \"없음\" 을 문제없음으로 읽는다")
        void 쌍이_없으면_절이_없다() {
            CohabitContext ctx = context("정상", 100, List.of(), List.of(), List.of());

            assertThat(builder.build(ctx)).doesNotContain("[판정 근거] 기존 생물과의 1:1 판정");
        }

        @Test
        @DisplayName("참고 사항을 그대로 싣는다")
        void 참고사항() {
            CohabitContext ctx = context("주의", 65, List.of(), List.of(),
                    List.of("수온 정보가 없는 종이 있어 수온 비교는 제외했습니다."));

            String prompt = builder.build(ctx);

            assertThat(prompt).contains("[참고]");
            assertThat(prompt).contains("· 수온 정보가 없는 종이 있어 수온 비교는 제외했습니다.");
        }

        @Test
        @DisplayName("참고 사항이 없으면 절을 만들지 않는다")
        void 참고사항_없음() {
            assertThat(builder.build(basic())).doesNotContain("\n[참고]\n");
        }
    }

    // =================================================================
    // 원본 속성을 넣지 않는다
    // =================================================================

    @Test
    @DisplayName("🔴 지시문에 어종 원본 속성이 없다 — 주면 모델이 판정을 다시 한다")
    void 원본_속성은_없다() {
        String prompt = builder.build(basic());

        // 공격성·태그 같은 원자료는 pairwise 의 reason 에 규칙이 해석한 형태로만 들어간다.
        // 이것들이 프롬프트에 나타나기 시작하면 CohabitContext 의 결정이 깨진 것이다.
        assertThat(prompt).doesNotContain("aggression");
        assertThat(prompt).doesNotContain("PEACEFUL");
        assertThat(prompt).doesNotContain("TERRITORIAL");
        assertThat(prompt).doesNotContain("성향:");
    }

    // =================================================================
    // 판정 결과 → 재료 변환
    // =================================================================

    @Nested
    @DisplayName("CohabitContext.from")
    class From {

        @Test
        @DisplayName("등급을 한글로 바꾼다 — 모델에게 영문 enum 을 보내지 않는다")
        void 등급을_한글로() {
            CohabitationResult result = new CohabitationResult(Stage.DANGER, 30, "요약",
                    List.of(new CohabitationResult.PairwiseCompat("실고기", Stage.DANGER, "포식 위험")),
                    List.of());
            CohabitationFacts facts = new CohabitationFacts(result, "쏨뱅이", 1, 100,
                    List.of(new CohabitationFacts.KeptSpecies("실고기", 3)));

            CohabitContext ctx = CohabitContext.from(facts);

            assertThat(ctx.stageLabel()).isEqualTo("위험");
            assertThat(ctx.pairwise().get(0).stageLabel()).isEqualTo("위험");
        }

        @Test
        @DisplayName("🔴 점수를 다시 계산하지 않는다 — 계산이 두 곳에 있으면 화면과 해설이 달라진다")
        void 점수를_그대로_옮긴다() {
            CohabitationResult result = new CohabitationResult(Stage.CAUTION, 65, "요약",
                    List.of(), List.of("참고"));
            CohabitationFacts facts = new CohabitationFacts(result, "블루탱", 2, 380, List.of());

            CohabitContext ctx = CohabitContext.from(facts);

            assertThat(ctx.score()).isEqualTo(65);
            assertThat(ctx.verdict()).isEqualTo("요약");
            assertThat(ctx.tips()).containsExactly("참고");
            assertThat(ctx.candidateName()).isEqualTo("블루탱");
            assertThat(ctx.quantity()).isEqualTo(2);
            assertThat(ctx.tankVolumeLiter()).isEqualTo(380);
        }

        @Test
        @DisplayName("사육 마릿수를 그대로 옮긴다")
        void 사육_마릿수() {
            CohabitationResult result = new CohabitationResult(Stage.NORMAL, 100, "요약",
                    List.of(), List.of());
            CohabitationFacts facts = new CohabitationFacts(result, "블루탱", 1, 100,
                    List.of(new CohabitationFacts.KeptSpecies("흰동가리", 2)));

            CohabitContext ctx = CohabitContext.from(facts);

            assertThat(ctx.kept()).containsExactly(new KeptNote("흰동가리", 2));
        }
    }
}
