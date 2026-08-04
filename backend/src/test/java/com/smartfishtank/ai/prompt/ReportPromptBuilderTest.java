package com.smartfishtank.ai.prompt;

import com.smartfishtank.ai.prompt.ReportContext.AlertFacts;
import com.smartfishtank.ai.prompt.ReportContext.ReadingFacts;
import com.smartfishtank.ai.prompt.ReportContext.SpeciesFacts;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 알림 리포트 지시문 조립.
 *
 * <p>프롬프트는 <b>모델의 입력</b>이라 틀려도 예외가 나지 않는다. 그래서 "무엇이 들어갔나" 를
 * 문자열로 못 박는다. 특히 <b>들어가면 안 되는 것</b>(알림 문구)과 <b>반드시 붙어야 하는
 * 꼬리표</b>(낡은 값 표시)를 회귀 테스트로 남긴다.
 */
class ReportPromptBuilderTest {

    private final ReportPromptBuilder builder = new ReportPromptBuilder();

    private static final SpeciesFacts CLOWNFISH = new SpeciesFacts(
            "흰동가리", "Amphiprion ocellaris", 1,
            "24.0", "26.0", "8.0", "8.4", "26.60", "33.20");

    @Test
    @DisplayName("🔴 알림 문구가 아니라 구조화된 사실이 들어간다 — S15P11E205-241 이 문구를 갈아엎는다")
    void feedsStructuredFactsNotMessageText() {
        String prompt = builder.build(context(alert("WARNING", "UP", "26.8"), List.of(CLOWNFISH), List.of()));

        assertThat(prompt)
                .contains("판정 등급: WARNING")
                .contains("정상 범위보다 높음")
                .contains("판정 시점 측정값: 26.8 ℃")
                .contains("이 어항의 정상 범위: 24.0 ~ 26.0 ℃")
                .contains("주의 범위(이 밖은 위험): 23.0 ~ 27.0 ℃");
    }

    @Test
    @DisplayName("🔴 입력 스냅샷에 알림 문구 필드 자체가 없다 — 나중에 누가 되살리는 것을 막는다")
    void snapshotHasNoMessageField() {
        List<String> components = Arrays.stream(AlertFacts.class.getRecordComponents())
                .map(RecordComponent::getName)
                .toList();

        // 문구를 넣고 싶어지는 순간이 온다. 그때 이 테스트가 -241 과의 계약을 상기시킨다.
        assertThat(components).doesNotContain("message", "body", "title");
    }

    @Test
    @DisplayName("어종이 있으면 도감 범위까지 준다 — 구체적인 답을 만드는 것은 이 줄뿐이다")
    void includesSpeciesRanges() {
        String prompt = builder.build(context(alert("WARNING", "UP", "26.8"), List.of(CLOWNFISH), List.of()));

        assertThat(prompt)
                .contains("흰동가리 1마리")
                .contains("적정 수온 24.0 ~ 26.0 ℃")
                .contains("적정 염분 26.60 ~ 33.20 ppt");   // 🔴 psu 가 아니다
    }

    @Test
    @DisplayName("어종이 없으면 가정하지 말라고 못 박는다 — 일반론을 이 어항 이야기처럼 쓰는 것을 막는다")
    void tellsModelNotToAssumeSpecies() {
        String prompt = builder.build(context(alert("WARNING", "UP", "26.8"), List.of(), List.of()));

        assertThat(prompt).contains("등록된 생물이 없습니다");
    }

    @Test
    @DisplayName("🔴 낡은 값에는 꼬리표가 붙는다 — 없으면 죽은 기기의 옛 값이 \"현재 정상\" 으로 설명된다")
    void marksStaleReadings() {
        ReadingFacts stale = new ReadingFacts("PH", "pH", "8.1", "", 10800, true);
        ReadingFacts fresh = new ReadingFacts("TEMPERATURE", "수온", "26.9", "℃", 12, false);

        String prompt = builder.build(context(alert("WARNING", "UP", "26.8"), List.of(), List.of(stale, fresh)));

        assertThat(prompt).contains("pH 8.1 (10800초 전 값이라 현재 상태가 아닙니다)");
        assertThat(prompt).contains("수온 26.9 ℃\n");   // 신선한 값에는 꼬리표가 없다
    }

    @Test
    @DisplayName("방향이 없으면 방향 줄을 쓰지 않는다 — \"방향: 없음\" 은 중요한 줄의 비중만 떨어뜨린다")
    void omitsDirectionWhenAbsent() {
        String prompt = builder.build(context(alert("DANGER", null, null), List.of(), List.of()));

        assertThat(prompt).doesNotContain("벗어난 방향");
    }

    @Test
    @DisplayName("판정 구간이 없으면 \"확인 안 됨\" 이다 — 어종 0마리인 어항이 실제로 있다")
    void spellsOutMissingBand() {
        AlertFacts noBand = new AlertFacts("TEMPERATURE", "수온", "WARNING", "WARNING", "UP",
                "26.8", "℃", null, null, null, null, "2026-08-03T05:00:00Z", 3);

        String prompt = builder.build(context(noBand, List.of(), List.of()));

        assertThat(prompt).contains("이 어항의 정상 범위: 확인 안 됨");
    }

    @Test
    @DisplayName("지속 여부의 근거를 준다 — 경과 시간과 24시간 알림 횟수")
    void includesPersistenceEvidence() {
        String prompt = builder.build(context(alert("WARNING", "UP", "26.8"), List.of(), List.of()));

        assertThat(prompt)
                .contains("발생 후 경과: 3분")
                .contains("최근 24시간 같은 센서 알림 횟수: 7회");
    }

    @Test
    @DisplayName("사용자가 요구한 네 가지를 모두 지시한다")
    void asksForAllFourThings() {
        String prompt = builder.build(context(alert("WARNING", "UP", "26.8"), List.of(), List.of()));

        assertThat(prompt)
                .contains("왜 이렇게 되었는지")
                .contains("지금 무엇이 문제인지")
                .contains("이 상태가 유지되면 어떻게 되는지")
                .contains("사용자가 지금 할 수 있는 조치");
    }

    // ---------------------------------------------------------------- 픽스처

    private AlertFacts alert(String stage, String direction, String value) {
        return new AlertFacts("TEMPERATURE", "수온", stage, "WARNING", direction,
                value, "℃", "24.0", "26.0", "23.0", "27.0", "2026-08-03T05:00:00Z", 3);
    }

    private ReportContext context(AlertFacts alert, List<SpeciesFacts> species, List<ReadingFacts> current) {
        return new ReportContext(ReportContext.SCHEMA_VERSION, 1L, 128L,
                "2026-08-03T05:03:00Z", alert, species, current, 7);
    }
}
