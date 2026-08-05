package com.smartfishtank.ai.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * LLM 이 뱉은 본문 문자열 → {@link LlmAnswer}. <b>순수 함수다</b> — 네트워크도 시계도 DB 도 없다.
 *
 * <h2>🔴 LLM 의 출력을 믿지 않는다</h2>
 *
 * "JSON 만 출력해라" 라고 지시해도 지켜지지 않는 경우가 실제로 자주 있다.
 * 아래 넷은 <b>실패가 아니라 정상 범위</b>로 보고 여기서 흡수한다.
 *
 * <pre>
 * ```json { … } ```      코드펜스로 감싸 온다        → 펜스를 걷어낸다
 * 여기 있습니다: { … }     앞뒤에 말을 붙인다          → 첫 '{' ~ 마지막 '}' 만 취한다
 * recommendations: "…"   배열이어야 할 것이 문자열    → 한 줄짜리 배열로 받아들인다
 * 항목에 "· " · "- "      불릿 기호를 문장에 붙인다   → 떼어낸다. FE 가 다시 붙인다
 * </pre>
 *
 * 반대로 <b>흡수하지 않는 것</b>은 하나다 — {@code analysis} 가 없거나 공백인 경우.
 * 그건 화면에 빈 카드로 나가므로 {@link LlmException} 으로 바꿔 {@code FAILED} 로 떨어뜨린다.
 *
 * <h2>왜 길이를 자르나</h2>
 *
 * {@code analysis}·{@code recommendation} 은 {@code TEXT} 라 길이 제한이 사실상 없지만,
 * 모델이 폭주해 수천 자를 뱉는 일이 있다. 화면은 5줄만 보여주므로 <b>저장할 이유가 없는
 * 분량</b>이고, 그대로 두면 응답 크기와 DB 만 부풀린다.
 *
 * <p>자를 때는 {@code substring} 이 아니라 <b>코드포인트</b> 단위로 센다. 한글은 BMP 안이라
 * 문제가 없지만 모델이 이모지를 섞으면 서로게이트 페어가 반으로 쪼개져 <b>깨진 문자</b>가
 * DB 에 들어간다. 그 값은 다시 읽을 때가 아니라 <b>화면에 그릴 때</b> 티가 난다.
 */
@Component
@RequiredArgsConstructor
public class LlmAnswerParser {

    /** 해설 최대 길이(코드포인트). 화면은 5줄만 보여준다. */
    private static final int ANALYSIS_MAX = 1000;

    /** 권장 조치 한 줄의 최대 길이. */
    private static final int RECOMMENDATION_MAX = 200;

    /** 권장 조치 최대 개수. 넘으면 앞에서부터 취한다. */
    private static final int RECOMMENDATION_LIMIT = 5;

    /**
     * 그래프 카드 요약의 최대 길이.
     *
     * <p>{@code AiSummaryCard} 가 {@code numberOfLines={5}} 로 다섯 줄에서 잘라 그린다
     * ({@code components/graph/ai-summary-card.tsx:17}). 그보다 긴 글자는 <b>어차피 보이지
     * 않는데</b> Redis 와 응답 크기만 차지한다.
     */
    private static final int SUMMARY_MAX = 400;

    /**
     * 합사 해설의 최대 길이.
     *
     * <p>지시문이 250자를 넘기지 말라고 하지만 <b>지시는 지켜지지 않는다는 전제</b>가
     * 이 클래스 전체의 설계다. 요약(400)보다 길게 잡은 것은 해설이 원인·영향·조치 셋을
     * 담기 때문이고, 그래도 카드 하나가 화면을 다 먹지 않을 선에서 자른다.
     */
    private static final int EXPLANATION_MAX = 600;

    /** 문장 앞에 붙어 오는 불릿 기호들. 표시 형식은 FE 소유라 값에 섞이면 안 된다. */
    private static final String BULLETS = "·-*•–—";

    private final ObjectMapper objectMapper;

    /**
     * @param raw LLM 응답 본문. {@code null}·공백이면 실패다 —
     *            Gemini 2.5 계열의 "thinking 토큰이 출력을 다 먹어 본문이 비는" 실패 모드가 여기 걸린다
     * @throws LlmException 규격 위반. <b>전부 {@code permanent}</b> 다 —
     *                      같은 프롬프트를 다시 보내도 같은 형식이 올 가능성이 높고,
     *                      한 번 더 부르는 값이 크레딧보다 크지 않다
     */
    public LlmAnswer parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw LlmException.permanent("LLM 응답 본문이 비어 있다");
        }

        JsonNode root = readJson(unwrap(raw));

        String analysis = text(root, "analysis");
        if (analysis.isBlank()) {
            throw LlmException.permanent("LLM 응답에 analysis 가 없다");
        }

        return new LlmAnswer(truncate(analysis, ANALYSIS_MAX), recommendations(root));
    }

    /**
     * 그래프 카드용 요약 한 줄짜리 응답을 읽는다.
     *
     * <p>알림 리포트와 <b>필드 이름이 다르다</b>({@code summary} vs {@code analysis}).
     * 같은 이름을 재사용하면 두 지시문 중 하나를 고칠 때 다른 쪽이 조용히 따라 깨진다 —
     * 응답 형식이 지시문에 박혀 있어서 컴파일러가 잡아주지 않는 종류의 결합이다.
     *
     * @throws LlmException {@code summary} 가 없거나 공백. 빈 카드가 나가는 것을 막는다
     */
    public String parseSummary(String raw) {
        if (raw == null || raw.isBlank()) {
            throw LlmException.permanent("LLM 응답 본문이 비어 있다");
        }

        String summary = text(readJson(unwrap(raw)), "summary");
        if (summary.isBlank()) {
            throw LlmException.permanent("LLM 응답에 summary 가 없다");
        }
        return truncate(summary, SUMMARY_MAX);
    }

    /**
     * 합사 해설 응답을 읽는다. 필드는 {@code explanation} 이다.
     *
     * <h2>왜 {@link #parseSummary} 를 재사용하지 않는가</h2>
     *
     * 필드 이름이 다르기 때문이고, 그것이 <b>이 클래스가 지시문마다 메서드를 나누는 이유</b>다
     * ({@link com.smartfishtank.ai.llm.LlmClient} javadoc). 필드명을 인자로 받는 범용 메서드
     * 하나로 합치면 짧아지지만, 어느 지시문이 어느 필드를 쓰는지가 <b>호출부에 흩어져</b>
     * 지시문을 고칠 때 따라 고쳐야 할 곳을 찾을 수 없게 된다.
     *
     * @throws LlmException {@code explanation} 이 없거나 공백. 빈 카드가 나가는 것을 막는다
     */
    public String parseExplanation(String raw) {
        if (raw == null || raw.isBlank()) {
            throw LlmException.permanent("LLM 응답 본문이 비어 있다");
        }

        String explanation = text(readJson(unwrap(raw)), "explanation");
        if (explanation.isBlank()) {
            throw LlmException.permanent("LLM 응답에 explanation 이 없다");
        }
        return truncate(explanation, EXPLANATION_MAX);
    }

    // ---------------------------------------------------------------- 내부

    /**
     * 코드펜스와 앞뒤 잡소리를 걷어내고 JSON 본문만 남긴다.
     *
     * <p>첫 {@code '{'} 부터 <b>마지막</b> {@code '}'} 까지를 취한다. 첫 {@code '}'} 로 자르면
     * 중첩 객체가 있을 때 본문이 잘린다.
     */
    private String unwrap(String raw) {
        String text = raw.trim();

        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            // 원문을 예외 메시지에 넣지 않는다 — 로그로 새어 나가는 분량이 크고,
            // 무엇보다 프롬프트 내용이 그대로 로그에 남는 경로가 된다.
            throw LlmException.permanent("LLM 응답에서 JSON 객체를 찾지 못했다");
        }
        return text.substring(start, end + 1);
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw LlmException.permanent("LLM 응답이 JSON 이 아니다", e);
        }
    }

    private String text(JsonNode root, String field) {
        JsonNode node = root.get(field);
        return node == null || node.isNull() ? "" : node.asText("").trim();
    }

    /**
     * 배열이 정석이지만 문자열 하나로 오는 경우도 받아들인다.
     *
     * <p>여기서 던지지 않는 이유 — 조치 문장이 없어도 {@code analysis} 만으로 화면이 성립한다.
     * 해설이 멀쩡한데 조치 형식 하나 때문에 {@code FAILED} 로 떨어뜨리면 <b>보여줄 수 있는 것을
     * 버리는 것</b>이고, 그러고도 크레딧은 이미 태운 뒤다.
     */
    private List<String> recommendations(JsonNode root) {
        JsonNode node = root.get("recommendations");
        if (node == null || node.isNull()) {
            return List.of();
        }

        List<String> items = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                add(items, item.isTextual() ? item.asText() : item.toString());
            }
        } else {
            // 문자열 하나로 왔다. 개행이 있으면 줄 단위로 쪼갠다.
            for (String line : node.asText("").split("\\R")) {
                add(items, line);
            }
        }
        return items;
    }

    private void add(List<String> items, String candidate) {
        if (items.size() >= RECOMMENDATION_LIMIT) {
            return;
        }
        String cleaned = stripBullet(candidate);
        if (!cleaned.isBlank()) {
            items.add(truncate(cleaned, RECOMMENDATION_MAX));
        }
    }

    private String stripBullet(String line) {
        String trimmed = line.trim();
        int i = 0;
        while (i < trimmed.length() && BULLETS.indexOf(trimmed.charAt(i)) >= 0) {
            i++;
        }
        return trimmed.substring(i).trim();
    }

    /**
     * 코드포인트 기준으로 자른다. 자른 사실을 {@code …} 로 알린다 —
     * 문장이 갑자기 끝나는 것보다 잘렸다는 표시가 있는 편이 읽는 사람에게 정직하다.
     */
    private String truncate(String text, int max) {
        if (text.codePointCount(0, text.length()) <= max) {
            return text;
        }
        int end = text.offsetByCodePoints(0, max);
        return text.substring(0, end) + "…";
    }
}
