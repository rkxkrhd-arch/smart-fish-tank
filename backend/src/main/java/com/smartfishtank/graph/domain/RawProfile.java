package com.smartfishtank.graph.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 원본 시계열 24시간을 <b>한 번 훑어 얻은 특징들</b>. {@code S15P11E205-274}.
 *
 * <h2>🔴 왜 원본을 LLM 에 그대로 싣지 않고 이것을 만드는가</h2>
 *
 * 센서는 5초 주기라 24시간이면 지표당 <b>약 17,280행</b>이다. 한 행을
 * {@code "08-05 14:22:15 — 24.53 ℃"} 로 적으면 26만 토큰이고, 이는
 * <ul>
 *   <li>모델 컨텍스트(128k)를 두 배 넘긴다</li>
 *   <li>{@code LlmProperties.timeout}(8초) 안에 들어올 수 없다</li>
 *   <li>무엇보다 <b>품질이 떨어진다</b> — 모델은 긴 수치 목록에서 최댓값·횟수를
 *       정확히 못 뽑는다. 200자 요약에 실제로 쓰이는 정보는 그중 몇 개뿐인데
 *       나머지는 노이즈로 들어간다</li>
 * </ul>
 *
 * <p>그래서 <b>원본은 SQL 이 다 읽고, 모델에게는 그 결과를 준다.</b> 읽는 범위는 같고
 * 세는 주체만 다르다. 이 record 가 그 경계다.
 *
 * <h2>{@link Aggregate} 와 겹치지 않는다</h2>
 *
 * <pre>
 * Aggregate    합·개수·최소·최대   — 조각을 <b>합치기</b> 위한 자료형(롤업 + 원본)
 * RawProfile   시각·분산·관측시간  — 합칠 수 없는 값들. <b>원본만</b>에서 나온다
 * </pre>
 *
 * 최고·최저의 <b>값</b>은 {@code Aggregate} 가 이미 준다. 여기 있는 것은 그 값이
 * <b>언제</b> 관측됐는지다 — 그게 없으면 모델은 "26.4℃까지 올랐다" 까지만 쓰고
 * "14:32경" 을 쓸 수 없다. 사용자가 그래프에서 찾는 정보가 정확히 그 시각이다.
 *
 * @param samples         창 안의 표본 수. <b>0 이면 나머지가 전부 {@code null}</b> 이다
 * @param maxAt           최댓값이 <b>처음</b> 관측된 시각. 같은 값이 여러 번 나오면 가장 이른 것이다 —
 *                        마지막을 고르면 "그 뒤로 내려왔다" 는 흐름이 문장에서 사라진다.
 *                        <b>UTC 나체다</b>({@code received_at} 을 그대로 담는다) — KST 변환은
 *                        프롬프트 조립부의 몫이다
 * @param minAt           최솟값이 처음 관측된 시각. 규칙은 {@link #maxAt} 과 같다
 * @param stddev          표본표준편차. <b>평균이 같아도 출렁인 구간과 평평한 구간을 가른다</b> —
 *                        24시간 평균 25.6℃ 라는 문장만으로는 그 둘이 구별되지 않는다.
 *                        표본이 1건이면 {@code STDDEV_SAMP} 가 {@code null} 이다(분모 n−1 = 0)
 * @param observedSeconds 실제로 <b>관측된</b> 시간(초). 24시간이 아니다 —
 *                        수신이 끊긴 구간은 여기 들어가지 않는다.
 *                        <p>🔴 체류 시간의 <b>분모</b>가 이 값이어야 한다. 86,400 으로 나누면
 *                        센서가 12시간 죽어 있던 어항에서 "상한 초과 8%" 가 나오는데,
 *                        실제로 관측된 12시간 중에는 16% 였다. 낮은 쪽이 안심시키는 방향이라
 *                        더 나쁘다
 */
public record RawProfile(
        long samples,
        LocalDateTime maxAt,
        LocalDateTime minAt,
        BigDecimal stddev,
        Long observedSeconds
) {

    /** 표본이 하나도 없는 상태. 조회부가 이 값을 돌려주고, 조립부는 절을 만들지 않는다. */
    public static final RawProfile EMPTY = new RawProfile(0L, null, null, null, null);

    public boolean isEmpty() {
        return samples <= 0;
    }
}
