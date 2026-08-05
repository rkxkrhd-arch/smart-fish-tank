package com.smartfishtank.ai.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LLM 응답 해석기. <b>모델이 규격을 어기는 방식</b>을 케이스로 못 박는다.
 *
 * <p>여기 있는 입력들은 상상이 아니라 실제로 자주 일어나는 형태다 — 코드펜스로 감싸기,
 * 앞에 인사말 붙이기, 배열이어야 할 것을 문자열로 주기, 문장에 불릿 기호 붙이기.
 * 전부 흡수한다. 흡수하지 않는 것은 {@code analysis} 가 비는 경우 하나뿐이고,
 * 그건 화면에 빈 카드가 뜨기 때문이다.
 */
class LlmAnswerParserTest {

    private final LlmAnswerParser parser = new LlmAnswerParser(new ObjectMapper());

    @Test
    @DisplayName("정상 응답 — analysis 와 recommendations 를 그대로 읽는다")
    void parsesWellFormed() {
        LlmAnswer answer = parser.parse("""
                {"analysis": "수온이 26.8도까지 올랐습니다.",
                 "recommendations": ["냉각팬을 확인해 주세요.", "조명 시간을 줄여 보세요."]}
                """);

        assertThat(answer.analysis()).isEqualTo("수온이 26.8도까지 올랐습니다.");
        assertThat(answer.recommendations())
                .containsExactly("냉각팬을 확인해 주세요.", "조명 시간을 줄여 보세요.");
    }

    @Test
    @DisplayName("코드펜스로 감싸 와도 읽는다 — 지시해도 자주 붙여 온다")
    void stripsCodeFence() {
        LlmAnswer answer = parser.parse("""
                ```json
                {"analysis": "괜찮습니다.", "recommendations": []}
                ```
                """);

        assertThat(answer.analysis()).isEqualTo("괜찮습니다.");
    }

    @Test
    @DisplayName("앞뒤에 말을 붙여 와도 JSON 만 취한다")
    void stripsSurroundingChatter() {
        LlmAnswer answer = parser.parse(
                "네, 분석 결과입니다: {\"analysis\": \"정상입니다.\"} 도움이 되었길 바랍니다!");

        assertThat(answer.analysis()).isEqualTo("정상입니다.");
    }

    @Test
    @DisplayName("중첩 객체가 있어도 마지막 닫는 괄호까지 읽는다")
    void keepsNestedObjects() {
        LlmAnswer answer = parser.parse(
                "{\"meta\": {\"v\": 1}, \"analysis\": \"수온이 높습니다.\"}");

        assertThat(answer.analysis()).isEqualTo("수온이 높습니다.");
    }

    // ---------------------------------------------------------------- 실패로 떨어뜨리는 것

    @ParameterizedTest(name = "[{0}]")
    @DisplayName("본문이 비면 실패다 — Gemini 2.5 의 thinking 토큰이 출력을 다 먹는 실패 모드")
    @ValueSource(strings = {"", "   ", "\n"})
    void blankBodyFails(String raw) {
        assertThatThrownBy(() -> parser.parse(raw))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("비어 있다");
    }

    @Test
    @DisplayName("null 본문도 실패다")
    void nullBodyFails() {
        assertThatThrownBy(() -> parser.parse(null)).isInstanceOf(LlmException.class);
    }

    @Test
    @DisplayName("analysis 가 공백이면 실패다 — 빈 카드가 화면에 뜨는 것을 여기서 막는다")
    void blankAnalysisFails() {
        assertThatThrownBy(() -> parser.parse("{\"analysis\": \"   \"}"))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("analysis");
    }

    @Test
    @DisplayName("analysis 필드가 아예 없으면 실패다")
    void missingAnalysisFails() {
        assertThatThrownBy(() -> parser.parse("{\"recommendations\": [\"환수하세요.\"]}"))
                .isInstanceOf(LlmException.class);
    }

    @Test
    @DisplayName("JSON 이 아니면 실패다")
    void nonJsonFails() {
        assertThatThrownBy(() -> parser.parse("수온이 높습니다. 환수를 권합니다."))
                .isInstanceOf(LlmException.class);
    }

    @Test
    @DisplayName("규격 위반은 전부 재시도하지 않는다 — 다시 불러도 같은 형식이 온다")
    void formatFailuresAreNotRetryable() {
        assertThatThrownBy(() -> parser.parse("그냥 문장"))
                .isInstanceOfSatisfying(LlmException.class,
                        e -> assertThat(e.retryable()).isFalse());
    }

    // ---------------------------------------------------------------- recommendations 흡수

    @Test
    @DisplayName("배열이어야 할 것이 문자열로 와도 받아들인다")
    void acceptsStringInsteadOfArray() {
        LlmAnswer answer = parser.parse(
                "{\"analysis\": \"높습니다.\", \"recommendations\": \"환수를 해 주세요.\"}");

        assertThat(answer.recommendations()).containsExactly("환수를 해 주세요.");
    }

    @Test
    @DisplayName("문자열 안의 개행은 줄 단위로 쪼갠다")
    void splitsMultilineString() {
        LlmAnswer answer = parser.parse(
                "{\"analysis\": \"높습니다.\", \"recommendations\": \"환수하세요.\\n팬을 켜세요.\"}");

        assertThat(answer.recommendations()).containsExactly("환수하세요.", "팬을 켜세요.");
    }

    @Test
    @DisplayName("불릿 기호는 떼어낸다 — 표시 형식은 FE 소유다")
    void stripsBulletMarkers() {
        LlmAnswer answer = parser.parse("""
                {"analysis": "높습니다.", "recommendations": ["· 환수하세요.", "- 팬을 켜세요.", "• 조명을 끄세요."]}
                """);

        assertThat(answer.recommendations())
                .containsExactly("환수하세요.", "팬을 켜세요.", "조명을 끄세요.");
    }

    @Test
    @DisplayName("recommendations 가 없으면 빈 목록이다 — 실패가 아니다")
    void missingRecommendationsIsEmpty() {
        LlmAnswer answer = parser.parse("{\"analysis\": \"정상으로 돌아왔습니다.\"}");

        assertThat(answer.recommendations()).isEmpty();
    }

    @Test
    @DisplayName("조치가 다섯 개를 넘으면 앞에서 다섯 개만 취한다")
    void capsRecommendationCount() {
        LlmAnswer answer = parser.parse("""
                {"analysis": "높습니다.",
                 "recommendations": ["1번", "2번", "3번", "4번", "5번", "6번", "7번"]}
                """);

        assertThat(answer.recommendations()).hasSize(5).endsWith("5번");
    }

    @Test
    @DisplayName("빈 문장은 목록에서 빠진다")
    void skipsBlankRecommendations() {
        LlmAnswer answer = parser.parse(
                "{\"analysis\": \"높습니다.\", \"recommendations\": [\"환수하세요.\", \"  \", \"\"]}");

        assertThat(answer.recommendations()).containsExactly("환수하세요.");
    }

    // ---------------------------------------------------------------- 길이 자르기

    @Test
    @DisplayName("해설이 너무 길면 자르고 말줄임표를 붙인다")
    void truncatesLongAnalysis() {
        String long1200 = "가".repeat(1200);

        LlmAnswer answer = parser.parse("{\"analysis\": \"" + long1200 + "\"}");

        assertThat(answer.analysis()).hasSize(1001).endsWith("…");
    }

    @Test
    @DisplayName("🔴 자를 때 서로게이트 페어를 쪼개지 않는다 — 깨진 글자는 화면에서야 드러난다")
    void truncatesOnCodePointBoundary() {
        // 이모지 하나가 char 2개다. 1005개면 char 로는 2010개라 문자 단위로 자르면 반쪽이 남는다.
        String emojis = "🐠".repeat(1005);

        LlmAnswer answer = parser.parse("{\"analysis\": \"" + emojis + "\"}");

        String analysis = answer.analysis();
        assertThat(analysis.codePointCount(0, analysis.length())).isEqualTo(1001);   // 1000 + '…'
        assertThat(Character.isHighSurrogate(analysis.charAt(analysis.length() - 2))).isFalse();
    }

    // ---------------------------------------------------------------- 그래프 요약

    @Test
    @DisplayName("그래프 요약은 summary 필드를 읽는다 — 리포트와 다른 이름이다")
    void parsesSummary() {
        assertThat(parser.parseSummary("{\"summary\": \"수온이 안정적입니다.\"}"))
                .isEqualTo("수온이 안정적입니다.");
    }

    @Test
    @DisplayName("그래프 요약도 코드펜스를 걷어낸다")
    void parsesSummaryInCodeFence() {
        assertThat(parser.parseSummary("```json\n{\"summary\": \"안정적입니다.\"}\n```"))
                .isEqualTo("안정적입니다.");
    }

    @Test
    @DisplayName("summary 가 비면 실패다 — analysis 로 대신 읽지 않는다")
    void blankSummaryFails() {
        assertThatThrownBy(() -> parser.parseSummary("{\"analysis\": \"수온이 높습니다.\"}"))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("summary");
    }

    @Test
    @DisplayName("그래프 요약은 카드가 그리는 분량에서 자른다")
    void truncatesLongSummary() {
        String long500 = "나".repeat(500);

        assertThat(parser.parseSummary("{\"summary\": \"" + long500 + "\"}"))
                .hasSize(401).endsWith("…");
    }

    // ---------------------------------------------------------------- 합사 해설

    @Test
    @DisplayName("합사 해설은 explanation 필드를 읽는다 — 앞의 둘과 또 다른 이름이다")
    void parsesExplanation() {
        assertThat(parser.parseExplanation("{\"explanation\": \"영역 다툼이 생길 수 있습니다.\"}"))
                .isEqualTo("영역 다툼이 생길 수 있습니다.");
    }

    @Test
    @DisplayName("합사 해설도 코드펜스와 앞뒤 잡소리를 걷어낸다")
    void parsesExplanationInCodeFence() {
        assertThat(parser.parseExplanation(
                "여기 있습니다:\n```json\n{\"explanation\": \"주의가 필요합니다.\"}\n```"))
                .isEqualTo("주의가 필요합니다.");
    }

    @Test
    @DisplayName("🔴 explanation 이 비면 실패다 — summary 나 analysis 로 대신 읽지 않는다")
    void blankExplanationFails() {
        assertThatThrownBy(() -> parser.parseExplanation("{\"summary\": \"주의가 필요합니다.\"}"))
                .isInstanceOf(LlmException.class)
                .hasMessageContaining("explanation");
    }

    @Test
    @DisplayName("합사 해설은 600자에서 자른다 — 지시문의 250자는 지켜지지 않을 수 있다")
    void truncatesLongExplanation() {
        String long700 = "나".repeat(700);

        assertThat(parser.parseExplanation("{\"explanation\": \"" + long700 + "\"}"))
                .hasSize(601).endsWith("…");
    }
}
