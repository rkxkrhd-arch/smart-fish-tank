package com.smartfishtank.ai.dto;

/**
 * {@code GET /api/v1/tanks/{tankId}/cohabitation/ai-summary} 응답.
 *
 * <h2>🔴 {@code explanation} 은 절대 빈 문자열이 아니다</h2>
 *
 * {@link GraphAiSummaryResponse} 와 같은 계약이다. 모델이 죽어도, 키가 없어도, 파싱이
 * 실패해도 문장이 들어 있다. <b>빈 카드는 실패가 성공처럼 보이는 화면</b>이고, 화면에는
 * 오류 표시가 없어서 사용자는 "AI 가 할 말이 없구나" 로 읽는다.
 *
 * <h2>{@code NO_DATA} 가 없다</h2>
 *
 * 그래프 요약은 표본이 0건이면 모델을 부르지 않는다 — 할 말이 없기 때문이다. 합사는
 * <b>언제나 할 말이 있다.</b> 빈 어항이어도 후보 어종과 어항 용량만으로 판정이 나오고
 * ("380L 가 필요한데 이 어항은 100L 입니다") 그건 설명할 값어치가 있다.
 * 그래서 이 응답의 {@code source} 는 두 값뿐이다.
 *
 * @param speciesId 요청한 후보를 그대로 되돌려준다. 앱이 후보별로 <b>병렬</b>로 부르기 때문에
 *                  응답이 도착 순서대로 오고, 이 값이 없으면 어느 카드에 넣을지 알 수 없다
 * @param quantity  요청한 마릿수. 같은 종을 마릿수만 바꿔 다시 물을 수 있어 함께 되돌려준다
 */
public record CohabitAiResponse(
        Long tankId,
        Long speciesId,
        int quantity,
        String explanation,
        Source source
) {

    /** 이 문장이 어디서 왔는가. {@link GraphAiSummaryResponse.Source} 와 같은 목적이다. */
    public enum Source {

        /** 모델이 실제로 답했다. */
        MODEL,

        /** 호출·파싱이 실패해 고정 문구가 나갔다. 화면은 살아 있지만 <b>기능은 축소된 상태</b>다. */
        FALLBACK
    }

    public static CohabitAiResponse model(Long tankId, Long speciesId, int quantity,
                                          String explanation) {
        return new CohabitAiResponse(tankId, speciesId, quantity, explanation, Source.MODEL);
    }

    public static CohabitAiResponse fallback(Long tankId, Long speciesId, int quantity,
                                             String explanation) {
        return new CohabitAiResponse(tankId, speciesId, quantity, explanation, Source.FALLBACK);
    }
}
