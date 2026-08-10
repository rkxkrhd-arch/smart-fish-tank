package com.smartfishtank.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartfishtank.ai.dto.GraphAiSummaryResponse;
import com.smartfishtank.ai.dto.GraphAiSummaryResponse.Source;
import com.smartfishtank.ai.llm.LlmAnswerParser;
import com.smartfishtank.ai.llm.LlmClient;
import com.smartfishtank.ai.llm.LlmException;
import com.smartfishtank.ai.prompt.GraphContext;
import com.smartfishtank.ai.prompt.GraphContext.TrendPoint;
import com.smartfishtank.ai.prompt.GraphPromptBuilder;
import com.smartfishtank.graph.dto.GraphHistoryResponse;
import com.smartfishtank.graph.dto.GraphInterval;
import com.smartfishtank.graph.dto.GraphMetric;
import com.smartfishtank.graph.dto.GraphSummaryResponse;
import com.smartfishtank.graph.service.GraphQueryService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * AI 요약 오케스트레이션.
 *
 * <h2>여기서 고정하는 것은 <b>화면이 죽지 않는다</b>는 계약이다</h2>
 *
 * 타임아웃·5xx·파싱 실패·미설정이 전부 {@code 200 + 고정 문구}로 흡수돼야 한다.
 * 하나라도 예외가 새어 나가면 그래프 탭이 통째로 500 이 된다.
 *
 * <p>반대로 <b>권한 실패는 새어 나가야 한다.</b> 없는 어항을 200 으로 답하면 앱이 낡은 어항
 * 번호를 영원히 물고 있는다.
 *
 * <p>순수 함수({@link GraphPromptBuilder}·{@link LlmAnswerParser})는 목이 아니라 실물을 쓴다 —
 * 목으로 바꾸면 "지시문이 실제로 조립되는가" 가 검증에서 빠진다.
 */
@ExtendWith(MockitoExtension.class)
class GraphAiSummaryServiceTest {

    private static final long TANK_ID = 1L;
    private static final long USER_ID = 7L;

    @Mock
    private GraphQueryService graphQueryService;

    @Mock
    private GraphAiContextFactory contextFactory;

    @Mock
    private LlmClient llmClient;

    private GraphAiSummaryService service;

    @BeforeEach
    void setUp() {
        service = new GraphAiSummaryService(graphQueryService, contextFactory,
                new GraphPromptBuilder(), llmClient, new LlmAnswerParser(new ObjectMapper()));
    }

    // =================================================================
    // 🔴 표본 0 — 모델을 부르지 않는다
    // =================================================================

    @Test
    @DisplayName("🔴 표본이 0건이면 모델을 부르지 않는다 — 할 말이 없는데 크레딧을 태운다")
    void zeroSampleSkipsModel() {
        givenSummary(0);

        GraphAiSummaryResponse response = summarize(GraphMetric.ACTIVITY);

        verifyNoInteractions(llmClient);
        assertThat(response.source()).isEqualTo(Source.NO_DATA);
        assertThat(response.summary()).contains("카메라 모듈");
    }

    @Test
    @DisplayName("표본이 0건이면 버킷 조회도 하지 않는다 — 쓸 데가 없는 쿼리다")
    void zeroSampleSkipsHistory() {
        givenSummary(0);

        summarize(GraphMetric.TEMPERATURE);

        verify(graphQueryService, never())
                .getHistory(anyLong(), anyLong(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("지표에 맞는 문구를 고른다 — 카메라와 센서는 사용자가 할 수 있는 일이 다르다")
    void noDataMessageDependsOnMetric() {
        givenSummary(0);

        assertThat(summarize(GraphMetric.TEMPERATURE).summary())
                .contains("센서")
                .doesNotContain("카메라");
    }

    // =================================================================
    // 정상
    // =================================================================

    @Test
    @DisplayName("모델 응답을 파싱해 summary 만 돌려준다")
    void successReturnsParsedSummary() {
        givenSummary(1440);
        givenHistory();
        givenContext();
        when(llmClient.ask(any())).thenReturn("{\"summary\":\"수온이 안정적입니다.\"}");

        GraphAiSummaryResponse response = summarize(GraphMetric.TEMPERATURE);

        assertThat(response.source()).isEqualTo(Source.MODEL);
        assertThat(response.summary()).isEqualTo("수온이 안정적입니다.");
        assertThat(response.interval()).isEqualTo(GraphInterval.HOUR);
    }

    @Test
    @DisplayName("코드펜스로 감싸 와도 흡수한다 — 파서가 이미 처리한다")
    void unwrapsCodeFence() {
        givenSummary(1440);
        givenHistory();
        givenContext();
        when(llmClient.ask(any())).thenReturn("```json\n{\"summary\":\"안정적입니다.\"}\n```");

        assertThat(summarize(GraphMetric.TEMPERATURE).summary()).isEqualTo("안정적입니다.");
    }

    @Test
    @DisplayName("조립된 지시문을 그대로 모델에 보낸다 — 컨텍스트가 프롬프트까지 닿는지 확인한다")
    void sendsBuiltPrompt() {
        givenSummary(1440);
        givenHistory();
        givenContext();
        when(llmClient.ask(any())).thenReturn("{\"summary\":\"안정적입니다.\"}");

        summarize(GraphMetric.TEMPERATURE);

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(llmClient).ask(prompt.capture());
        assertThat(prompt.getValue())
                .contains("지표: 수온")
                .contains("{\"summary\": \"...\"}");
    }

    // =================================================================
    // 🔴 실패 — 전부 200 + 고정 문구
    // =================================================================

    @Test
    @DisplayName("🔴 LLM 이 실패해도 예외가 새어 나가지 않는다 — 그래프 탭 전체가 500 이 된다")
    void llmFailureFallsBack() {
        givenSummary(1440);
        givenHistory();
        givenContext();
        when(llmClient.ask(any())).thenThrow(LlmException.transientFailure("LLM HTTP 502"));

        GraphAiSummaryResponse response = summarize(GraphMetric.TEMPERATURE);

        assertThat(response.source()).isEqualTo(Source.FALLBACK);
        assertThat(response.summary()).isNotBlank();
    }

    @Test
    @DisplayName("🔴 폴백도 빈 문자열이 아니다 — 빈 카드는 실패가 성공처럼 보이는 화면이다")
    void fallbackIsNeverBlank() {
        givenSummary(1440);
        givenHistory();
        givenContext();
        when(llmClient.ask(any())).thenThrow(LlmException.permanent("LLM 이 비활성이다"));

        assertThat(summarize(GraphMetric.TEMPERATURE).summary()).isNotBlank();
    }

    @Test
    @DisplayName("JSON 이 아닌 응답도 폴백으로 흡수한다")
    void unparseableAnswerFallsBack() {
        givenSummary(1440);
        givenHistory();
        givenContext();
        when(llmClient.ask(any())).thenReturn("네, 수온은 안정적입니다!");

        assertThat(summarize(GraphMetric.TEMPERATURE).source()).isEqualTo(Source.FALLBACK);
    }

    @Test
    @DisplayName("summary 필드가 없는 응답도 폴백이다 — 알림 리포트용 analysis 가 와도 마찬가지다")
    void wrongFieldNameFallsBack() {
        givenSummary(1440);
        givenHistory();
        givenContext();
        when(llmClient.ask(any())).thenReturn("{\"analysis\":\"수온이 높습니다.\"}");

        assertThat(summarize(GraphMetric.TEMPERATURE).source()).isEqualTo(Source.FALLBACK);
    }

    @Test
    @DisplayName("예상 밖의 예외도 흡수한다 — 요약 카드 하나가 화면 전체를 죽이면 안 된다")
    void unexpectedExceptionFallsBack() {
        givenSummary(1440);
        givenHistory();
        givenContext();
        when(llmClient.ask(any())).thenThrow(new IllegalStateException("커넥션 풀 고갈"));

        assertThat(summarize(GraphMetric.TEMPERATURE).source()).isEqualTo(Source.FALLBACK);
    }

    @Test
    @DisplayName("폴백 문구는 no-data 문구와 다르다 — 데이터는 있는데 요약을 못 만든 상태다")
    void fallbackDiffersFromNoData() {
        givenSummary(1440);
        givenHistory();
        givenContext();
        when(llmClient.ask(any())).thenThrow(LlmException.permanent("실패"));

        assertThat(summarize(GraphMetric.TEMPERATURE).summary())
                .doesNotContain("센서가 연결되면")
                .contains("그래프");
    }

    // =================================================================
    // 🔴 권한 실패는 삼키지 않는다
    // =================================================================

    @Test
    @DisplayName("🔴 권한·존재 검사 실패는 그대로 올라간다 — 없는 어항을 200 으로 답하면 앱이 무한 재시도한다")
    void accessFailurePropagates() {
        // TankAccessGuard 가 던지는 BusinessException 자리를 대신한다.
        // 요지는 getSummary 호출이 try 블록 바깥이라는 것이다.
        when(graphQueryService.getSummary(anyLong(), anyLong(), any()))
                .thenThrow(new IllegalStateException("어항이 없다"));

        assertThatThrownBy(() -> summarize(GraphMetric.TEMPERATURE))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(llmClient);
    }

    // ---------------------------------------------------------------- 픽스처

    private GraphAiSummaryResponse summarize(GraphMetric metric) {
        return service.summarize(TANK_ID, USER_ID, metric, GraphInterval.HOUR);
    }

    private void givenSummary(long sampleCount) {
        LocalDateTime to = LocalDateTime.of(2026, 8, 3, 5, 0);

        when(graphQueryService.getSummary(eq(TANK_ID), eq(USER_ID), any()))
                .thenAnswer(call -> GraphSummaryResponse.continuous(TANK_ID, call.getArgument(2),
                        to.minusHours(24), to, sampleCount,
                        new BigDecimal("26.8"), new BigDecimal("25.9"), new BigDecimal("25.1"), to));
    }

    private void givenHistory() {
        LocalDateTime to = LocalDateTime.of(2026, 8, 3, 5, 0);

        // 🔴 size 를 명시적으로 24 로 단언한다 (S15P11E205-274). null 을 주면 서버 기본값 10칸이
        //    쓰이는데, 프롬프트에는 "최근 24시간" 이라고 적혀 있어 모델이 <b>24시간을 봤다고
        //    믿고 최근 10시간만 보고</b> 문장을 쓴다. 파싱도 500 도 나지 않고 새벽 사건이
        //    조용히 빠지는 결함이라, 인자를 느슨하게 두면 회귀를 잡을 수 없다.
        when(graphQueryService.getHistory(eq(TANK_ID), eq(USER_ID), any(), any(), isNull(), eq(24)))
                .thenAnswer(call -> GraphHistoryResponse.of(TANK_ID, call.getArgument(2),
                        GraphInterval.HOUR, to.minusHours(24), to, false,
                        List.of(GraphHistoryResponse.Point.continuous(to.minusHours(1),
                                new BigDecimal("25.4"), new BigDecimal("25.1"),
                                new BigDecimal("25.9"), 720))));
    }

    private void givenContext() {
        when(contextFactory.build(anyLong(), any(), any(), any(), any()))
                .thenReturn(new GraphContext(GraphContext.SCHEMA_VERSION, TANK_ID,
                        "TEMPERATURE", "수온", "HOUR", "08-02 14:00", "08-03 14:00", 1440,
                        "26.8", "25.9", "25.1", "℃", null, null, "08-03 14:00",
                        "24.0", "26.0", List.of(new TrendPoint("08-03 13:00", "25.4")),
                        List.of(), null, null, null));
    }
}
