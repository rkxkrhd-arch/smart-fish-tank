package com.smartfishtank.cohabitation;

import com.smartfishtank.alert.domain.Stage;

import java.util.List;

/**
 * 합사 판정 결과 — 앱의 {@code CohabitationResult} 타입과 필드 이름·값을 맞춘다.
 * (mobile/constants/cohabit-mock.ts)
 *
 * <pre>
 * {
 *   "stage":   "NORMAL" | "CAUTION" | "DANGER",
 *   "score":   0~100,
 *   "summary": "한 줄 요약",
 *   "pairwise": [ { "targetName": "...", "stage": "...", "reason": "..." } ],
 *   "tips":    ["...", "..."]
 * }
 * </pre>
 *
 * <h2>🔴 왜 {@link Stage} 를 그대로 쓰는가</h2>
 *
 * 앱의 타입 이름이 {@code AlertStage} 이고 알림·홈 센서 카드·합사 판정이 <b>그 표 하나를
 * 공유한다.</b> 합사용 enum 을 따로 두면 값이 갈라진다 — 실제로 처음에는
 * {@code status: "normal"|"warning"|"danger"} (소문자·3값)로 만들었고, FE 가
 * {@code stage: "NORMAL"|"CAUTION"|...} 로 가는 동안 조용히 어긋나 있었다.
 *
 * <p>{@code Stage} 가 {@code alert.domain} 에 있어 도메인을 넘어 import 하게 되는데,
 * <b>계약 enum 을 복제하는 것보다 낫다고 판단했다.</b> 나중에 {@code common/} 으로
 * 옮기는 것이 더 깔끔하다 — 알림 전용이 아니기 때문이다.
 *
 * <h2>합사는 {@link Stage#WARNING} 을 쓰지 않는다</h2>
 *
 * {@code WARNING}("경고")은 암모니아 4단계 때문에 존재하고 지금은 암모니아 {@code ALARM}
 * 에서만 나온다. 합사 점수는 앱의 {@code scoreToStage} 와 같게 3단계만 만든다 —
 * 70 이상 {@code NORMAL} · 40 이상 {@code CAUTION} · 그 아래 {@code DANGER}.
 *
 * @param stage    전체 판정. score 에서 유도한다(앱과 같은 기준: 70 / 40)
 * @param score    0~100. 100 에서 감점한다
 * @param summary  화면 상단에 그대로 띄울 한 줄. 앱은 이 자리에 "AI 분석 요약" 이라고
 *                 라벨을 달아 보여준다(components/cohabit/result-card.tsx) —
 *                 지금은 규칙이 만든 문장이라, LLM 해설은 별도 엔드포인트가 필요하다
 * @param pairwise 현재 사육 중인 종과 1:1 비교 결과
 * @param tips     판정에서 제외한 항목·주의사항. 근거를 숨기지 않기 위한 자리다
 */
public record CohabitationResult(
        Stage stage,
        int score,
        String summary,
        List<PairwiseCompat> pairwise,
        List<String> tips
) {

    /** 현재 사육 중인 종과의 1:1 비교 한 건. */
    public record PairwiseCompat(
            String targetName,
            Stage stage,
            String reason
    ) {
    }
}
