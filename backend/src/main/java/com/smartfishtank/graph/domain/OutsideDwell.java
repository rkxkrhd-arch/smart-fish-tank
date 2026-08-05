package com.smartfishtank.graph.domain;

/**
 * 값이 <b>적정 범위 밖에 머문 시간</b>. {@code S15P11E205-274}.
 *
 * <h2>🔴 왜 알림 횟수로는 부족한가</h2>
 *
 * 프롬프트에는 이미 등급 전이 횟수가 실린다({@code GraphContext.AlertFlow}). 그런데
 * <b>"22회 바뀌었다" 는 심각도를 말해주지 않는다.</b> 임계 경계 위에서 값이 떨면 5초 주기
 * 판정이 하루에 수십 건을 만드는데, 실제로 벗어나 있던 시간은 몇 분일 수 있다.
 * 반대로 24시간 내내 상한을 넘어 있었으면 전이는 <b>1회</b>다 — 가장 위험한 상황이
 * 가장 조용해 보인다.
 *
 * <p>사용자가 알고 싶은 것은 "몇 번 삐끗했나" 가 아니라 <b>"얼마나 오래 나빴나"</b> 이고,
 * 그건 시간으로만 답할 수 있다.
 *
 * <h2>계산 방식 — 표본을 세지 않고 <b>간격을 더한다</b></h2>
 *
 * 표본 수 × 5초로 환산하면 안 된다. 주기가 실제로 흔들리고(Pico 가 5~10분씩 끊긴다)
 * 그러면 끊긴 시간이 체류 시간에 섞인다. 그래서 각 표본의 <b>다음 표본까지의 실제 간격</b>을
 * 더하고, 그 간격에 상한을 씌운다 — 2시간 끊긴 뒤 첫 표본이 상한을 넘었다고 해서
 * 그 2시간이 "상한 초과" 였다고 말할 근거는 없다.
 *
 * <h2>상한과 하한을 <b>따로</b> 담는다</h2>
 *
 * 사용자가 할 조치가 정반대다 — 수온이 높으면 냉각, 낮으면 히터다. 합쳐서
 * "범위 밖 4시간" 으로 주면 모델이 방향을 <b>추측한다</b>. 여유폭 없는 도감 범위를
 * 기준으로 삼는 이유는 {@code GraphAiContextFactory.Band} javadoc 에 있다.
 *
 * @param aboveSeconds    상한을 넘어 있던 시간(초)
 * @param belowSeconds    하한에 못 미쳐 있던 시간(초)
 * @param observedSeconds 같은 계산으로 얻은 <b>전체 관측 시간</b>(초). 비율의 분모다 —
 *                        86,400 이 아닌 이유는 {@link RawProfile#observedSeconds} 참고
 */
public record OutsideDwell(long aboveSeconds, long belowSeconds, long observedSeconds) {

    /** 기준이 없거나 표본이 없는 상태. 조립부는 이때 절을 만들지 않는다. */
    public static final OutsideDwell NONE = new OutsideDwell(0L, 0L, 0L);

    /** 비율을 낼 수 있는가. 분모가 0 이면 "0%" 가 아니라 <b>모르는 것</b>이다. */
    public boolean measurable() {
        return observedSeconds > 0;
    }
}
