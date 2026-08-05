package com.smartfishtank.ai.prompt;

import com.smartfishtank.ai.prompt.GraphContext.AlertFlow;
import com.smartfishtank.ai.prompt.GraphContext.AlertNote;
import com.smartfishtank.ai.prompt.GraphContext.Feeding;
import com.smartfishtank.ai.prompt.GraphContext.Profile;
import com.smartfishtank.ai.prompt.GraphContext.SpeciesNote;
import com.smartfishtank.ai.prompt.GraphContext.TrendPoint;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 그래프 카드 지시문 조립.
 *
 * <p>알림 리포트와 달리 <b>설명할 사건이 대개 없다.</b> 그래서 원인은 조건부로만 묻는다 —
 * 근거 없이 물으면 모델은 아무 일도 없는 구간에서 없는 이상을 만들어낸다.
 */
class GraphPromptBuilderTest {

    private final GraphPromptBuilder builder = new GraphPromptBuilder();

    private static final SpeciesNote CLOWNFISH =
            new SpeciesNote("흰동가리", 1, "온순함", "산호와 공생하며 수질 변화에 비교적 강합니다.");

    // =================================================================
    // 통계
    // =================================================================

    @Test
    @DisplayName("연속형은 최고·평균·최저를 준다")
    void continuousMetricGivesMaxAvgMin() {
        String prompt = builder.build(continuous());

        assertThat(prompt)
                .contains("지표: 수온")
                .contains("24시간 최고: 26.8 ℃")
                .contains("24시간 평균: 25.9 ℃")
                .contains("24시간 최저: 25.1 ℃");
    }

    @Test
    @DisplayName("등급형은 최고 등급과 이탈 횟수를 준다 — 평균은 물리적으로 무의미해 넣지 않는다")
    void levelMetricGivesWorstAndCount() {
        String prompt = builder.build(ammonia("경고", 3));

        assertThat(prompt)
                .contains("24시간 최고 등급: 경고")
                .contains("24시간 정상 이탈 횟수: 3회")
                .doesNotContain("24시간 평균");
    }

    @Test
    @DisplayName("🔴 이탈 횟수가 없으면 \"확인 안 됨\" 이다 — 0회라고 적으면 죽은 센서를 안전하다고 설명한다")
    void missingAbnormalCountIsNotZero() {
        String prompt = builder.build(ammonia("정상", null));

        assertThat(prompt)
                .contains("24시간 정상 이탈 횟수: 확인 안 됨")
                .doesNotContain("0회");
    }

    @Test
    @DisplayName("🔴 마지막 수신 시각을 준다 — 없으면 죽은 센서를 현재 상태로 설명한다")
    void includesLastReceivedAt() {
        assertThat(builder.build(continuous())).contains("마지막 수신 시각: 08-03 14:00");
    }

    @Test
    @DisplayName("마지막 수신 시각이 없으면 \"확인 안 됨\" 이다")
    void missingLastReceivedAtIsUnknown() {
        GraphContext neverReceived = new GraphContext(GraphContext.SCHEMA_VERSION, 1L,
                "TEMPERATURE", "수온", "HOUR", "08-02 14:00", "08-03 14:00", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, null,
                "24.0", "26.0", List.of(), List.of(), null, null, null);

        assertThat(builder.build(neverReceived)).contains("마지막 수신 시각: 확인 안 됨");
    }

    // =================================================================
    // 추이
    // =================================================================

    @Test
    @DisplayName("화면 구간의 버킷을 준다 — 이게 없으면 시간/일 토글을 바꿔도 같은 문장이 나온다")
    void includesTrendOfVisibleWindow() {
        String prompt = builder.build(continuous());

        assertThat(prompt)
                .contains("화면 구간(1시간 단위) 추이:")
                .contains("08-03 13:00 — 25.4 ℃")
                .contains("08-03 14:00 — 26.8 ℃");
    }

    @Test
    @DisplayName("구간 이름을 한국어로 바꿔 준다 — 모델에게 영문 enum 을 보내지 않는다")
    void translatesIntervalLabel() {
        GraphContext day = new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "TEMPERATURE", "수온",
                "DAY", "08-02 14:00", "08-03 14:00", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, "08-03 14:00",
                "24.0", "26.0", List.of(new TrendPoint("08-03 00:00", "25.4")), List.of(), null, null, null);

        assertThat(builder.build(day)).contains("화면 구간(하루 단위) 추이:");
    }

    // =================================================================
    // 어종 — 축약된 형태 (S15P11E205-251)
    // =================================================================

    @Nested
    @DisplayName("어종 절")
    class 어종절 {

        @Test
        @DisplayName("어종이 없으면 가정하지 말라고 못 박는다")
        void tellsModelNotToAssumeSpecies() {
            assertThat(builder.build(continuous())).contains("등록된 생물이 없습니다");
        }

        @Test
        @DisplayName("종별로 실제 다른 것만 싣는다 — 이름·수량·성향·사육 메모")
        void includesOnlyPerSpeciesFacts() {
            assertThat(builder.build(withSpecies()))
                    .contains("· 흰동가리 1마리")
                    .contains("성향: 온순함")
                    .contains("사육 메모: 산호와 공생하며");
        }

        @Test
        @DisplayName("🔴 도감 범위를 어종마다 반복하지 않는다 — 44종이 전부 같은 값이라 똑같은 줄이 쌓인다")
        void doesNotRepeatRangesPerSpecies() {
            GraphContext threeSpecies = new GraphContext(GraphContext.SCHEMA_VERSION, 1L,
                    "TEMPERATURE", "수온", "HOUR", "08-02 14:00", "08-03 14:00", 1440,
                    "26.8", "25.9", "25.1", "℃", null, null, "08-03 14:00",
                    "24.0", "26.0", List.of(),
                    List.of(CLOWNFISH,
                            new SpeciesNote("블루탱", 2, "다소 공격적", "넓은 유영 공간이 필요합니다."),
                            new SpeciesNote("청줄청소놀래기", 1, "온순함", null)),
                    null, null, null);

            String prompt = builder.build(threeSpecies);

            // 적정 범위는 교집합 한 줄로만 나온다. 어종이 3마리여도 한 번이다.
            assertThat(prompt.split("공통 적정 범위", -1)).hasSize(2);
            assertThat(prompt).doesNotContain("적정 수온").doesNotContain("적정 pH");
        }

        @Test
        @DisplayName("사육 메모가 없는 어종은 그 칸을 비운 채 이름만 싣는다")
        void omitsMissingCareNote() {
            GraphContext noNote = new GraphContext(GraphContext.SCHEMA_VERSION, 1L,
                    "TEMPERATURE", "수온", "HOUR", "08-02 14:00", "08-03 14:00", 1440,
                    "26.8", "25.9", "25.1", "℃", null, null, "08-03 14:00",
                    "24.0", "26.0", List.of(),
                    List.of(new SpeciesNote("흰동가리", 1, "온순함", null)), null, null, null);

            assertThat(builder.build(noNote))
                    .contains("· 흰동가리 1마리 — 성향: 온순함")
                    .doesNotContain("사육 메모");
        }
    }

    // =================================================================
    // 도감 교집합
    // =================================================================

    @Test
    @DisplayName("공통 적정 범위를 한 줄로 준다 — 없으면 모델이 판단 기준을 지어낸다")
    void includesIntersectionRange() {
        assertThat(builder.build(withSpecies())).contains("이 어항 어종의 공통 적정 범위: 24.0 ~ 26.0 ℃");
    }

    @Test
    @DisplayName("🔴 범위가 없으면 줄 자체를 빼고 \"확인 안 됨\" 으로 적지 않는다 — 기준 없음을 이상 신호로 읽는다")
    void omitsRangeLineWhenAbsent() {
        String prompt = builder.build(ammonia("정상", 0));

        assertThat(prompt).doesNotContain("공통 적정 범위");
    }

    // =================================================================
    // 🔴 조건부 원인 — 이 티켓의 핵심 결정 (2026-08-04)
    // =================================================================

    @Nested
    @DisplayName("원인은 조건부로만 묻는다")
    class 조건부원인 {

        @Test
        @DisplayName("🔴 알림이 없으면 원인을 아예 묻지 않고, 추측하지 말라고 못 박는다")
        void neverAsksForCauseWithoutAlerts() {
            String prompt = builder.build(continuous());

            assertThat(prompt)
                    .doesNotContain("[알림]")
                    .doesNotContain("왜 벗어났는지")
                    .contains("이 구간에 알림이 없었다. 원인을 추측하지 말고, 값의 움직임만 설명해라.");
        }

        @Test
        @DisplayName("알림이 있으면 이유 항목을 넣고 [알림] 절을 근거로 준다")
        void asksForCauseWhenAlertsExist() {
            String prompt = builder.build(withAlerts());

            assertThat(prompt)
                    .contains("- [알림] 에 적힌 것을 근거로, 값이 왜 벗어났는지")
                    .contains("[알림] 최근 24시간 이 지표의 등급 변화")
                    .contains("· 08-03 12:30 — 주의 · 상한 초과 · 26.8 ℃")
                    .doesNotContain("원인을 추측하지 말고");
        }

        @Test
        @DisplayName("🔴 알림 0건을 \"0건\" 이라고 적지 않는다 — 모델이 그 글자를 문장에 인용한다")
        void doesNotWriteZeroAlertCount() {
            assertThat(builder.build(continuous())).doesNotContain("알림: 0건").doesNotContain("알림 0건");
        }

        @Test
        @DisplayName("방향·측정값이 없는 알림도 등급과 시각만으로 싣는다")
        void handlesAlertWithoutDirectionOrValue() {
            GraphContext ammoniaAlert = new GraphContext(GraphContext.SCHEMA_VERSION, 1L,
                    "AMMONIA", "암모니아", "HOUR", "08-02 14:00", "08-03 14:00", 20,
                    null, null, null, "", "경고", 2, "08-03 14:00",
                    null, null, List.of(), List.of(),
                    flow(1, null, new AlertNote("경고", null, null, "08-03 09:15")), null, null);

            assertThat(builder.build(ammoniaAlert)).contains("· 08-03 09:15 — 경고");
        }

        @Test
        @DisplayName("3건 이하면 그 몇 건을 그대로 보여준다 — 횟수 줄이 같은 내용을 두 번 말한다")
        void smallFlowIsListedPlainly() {
            String prompt = builder.build(withAlerts());

            assertThat(prompt)
                    .doesNotContain("등급이 바뀐 횟수")
                    .doesNotContain("처음 바뀐 시점")
                    .doesNotContain("최근 변화");
        }

        @Test
        @DisplayName("🔴 4건 이상이면 횟수·첫 전이·최근 3건으로 접는다 — 전부 실으면 토큰이 알림 목록에 다 간다")
        void largeFlowIsFolded() {
            String prompt = builder.build(bigFlow(38, false));

            assertThat(prompt)
                    .contains("등급이 바뀐 횟수: 38회")
                    .contains("위험 16회 · 주의 6회 · 정상 복귀 16회")
                    .contains("처음 바뀐 시점: 08-03 15:20 — 주의 · 상한 초과 · 26.50 ℃")
                    .contains("최근 변화:")
                    .contains("· 08-03 20:55 — 위험 · 상한 초과 · 28.06 ℃");
        }

        @Test
        @DisplayName("🔴 위험한 등급부터 센다 — 사전순이면 \"정상 복귀\" 가 앞에 와 결론처럼 읽힌다")
        void countsAreOrderedBySeverity() {
            String prompt = builder.build(bigFlow(38, false));

            assertThat(prompt.indexOf("위험 16회")).isLessThan(prompt.indexOf("정상 복귀 16회"));
        }

        @Test
        @DisplayName("🔴 조회 상한에 걸리면 횟수를 단정하지 않는다 — 조용히 자르면 모델이 상한을 실제값으로 말한다")
        void truncatedFlowSaysAtLeast() {
            assertThat(builder.build(bigFlow(200, true)))
                    .contains("등급이 바뀐 횟수: 200회 이상(측정 상한에 걸려 더 있었을 수 있음)");
        }

        @Test
        @DisplayName("전이가 많아도 알림 절은 여섯 줄을 넘지 않는다")
        void flowSectionHasFixedSize() {
            // 🔴 "[알림]" 으로 자르면 안 된다 — 그 글자가 지시문 항목에도 있어서 [입력] 절까지 딸려온다.
            //    절 헤더 전체로 잘라야 알림 절만 남는다.
            String section = builder.build(bigFlow(38, false))
                    .split("\\[알림\\] 최근 24시간 이 지표의 등급 변화")[1];

            assertThat(section.lines().filter(l -> !l.isBlank()).count())
                    .as("횟수 · 첫 전이 · 최근 변화 머리줄 + 최근 3건 = 6줄")
                    .isLessThanOrEqualTo(6);
        }
    }

    // =================================================================
    // 원본 24시간 특징 (S15P11E205-274)
    // =================================================================

    @Nested
    @DisplayName("24시간 특징 절")
    class 특징절 {

        @Test
        @DisplayName("🔴 최고·최저에 관측 시각을 괄호로 붙인다 — 이게 없으면 \"언제\" 를 쓸 수 없다")
        void attachesObservedTimes() {
            String prompt = builder.build(withProfile(fullProfile()));

            assertThat(prompt)
                    .contains("24시간 최고: 26.8 ℃ (08-03 14:32)")
                    .contains("24시간 최저: 25.1 ℃ (08-03 04:11)")
                    // 평균은 한 시점의 값이 아니라 구간의 값이다. 시각을 붙이면 거짓이 된다.
                    .contains("24시간 평균: 25.9 ℃\n");
        }

        @Test
        @DisplayName("특징이 없으면 괄호를 붙이지 않는다 — \"(확인 안 됨)\" 은 측정 이상으로 읽힌다")
        void omitsParenthesisWithoutProfile() {
            assertThat(builder.build(continuous()))
                    .contains("24시간 최고: 26.8 ℃\n")
                    .doesNotContain("(확인 안 됨)");
        }

        @Test
        @DisplayName("범위 밖 체류 시간을 상한·하한 따로 준다 — 사용자가 할 조치가 정반대다")
        void splitsOutsideDwellByDirection() {
            String prompt = builder.build(withProfile(fullProfile()));

            assertThat(prompt)
                    .contains("적정 상한을 넘어 있던 시간: 4시간 12분(관측 시간의 17.5%)")
                    .contains("적정 하한에 못 미친 시간: 20분(관측 시간의 1.4%)");
        }

        @Test
        @DisplayName("🔴 체류 시간이 없으면 줄 자체를 뺀다 — \"0분\" 이 문장에 인용된다")
        void omitsZeroDwell() {
            Profile noDwell = new Profile("08-03 14:32", "08-03 04:11", "0.48",
                    null, null, null, List.of(), List.of(), List.of(), null);

            assertThat(builder.build(withProfile(noDwell)))
                    .doesNotContain("적정 상한을 넘어")
                    .doesNotContain("적정 하한에 못 미친")
                    .doesNotContain("0분");
        }

        @Test
        @DisplayName("🔴 급변에 부호를 붙여 준다 — 오른 것과 내린 것은 조치가 정반대다")
        void keepsSignOnSwing() {
            assertThat(builder.build(withProfile(fullProfile())))
                    .contains("가장 급했던 변화(15분): 13:45~14:00 +0.91 ℃");
        }

        @Test
        @DisplayName("변동폭에 단위를 붙인다 — 단위 없는 숫자는 모델이 다른 축으로 읽는다")
        void spreadCarriesUnit() {
            assertThat(builder.build(withProfile(fullProfile())))
                    .contains("변동폭(표준편차): 0.48 ℃");
        }

        @Test
        @DisplayName("🔴 결측 구간이 있으면 통계를 24시간으로 단정하지 말라고 못 박는다")
        void gapsAddRule() {
            String prompt = builder.build(withProfile(fullProfile()));

            assertThat(prompt)
                    .contains("수신이 끊긴 구간: 08-03 03:05~04:50")
                    .contains("통계는 그 시간을 뺀 관측분이니 24시간 전체로 단정하지 마라");
        }

        @Test
        @DisplayName("결측이 없으면 그 규칙을 붙이지 않는다 — 없는 구멍을 언급하게 된다")
        void noGapsNoRule() {
            assertThat(builder.build(continuous()))
                    .doesNotContain("수신이 끊긴 구간")
                    .doesNotContain("24시간 전체로 단정하지 마라");
        }

        @Test
        @DisplayName("등급형은 최고 등급에 시각이 붙고 등급별 체류·이탈 시각이 나온다")
        void levelMetricCarriesDwellAndEscapes() {
            Profile levelProfile = new Profile("08-03 09:15", null, null, null, null, null,
                    List.of(), List.of("위험 12분", "주의 1시간 20분", "정상 21시간"),
                    List.of("08-03 04:12", "08-03 09:15"), null);

            String prompt = builder.build(withProfile(ammonia("경고", 2), levelProfile));

            assertThat(prompt)
                    .contains("24시간 최고 등급: 경고 (08-03 09:15)")
                    .contains("상태별 체류 시간: 위험 12분 · 주의 1시간 20분 · 정상 21시간")
                    .contains("정상을 벗어난 시각: 08-03 04:12 · 08-03 09:15");
        }

        @Test
        @DisplayName("🔴 최고 등급이 \"정상\" 이면 시각을 붙이지 않는다 — 창의 첫 표본 시각일 뿐이다")
        void normalWorstLevelHasNoTime() {
            Profile safeProfile = new Profile("08-03 00:00", null, null, null, null, null,
                    List.of(), List.of("정상 24시간"), List.of(), null);

            String prompt = builder.build(withProfile(ammonia("정상", 0), safeProfile));

            assertThat(prompt)
                    .contains("24시간 최고 등급: 정상\n")
                    .doesNotContain("정상 (08-03 00:00)");
        }

        @Test
        @DisplayName("활동량은 야간·주간 대비를 준다 — 휴식 패턴이 해석의 핵심이다")
        void activityCarriesDayNight() {
            Profile activityProfile = new Profile("08-03 19:40", "08-03 03:10", "12",
                    null, null, null, List.of(), List.of("이상 없음 23시간"), List.of(),
                    "야간(00~06시) 평균 21 · 그 외 시간 평균 58");

            assertThat(builder.build(withProfile(activity(), activityProfile)))
                    .contains("- 야간(00~06시) 평균 21 · 그 외 시간 평균 58");
        }
    }

    // =================================================================
    // 급여 (S15P11E205-274)
    // =================================================================

    @Nested
    @DisplayName("급여 절")
    class 급여절 {

        @Test
        @DisplayName("급여 기록이 있으면 절을 만들고 관계를 조건부로 묻는다")
        void feedingSectionAppearsWithRecords() {
            String prompt = builder.build(withFeeding(new Feeding(
                    List.of(new Feeding.Event("08-03 09:30", true),
                            new Feeding.Event("08-03 18:00", true)),
                    List.of("09:30"), true)));

            assertThat(prompt)
                    .contains("[급여] 최근 24시간 사료 급여 기록")
                    .contains("· 08-03 09:30 급여 완료")
                    .contains("· 08-03 18:00 급여 완료")
                    .contains("- [급여] 시각과 값의 움직임 사이에 관계가 보이면 그것만");
        }

        @Test
        @DisplayName("🔴 기록이 없으면 절도 지시 항목도 만들지 않는다 — 없으면 모델이 급여 시각을 지어낸다")
        void noFeedingNoSection() {
            assertThat(builder.build(activity()))
                    .doesNotContain("[급여]")
                    .doesNotContain("급여 완료");
        }

        @Test
        @DisplayName("🔴 예약 시각만 있고 기록이 없으면 절을 만들지 않는다 — -271 이전 급여는 기록이 없다")
        void scheduleAloneDoesNotMakeSection() {
            Feeding scheduleOnly = new Feeding(List.of(), List.of("09:30"), true);

            assertThat(builder.build(withFeeding(scheduleOnly)))
                    .doesNotContain("[급여]")
                    .doesNotContain("09:30");
        }

        @Test
        @DisplayName("🔴 실패한 급여를 성공으로 뭉치지 않는다 — 주지 않은 사료를 줬다고 설명한다")
        void failureIsLabelledAsFailure() {
            Feeding failed = new Feeding(
                    List.of(new Feeding.Event("08-03 09:30", false)), List.of(), null);

            assertThat(builder.build(withFeeding(failed)))
                    .contains("· 08-03 09:30 급여 실패")
                    .doesNotContain("급여 완료");
        }

        @Test
        @DisplayName("🔴 자동 급여가 꺼져 있으면 예약 시각 옆에 밝힌다 — 안 밝히면 실제 급여로 읽는다")
        void marksAutoFeedOff() {
            Feeding autoOff = new Feeding(
                    List.of(new Feeding.Event("08-03 09:30", true)), List.of("18:00"), false);

            assertThat(builder.build(withFeeding(autoOff)))
                    .contains("저장된 예약 시각: 18:00 (자동 급여가 꺼져 있어 이 시각에는 급여되지 않는다)");
        }

        @Test
        @DisplayName("🔴 급여 기록이 있으면 \"원인을 추측하지 마라\" 의 범위를 급여만 예외로 좁힌다")
        void narrowsNoReasonRuleToFeeding() {
            Feeding fed = new Feeding(
                    List.of(new Feeding.Event("08-03 09:30", true)), List.of(), null);

            String prompt = builder.build(withFeeding(fed));

            // 두 줄이 나란히 있으면 지시문이 자기모순이 된다 — 모델이 둘 중 하나를 임의로 고른다.
            assertThat(prompt)
                    .contains("- [급여] 시각과 값의 움직임 사이에 관계가 보이면 그것만")
                    .contains("[급여] 에 적힌 것 말고는 원인을 추측하지 마라")
                    .doesNotContain("원인을 추측하지 말고, 값의 움직임만 설명해라");
        }

        @Test
        @DisplayName("급여 기록이 없으면 원래의 금지 문구가 그대로 나간다")
        void keepsPlainNoReasonRuleWithoutFeeding() {
            assertThat(builder.build(activity()))
                    .contains("원인을 추측하지 말고, 값의 움직임만 설명해라")
                    .doesNotContain("[급여] 에 적힌 것 말고는");
        }

        @Test
        @DisplayName("알림이 있으면 금지 문구 자체가 없다 — 급여 예외를 따로 둘 필요가 없다")
        void alertsRemoveTheProhibitionEntirely() {
            assertThat(builder.build(withAlerts()))
                    .doesNotContain("원인을 추측하지 마")
                    .doesNotContain("원인을 추측하지 말고");
        }

        @Test
        @DisplayName("자동 급여가 켜져 있으면 예약 시각만 적는다")
        void plainScheduleWhenAutoOn() {
            Feeding autoOn = new Feeding(
                    List.of(new Feeding.Event("08-03 09:30", true)), List.of("18:00"), true);

            assertThat(builder.build(withFeeding(autoOn)))
                    .contains("저장된 예약 시각: 18:00\n")
                    .doesNotContain("꺼져 있어");
        }
    }

    // =================================================================
    // 규칙
    // =================================================================

    @Test
    @DisplayName("없는 이상을 만들지 말라고 지시한다 — 사건이 없는 구간이 대부분이다")
    void forbidsInventingProblems() {
        assertThat(builder.build(continuous()))
                .contains("값이 정상 범위 안이면 그렇다고 말해라. 없는 이상을 만들지 마라.");
    }

    @Test
    @DisplayName("🔴 시각이 한국 시각임을 명시한다 — 안 하면 모델이 9시간 어긋난 문장을 쓴다")
    void declaresTimesAreKst() {
        assertThat(builder.build(continuous())).contains("모든 시각은 한국 시각이다");
    }

    @Test
    @DisplayName("출력 계약은 summary 한 필드다 — FE 카드가 문자열 하나를 받는다")
    void keepsSingleFieldContract() {
        assertThat(builder.build(continuous())).contains("{\"summary\": \"...\"}");
    }

    // ---------------------------------------------------------------- 픽스처

    /** 🔴 시각 문자열은 전부 KST 다. 조립부(GraphAiContextFactory)가 변환해서 넣는다. */
    private GraphContext continuous() {
        return new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "TEMPERATURE", "수온",
                "HOUR", "08-02 14:00", "08-03 14:00", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, "08-03 14:00",
                null, null,
                List.of(new TrendPoint("08-03 13:00", "25.4"),
                        new TrendPoint("08-03 14:00", "26.8")),
                List.of(), null, null, null);
    }

    private GraphContext withSpecies() {
        return new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "TEMPERATURE", "수온",
                "HOUR", "08-02 14:00", "08-03 14:00", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, "08-03 14:00",
                "24.0", "26.0", List.of(), List.of(CLOWNFISH), null, null, null);
    }

    /** 전이 1건. 3건 이하라 접히지 않고 그대로 나열된다. */
    private GraphContext withAlerts() {
        return new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "TEMPERATURE", "수온",
                "HOUR", "08-02 14:00", "08-03 14:00", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, "08-03 14:00",
                "24.0", "26.0", List.of(), List.of(CLOWNFISH),
                flow(1, null, new AlertNote("주의", "상한 초과", "26.8", "08-03 12:30")), null, null);
    }

    /**
     * 접기가 일어나는 크기의 흐름. 등급 분포는 2026-08-04 수온 실측 모양을 따랐다
     * (위험 16 · 주의 6 · 정상 복귀 16).
     */
    private GraphContext bigFlow(int total, boolean truncated) {
        LinkedHashMap<String, Integer> counts = new LinkedHashMap<>();
        counts.put("위험", 16);
        counts.put("주의", 6);
        counts.put("정상 복귀", 16);

        AlertFlow flow = new AlertFlow(total, counts,
                new AlertNote("주의", "상한 초과", "26.50", "08-03 15:20"),
                List.of(new AlertNote("위험", "상한 초과", "27.06", "08-03 20:53"),
                        new AlertNote("주의", "상한 초과", "27.00", "08-03 20:54"),
                        new AlertNote("위험", "상한 초과", "28.06", "08-03 20:55")),
                truncated);

        return new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "TEMPERATURE", "수온",
                "HOUR", "08-02 14:00", "08-03 14:00", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, "08-03 14:00",
                "24.0", "26.0", List.of(), List.of(CLOWNFISH), flow, null, null);
    }

    /** 3건 이하 흐름. 첫 전이를 따로 싣지 않는다 — recent 에 이미 있다. */
    private static AlertFlow flow(int total, AlertNote first, AlertNote... recent) {
        return new AlertFlow(total, new LinkedHashMap<>(), first, List.of(recent), false);
    }

    /** 활동량 컨텍스트. 단위가 없고 도감 범위도 없다. */
    private GraphContext activity() {
        return new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "ACTIVITY", "활동량",
                "HOUR", "08-02 14:00", "08-03 14:00", 161,
                "88", "54", "12", "", null, null, "08-03 14:00",
                null, null, List.of(), List.of(), null, null, null);
    }

    /**
     * 칸이 전부 채워진 특징. 수온 기준이고 <b>실제로 나올 수 있는 조합</b>이다 —
     * 상한 초과와 하한 미달이 같은 24시간에 둘 다 있을 수 있다(냉각팬 과작동).
     */
    private Profile fullProfile() {
        return new Profile("08-03 14:32", "08-03 04:11", "0.48",
                "4시간 12분(관측 시간의 17.5%)", "20분(관측 시간의 1.4%)",
                new Profile.Swing("13:45~14:00", "+0.91"),
                List.of("08-03 03:05~04:50"), List.of(), List.of(), null);
    }

    private GraphContext withProfile(Profile profile) {
        return withProfile(continuousWithBand(), profile);
    }

    /** 특징만 갈아 끼운다. record 라 통째로 다시 만드는 것이 유일한 방법이다. */
    private GraphContext withProfile(GraphContext base, Profile profile) {
        return replace(base, profile, base.feeding());
    }

    /** 급여 기록을 끼운다. 급여를 싣는 지표는 활동량·암모니아뿐이라 활동량을 바탕으로 한다. */
    private GraphContext withFeeding(Feeding feeding) {
        return replace(activity(), null, feeding);
    }

    private GraphContext replace(GraphContext base, Profile profile, Feeding feeding) {
        return new GraphContext(base.schemaVersion(), base.tankId(), base.metric(),
                base.metricLabel(), base.interval(), base.from(), base.to(), base.sampleCount(),
                base.max(), base.avg(), base.min(), base.unit(), base.worstLevel(),
                base.abnormalCount(), base.lastReceivedAt(), base.normalMin(), base.normalMax(),
                base.trend(), base.species(), base.alerts(), profile, feeding);
    }

    /** {@link #continuous()} 에 도감 범위를 더한 것. 체류 시간 줄은 범위가 있을 때만 의미가 있다. */
    private GraphContext continuousWithBand() {
        return new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "TEMPERATURE", "수온",
                "HOUR", "08-02 14:00", "08-03 14:00", 1440,
                "26.8", "25.9", "25.1", "℃", null, null, "08-03 14:00",
                "24.0", "26.0", List.of(), List.of(CLOWNFISH), null, null, null);
    }

    private GraphContext ammonia(String worstLevel, Integer abnormalCount) {
        return new GraphContext(GraphContext.SCHEMA_VERSION, 1L, "AMMONIA", "암모니아",
                "HOUR", "08-02 14:00", "08-03 14:00", 20,
                null, null, null, "", worstLevel, abnormalCount, "08-03 14:00",
                null, null, List.of(), List.of(), null, null, null);
    }
}
